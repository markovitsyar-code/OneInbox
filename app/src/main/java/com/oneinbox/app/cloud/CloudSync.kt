package com.oneinbox.app.cloud

import com.oneinbox.app.data.Settings
import com.oneinbox.app.data.UserData
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import com.oneinbox.app.domain.sameMessage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/*
 * Sync between the phone and the PC through the user's Google Drive (hidden app-data space).
 * Shared by the Android app and the Windows app (desktop/): keep free of Android imports.
 *
 * Each device writes one encrypted file with what the user did (done, snooze, ratings, categories, labels),
 * messages it read from notifications (WhatsApp…), "Waiting on others", rules, lists, some settings and
 * what it learned. Every device reads the others' files and keeps the newest change of each item.
 * Passwords and sign-ins are never synced.
 */

@Serializable data class SyncedState(
    val key: String, val status: String, val snoozeUntil: Long? = null, val rating: String? = null,
    val categories: List<String> = emptyList(), val labels: List<String> = emptyList(), val at: Long,
)

@Serializable data class SyncedNote(
    val key: String, val appId: String, val from: String, val group: String = "", val subject: String = "",
    val body: String, val ts: Long, val mention: Boolean = false,
)

@Serializable data class SyncedSent(
    val id: String, val appId: String, val account: String, val to: String, val subject: String,
    val ts: Long, val due: Long, val state: String, val nudges: Int = 0, val replyToId: String = "", val at: Long,
)

@Serializable data class SyncedRule(
    val id: String, val field: String, val value: String, val rating: String? = null, val category: String = "",
    val label: String = "", val vip: Boolean = false, val enabled: Boolean = true,
)

@Serializable data class SyncedUser(
    val vips: Set<String> = emptySet(), val aliases: Map<String, String> = emptyMap(),
    val categories: List<String> = emptyList(), val labels: List<String> = emptyList(),
)

/** The settings that make sense on every device (look and layout stay per device). */
@Serializable data class SyncedSettings(
    val signature: String, val autoRate: Boolean, val confidence: String, val keepUnreadUntilReply: Boolean,
    val hideSpam: Boolean, val groupConversations: Boolean, val recentDays: Int, val followUpDays: Int,
    val weekStart: Int, val myNames: String,
)

@Serializable data class SyncedSignal(val r: Map<String, Int> = emptyMap(), val c: Map<String, Int> = emptyMap(), val l: Map<String, Int> = emptyMap())

@Serializable data class SyncDoc(
    val v: Int = 1,
    val device: String,
    val deviceName: String,
    val at: Long,
    val states: List<SyncedState> = emptyList(),
    val notes: List<SyncedNote> = emptyList(),
    val sent: List<SyncedSent> = emptyList(),
    val rules: List<SyncedRule> = emptyList(),
    val rulesAt: Long = 0,
    val user: SyncedUser? = null,
    val userAt: Long = 0,
    val settings: SyncedSettings? = null,
    val settingsAt: Long = 0,
    val learner: Map<String, SyncedSignal> = emptyMap(),
)

/** What each app's storage must offer for sync. */
interface SyncStore {
    suspend fun syncMessages(): List<Message>
    suspend fun syncSent(): List<SentItem>
    suspend fun syncRules(): List<Rule>
    suspend fun syncUser(): UserData
    suspend fun syncSettings(): Settings
    fun syncLearner(): Map<String, Learner.Signal>

    /** Small values kept by sync (stamps, device id, what was already read). */
    suspend fun syncKv(key: String): String?
    suspend fun putSyncKv(key: String, value: String)

    /** Saves changed or new messages, without stamping them as the user's own changes. */
    suspend fun applyMessages(list: List<Message>)
    suspend fun applySent(list: List<SentItem>)
    suspend fun applyRules(list: List<Rule>)
    suspend fun applyUser(f: (UserData) -> UserData)
    suspend fun applySettings(f: (Settings) -> Settings)
    suspend fun mergeLearner(remote: Map<String, Learner.Signal>)
}

/** Time stamps of the user's own changes, kept by each app and read by [CloudSync]. */
object SyncStamps {
    private val json = Json { ignoreUnknownKeys = true }
    const val KV = "sync.stamps"
    const val RULES = "rules"
    const val USER = "user"
    const val SETTINGS = "settings"
    fun message(m: Message) = "m:" + CloudSync.keyOf(m)
    fun sent(id: String) = "s:$id"

    fun decode(raw: String?): MutableMap<String, Long> =
        raw?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }?.toMutableMap() ?: mutableMapOf()
    fun encode(m: Map<String, Long>): String = json.encodeToString(m)

    /** Records that the user just changed these items. */
    suspend fun touch(store: SyncStore, keys: Collection<String>, now: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        val m = decode(store.syncKv(KV))
        keys.forEach { m[it] = now }
        // Keep the list small: changes older than 60 days are of no use to another device.
        val old = now - 60L * 86_400_000L
        m.entries.removeAll { it.value < old && it.key.startsWith("m:") }
        store.putSyncKv(KV, encode(m))
    }
}

class CloudSync(
    private val store: SyncStore,
    private val drive: DriveClient,
    private val passphrase: String,
    private val deviceName: String,
) {
    data class Result(val ok: Boolean, val devices: List<String>, val error: String? = null, val changed: Int = 0)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun run(now: Long = System.currentTimeMillis()): Result {
        if (passphrase.length < 6) return Result(false, emptyList(), "Set a sync passphrase first")
        val device = store.syncKv("sync.device") ?: java.util.UUID.randomUUID().toString().also { store.putSyncKv("sync.device", it) }
        val myName = "oneinbox-$device.json"
        val files = drive.list()
        val seen = decodeMap(store.syncKv("sync.seen"))
        val stamps = SyncStamps.decode(store.syncKv(SyncStamps.KV))
        val pending = decodePending(store.syncKv("sync.pending"))
        var changed = 0
        val devices = mutableListOf<String>()
        var wrongPass = false

        for (f in files.filter { it.name.startsWith("oneinbox-") && it.name != myName }) {
            val doc = runCatching { SyncCrypto.open(drive.download(f.id), passphrase) }.getOrElse {
                if (it is SyncCrypto.WrongPassphrase) { wrongPass = true; null } else throw it
            }?.let { runCatching { json.decodeFromString<SyncDoc>(it) }.getOrNull() } ?: continue
            devices += doc.deviceName
            if (seen[f.id] == f.modified) continue
            changed += merge(doc, stamps, pending, now)
            seen[f.id] = f.modified
        }
        changed += applyPending(pending, stamps)

        store.putSyncKv(SyncStamps.KV, SyncStamps.encode(stamps))
        store.putSyncKv("sync.pending", json.encodeToString(pending.filterValues { it.at > now - 14L * 86_400_000L }))
        store.putSyncKv("sync.seen", json.encodeToString(seen))

        // Upload this device's own file when something changed since the last upload.
        val mine = buildDoc(device, stamps, now)
        val body = json.encodeToString(mine.copy(at = 0))
        val hash = sha(body)
        if (store.syncKv("sync.lastHash") != hash || files.none { it.name == myName }) {
            val id = files.firstOrNull { it.name == myName }?.id ?: drive.create(myName)
            drive.upload(id, SyncCrypto.seal(json.encodeToString(mine), passphrase))
            store.putSyncKv("sync.lastHash", hash)
        }
        store.putSyncKv("sync.lastRun", now.toString())
        return if (wrongPass) Result(false, devices, "Another device uses a different sync passphrase", changed)
        else Result(true, devices, null, changed)
    }

    // ---------------- merging ----------------

    private suspend fun merge(doc: SyncDoc, stamps: MutableMap<String, Long>, pending: MutableMap<String, SyncedState>, now: Long): Int {
        var n = 0
        val local = store.syncMessages()
        val byKey = local.associateBy { keyOf(it) }

        // Messages the other device read from notifications (e.g. WhatsApp on the PC).
        val added = mutableListOf<Message>()
        for (note in doc.notes) {
            if (byKey.containsKey(note.key) || added.any { keyOf(it) == note.key }) continue
            val m = Message(
                id = "sync_" + sha(note.key).take(24), appId = note.appId, account = "", source = Source.NOTIFICATION,
                from = note.from, subject = note.subject, body = note.body, ts = note.ts, group = note.group, mention = note.mention,
            )
            // Already here through a full connection (Gmail, Outlook, Slack…): skip.
            if (local.any { it.source != Source.NOTIFICATION && sameMessage(it, m) }) continue
            added += m
        }

        // What the user did on the other device.
        val updated = mutableMapOf<String, Message>()
        added.forEach { updated[it.id] = it }
        for (s in doc.states) {
            val k = "m:" + s.key
            if (s.at <= (stamps[k] ?: 0)) continue
            val m = byKey[s.key] ?: added.firstOrNull { keyOf(it) == s.key }
            if (m == null) { if (s.at > (pending[s.key]?.at ?: 0)) pending[s.key] = s; continue }
            updated[m.id] = applyState(updated[m.id] ?: m, s)
            stamps[k] = s.at
        }
        if (updated.isNotEmpty()) { store.applyMessages(updated.values.toList()); n += updated.size }

        // Waiting on others.
        val sentLocal = store.syncSent().associateBy { it.id }
        val sent = doc.sent.filter { it.at > (stamps[SyncStamps.sent(it.id)] ?: sentLocal[it.id]?.ts ?: 0) || it.id !in sentLocal }
            .map { s ->
                stamps[SyncStamps.sent(s.id)] = s.at
                SentItem(s.id, s.appId, s.account, s.to, s.subject, s.ts, s.due,
                    runCatching { SentState.valueOf(s.state) }.getOrDefault(SentState.OPEN), s.nudges, s.replyToId)
            }
        if (sent.isNotEmpty()) { store.applySent(sent); n += sent.size }

        if (doc.rulesAt > (stamps[SyncStamps.RULES] ?: 0)) {
            store.applyRules(doc.rules.map { r ->
                Rule(r.id, RuleField.of(r.field), r.value, Rating.of(r.rating), r.category, r.label, r.vip, r.enabled)
            })
            stamps[SyncStamps.RULES] = doc.rulesAt; n++
        }
        // Categories, labels, VIPs and linked names are combined from all devices, so nothing made on one device is lost.
        val u = doc.user
        if (u != null) {
            val mine = store.syncUser()
            val cats = (mine.categories + u.categories.filter { c -> mine.categories.none { it.equals(c, true) } })
            val labels = (mine.labels + u.labels.filter { l -> mine.labels.none { it.equals(l, true) } })
            val vips = mine.vips + u.vips
            val aliases = u.aliases + mine.aliases
            if (cats != mine.categories || labels != mine.labels || vips != mine.vips || aliases != mine.aliases) {
                store.applyUser { it.copy(vips = vips, aliases = aliases, categories = cats, labels = labels) }
                n++
            }
        }
        val s = doc.settings
        if (s != null && doc.settingsAt > (stamps[SyncStamps.SETTINGS] ?: 0)) {
            store.applySettings {
                it.copy(signature = s.signature, autoRate = s.autoRate, confidence = s.confidence,
                    keepUnreadUntilReply = s.keepUnreadUntilReply, hideSpam = s.hideSpam, groupConversations = s.groupConversations,
                    recentDays = s.recentDays, followUpDays = s.followUpDays, weekStart = s.weekStart, myNames = s.myNames)
            }
            stamps[SyncStamps.SETTINGS] = doc.settingsAt; n++
        }
        if (doc.learner.isNotEmpty()) {
            store.mergeLearner(doc.learner.mapValues { (_, v) ->
                Learner.Signal(v.r.toMutableMap(), v.c.toMutableMap(), v.l.toMutableMap())
            })
        }
        return n
    }

    private suspend fun applyPending(pending: MutableMap<String, SyncedState>, stamps: MutableMap<String, Long>): Int {
        if (pending.isEmpty()) return 0
        val byKey = store.syncMessages().associateBy { keyOf(it) }
        val done = mutableListOf<Message>()
        for ((k, s) in pending.toMap()) {
            val m = byKey[k] ?: continue
            if (s.at > (stamps["m:$k"] ?: 0)) { done += applyState(m, s); stamps["m:$k"] = s.at }
            pending.remove(k)
        }
        if (done.isNotEmpty()) store.applyMessages(done)
        return done.size
    }

    private fun applyState(m: Message, s: SyncedState) = m.copy(
        status = Status.of(s.status), snoozeUntil = s.snoozeUntil, back = false,
        rating = Rating.of(s.rating), categories = s.categories, labels = s.labels,
    )

    private suspend fun buildDoc(device: String, stamps: Map<String, Long>, now: Long): SyncDoc {
        val msgs = store.syncMessages()
        val states = msgs.mapNotNull { m ->
            val at = stamps["m:" + keyOf(m)] ?: return@mapNotNull null
            SyncedState(keyOf(m), m.status.key, m.snoozeUntil, m.rating?.key, m.categories, m.labels, at)
        }
        val notes = msgs.filter { it.source == Source.NOTIFICATION && it.ts > now - 3L * 86_400_000L }.map {
            SyncedNote(keyOf(it), it.appId, it.from, it.group, it.subject, it.body, it.ts, it.mention)
        }
        val sent = store.syncSent().map {
            SyncedSent(it.id, it.appId, it.account, it.to, it.subject, it.ts, it.due, it.state.name, it.nudges, it.replyToId,
                stamps[SyncStamps.sent(it.id)] ?: it.ts)
        }
        val rules = store.syncRules().map { SyncedRule(it.id, it.field.key, it.value, it.rating?.key, it.category, it.label, it.vip, it.enabled) }
        val u = store.syncUser()
        val st = store.syncSettings()
        return SyncDoc(
            device = device, deviceName = deviceName, at = now, states = states, notes = notes, sent = sent,
            rules = rules, rulesAt = stamps[SyncStamps.RULES] ?: 0,
            user = SyncedUser(u.vips, u.aliases, u.categories, u.labels), userAt = stamps[SyncStamps.USER] ?: 0,
            settings = SyncedSettings(st.signature, st.autoRate, st.confidence, st.keepUnreadUntilReply, st.hideSpam,
                st.groupConversations, st.recentDays, st.followUpDays, st.weekStart, st.myNames),
            settingsAt = stamps[SyncStamps.SETTINGS] ?: 0,
            learner = store.syncLearner().mapValues { (_, s) -> SyncedSignal(s.ratings.toMap(), s.categories.toMap(), s.labels.toMap()) },
        )
    }

    private fun decodeMap(raw: String?): MutableMap<String, String> =
        raw?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }?.toMutableMap() ?: mutableMapOf()
    private fun decodePending(raw: String?): MutableMap<String, SyncedState> =
        raw?.let { runCatching { json.decodeFromString<Map<String, SyncedState>>(it) }.getOrNull() }?.toMutableMap() ?: mutableMapOf()

    companion object {
        private fun norm(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase()

        /**
         * The same message on every device. Messages from full connections have the same id everywhere;
         * notification messages are matched by app, sender, chat and text.
         */
        fun keyOf(m: Message): String =
            if (m.source == Source.NOTIFICATION) "n:" + sha("${m.appId}|${norm(m.from)}|${norm(m.group)}|${norm(m.body)}").take(32)
            else "i:" + m.id

        fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

        /** Max of each count: merging the same learning twice changes nothing. */
        fun mergeSignals(local: Map<String, Learner.Signal>, remote: Map<String, Learner.Signal>): Map<String, Learner.Signal> {
            val out = local.mapValues { (_, s) -> Learner.Signal(s.ratings.toMutableMap(), s.categories.toMutableMap(), s.labels.toMutableMap()) }.toMutableMap()
            for ((k, r) in remote) {
                val s = out.getOrPut(k) { Learner.Signal() }
                r.ratings.forEach { (v, c) -> s.ratings.merge(v, c, ::maxOf) }
                r.categories.forEach { (v, c) -> s.categories.merge(v, c, ::maxOf) }
                r.labels.forEach { (v, c) -> s.labels.merge(v, c, ::maxOf) }
            }
            return out
        }
    }
}
