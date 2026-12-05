package com.oneinbox.app.cloud

import kotlinx.coroutines.sync.withLock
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
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.decodeFromJsonElement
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
    /** Version 2: categories, labels, VIPs, linked names, rules and shared settings, one entry each (see [Registers]). */
    val regs: Map<String, Reg> = emptyMap(),
)

/** One synced value: [v] null = deliberately removed. The newest change ([at], then device id [d]) wins on every device. */
@Serializable data class Reg(val v: String? = null, val at: Long, val d: String)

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

    /** Every read-change-write of the stamps goes through this lock, so a sync run can't erase a change made meanwhile. */
    val lock = kotlinx.coroutines.sync.Mutex()

    /** Records that the user just changed these items. */
    suspend fun touch(store: SyncStore, keys: Collection<String>, now: Long = System.currentTimeMillis()) = lock.withLock {
        if (keys.isEmpty()) return@withLock
        val m = decode(store.syncKv(KV))
        keys.forEach { m[it] = now }
        // Keep the list small: changes older than 60 days are of no use to another device.
        val old = now - 60L * 86_400_000L
        m.entries.removeAll { it.value < old && it.key.startsWith("m:") }
        store.putSyncKv(KV, encode(m))
    }

    /** Saves the stamps of a sync run, keeping any change the user made while it ran. */
    suspend fun save(store: SyncStore, stamps: MutableMap<String, Long>) = lock.withLock {
        decode(store.syncKv(KV)).forEach { (k, v) -> if (v > (stamps[k] ?: 0)) stamps[k] = v }
        store.putSyncKv(KV, encode(stamps))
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
        if (store.syncKv("sync.version") != "2") {
            // Sync format changed: read every device's file again.
            store.putSyncKv("sync.seen", "{}"); store.putSyncKv("sync.lastHash", ""); store.putSyncKv("sync.version", "2")
        }
        val files = drive.list()
        val regs = Registers(store, device, json)
        regs.detectLocal(now)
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
            regs.mergeRemote(doc.regs)
            seen[f.id] = f.modified
        }
        changed += applyPending(pending, stamps)
        changed += regs.applyAndSave(System.currentTimeMillis(), files.any { it.name.startsWith("oneinbox-") && it.name != myName })

        SyncStamps.save(store, stamps)
        store.putSyncKv("sync.pending", json.encodeToString(pending.filterValues { it.at > now - 14L * 86_400_000L }))
        store.putSyncKv("sync.seen", json.encodeToString(seen))

        // Upload this device's own file when something changed since the last upload.
        val mine = buildDoc(device, stamps, now).copy(regs = regs.table)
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
        // Apps this device reads through a full connection (Outlook, Gmail, Teams…) bring every message complete;
        // another device's notification copies of them would only come back as duplicates.
        val fullApps = local.filter { it.source != Source.NOTIFICATION }.map { it.appId }.toSet()
        // Changes the user made here since this run started win over the other device's older ones.
        SyncStamps.decode(store.syncKv(SyncStamps.KV)).forEach { (k, v) -> if (v > (stamps[k] ?: 0)) stamps[k] = v }
        for (note in doc.notes) {
            if (note.appId in fullApps) continue
            if (stamps.containsKey("m:" + note.key)) continue // handled here before (done, rated…), even if gone since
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
        return SyncDoc(
            device = device, deviceName = deviceName, at = now, states = states, notes = notes, sent = sent,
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

/**
 * Categories, labels, VIPs, linked names, rules and shared settings, kept as one entry ("register") per item.
 *
 * - An item added on any device is added everywhere; an item deliberately removed is removed everywhere
 *   (the removal is stored as an entry with no value). An item that is merely missing — e.g. on a fresh
 *   install — removes nothing.
 * - When two devices change the same item, the newest change wins.
 * - A device whose lists are still the factory defaults when it joins takes the other devices' lists.
 * - A device that already has lists when it joins adds them as "oldest" entries, so they're kept unless
 *   another device deliberately removed them.
 *
 * Local changes are found by comparing the current state with the state after the previous sync ("base"),
 * so every way of changing a list (any screen, either app) is picked up.
 */
class Registers(private val store: SyncStore, private val device: String, private val json: kotlinx.serialization.json.Json) {
    var table: MutableMap<String, Reg> = mutableMapOf(); private set
    private var base: MutableMap<String, String> = mutableMapOf()
    private var adopt = false
    private var remoteSeen = false
    private var changed = false

    suspend fun detectLocal(now: Long) {
        table = store.syncKv("sync.regs")?.let { runCatching { json.decodeFromString<Map<String, Reg>>(it) }.getOrNull() }?.toMutableMap() ?: mutableMapOf()
        val stored = store.syncKv("sync.base")?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }
        adopt = store.syncKv("sync.adopt") == "1"
        val current = current()
        if (stored == null) {
            // First sync with this format on this device.
            base = current.toMutableMap()
            if (isFactory()) { adopt = true; store.putSyncKv("sync.adopt", "1") }
            else { current.forEach { (k, v) -> table[k] = Reg(v, 1, device) }; changed = true }
            return
        }
        base = stored.toMutableMap()
        diffInto(current, now)
    }

    private fun diffInto(current: Map<String, String>, now: Long) {
        for ((k, v) in current) if (base[k] != v) { table[k] = Reg(v, now, device); base[k] = v; changed = true }
        for (k in base.keys.toList()) if (k !in current) { table[k] = Reg(null, now, device); base.remove(k); changed = true }
    }

    fun mergeRemote(remote: Map<String, Reg>) {
        if (remote.isNotEmpty()) remoteSeen = true
        for ((k, r) in remote) {
            val l = table[k]
            if (l == null || r.at > l.at || (r.at == l.at && r.d > l.d)) { table[k] = r; changed = true }
        }
    }

    /** Writes the winning values into this device's lists and settings; returns how many groups changed. */
    suspend fun applyAndSave(now: Long, othersExist: Boolean): Int {
        // Changes the user made while the other devices' files were downloading.
        if (!adopt) diffInto(current(), now)
        if (adopt) {
            if (remoteSeen) { adopt = false; store.putSyncKv("sync.adopt", "0") }
            else if (othersExist) {
                // Another device is syncing but hasn't shared its lists yet: wait for them, change nothing here.
                store.putSyncKv("sync.regs", json.encodeToString(table.toMap()))
                return 0
            } else {
                // No other device has lists yet: this device's lists become the shared ones.
                current().forEach { (k, v) -> if (table[k] == null) table[k] = Reg(v, 1, device) }
                adopt = false; store.putSyncKv("sync.adopt", "0"); changed = true
            }
        }
        val want = table.filterValues { it.v != null }.mapValues { it.value.v!! }
        var n = 0
        val now0 = current()
        if (now0 != want) n = write(want)
        base = want.toMutableMap()
        store.putSyncKv("sync.regs", json.encodeToString(table.toMap()))
        store.putSyncKv("sync.base", json.encodeToString(base.toMap()))
        return n
    }

    private suspend fun isFactory(): Boolean {
        val u = store.syncUser(); val d = UserData()
        return u.categories == d.categories && u.labels == d.labels && u.vips.isEmpty() && u.aliases.isEmpty() && store.syncRules().isEmpty()
    }

    private suspend fun current(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        val u = store.syncUser()
        u.categories.forEach { m["c:" + it.lowercase()] = it }
        u.labels.forEach { m["l:" + it.lowercase()] = it }
        u.vips.forEach { m["v:$it"] = it }
        u.aliases.forEach { (k, v) -> m["a:$k"] = v }
        store.syncRules().forEach {
            m["r:" + it.id] = json.encodeToString(SyncedRule(it.id, it.field.key, it.value, it.rating?.key, it.category, it.label, it.vip, it.enabled))
        }
        val st = store.syncSettings()
        val ss = SyncedSettings(st.signature, st.autoRate, st.confidence, st.keepUnreadUntilReply, st.hideSpam,
            st.groupConversations, st.recentDays, st.followUpDays, st.weekStart, st.myNames)
        json.encodeToJsonElement(ss).let { it as kotlinx.serialization.json.JsonObject }
            .forEach { (k, v) -> m["s:$k"] = v.toString() }
        return m
    }

    private suspend fun write(want: Map<String, String>): Int {
        var n = 0
        val u = store.syncUser()
        fun ordered(prefix: String, now: List<String>): List<String> {
            val wanted = want.filterKeys { it.startsWith(prefix) }
            val keep = now.filter { (prefix + it.lowercase()) in wanted }
            val keepKeys = keep.map { prefix + it.lowercase() }.toSet()
            val added = wanted.filterKeys { it !in keepKeys }.entries.sortedBy { table[it.key]?.at ?: 0 }.map { it.value }
            return keep.map { wanted[prefix + it.lowercase()] ?: it } + added
        }
        val cats = ordered("c:", u.categories)
        val labels = ordered("l:", u.labels)
        val vips = want.filterKeys { it.startsWith("v:") }.values.toSet()
        val aliases = want.filterKeys { it.startsWith("a:") }.mapKeys { it.key.removePrefix("a:") }
        if (cats != u.categories || labels != u.labels || vips != u.vips || aliases != u.aliases) {
            store.applyUser { it.copy(categories = cats, labels = labels, vips = vips, aliases = aliases) }; n++
        }
        val rules = want.filterKeys { it.startsWith("r:") }.values.mapNotNull { runCatching { json.decodeFromString<SyncedRule>(it) }.getOrNull() }
            .map { r -> Rule(r.id, RuleField.of(r.field), r.value, Rating.of(r.rating), r.category, r.label, r.vip, r.enabled) }
        val haveRules = store.syncRules()
        if (rules.map { it.id }.toSet() != haveRules.map { it.id }.toSet() || rules.toSet() != haveRules.toSet()) { store.applyRules(rules); n++ }
        val sFields = want.filterKeys { it.startsWith("s:") }.mapKeys { it.key.removePrefix("s:") }
        if (sFields.isNotEmpty()) {
            val cur = store.syncSettings()
            val curObj = json.encodeToJsonElement(SyncedSettings(cur.signature, cur.autoRate, cur.confidence,
                cur.keepUnreadUntilReply, cur.hideSpam, cur.groupConversations, cur.recentDays, cur.followUpDays, cur.weekStart, cur.myNames))
                as kotlinx.serialization.json.JsonObject
            val merged = kotlinx.serialization.json.JsonObject(curObj + sFields.mapValues { json.parseToJsonElement(it.value) })
            val ss = runCatching { json.decodeFromJsonElement<SyncedSettings>(merged) }.getOrNull()
            if (ss != null && merged != curObj) {
                store.applySettings {
                    it.copy(signature = ss.signature, autoRate = ss.autoRate, confidence = ss.confidence, keepUnreadUntilReply = ss.keepUnreadUntilReply,
                        hideSpam = ss.hideSpam, groupConversations = ss.groupConversations, recentDays = ss.recentDays,
                        followUpDays = ss.followUpDays, weekStart = ss.weekStart, myNames = ss.myNames)
                }; n++
            }
        }
        return n
    }
}

/**
 * Brings back category and label names from everything that still uses them (messages, rules, what One Inbox
 * learned) and from the daily copies of the lists. Nothing is removed.
 */
object ListRecovery {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    @Serializable data class Backup(val day: String, val categories: List<String>, val labels: List<String>)

    /** Returns (categories added, labels added). */
    suspend fun recover(store: SyncStore): Pair<Int, Int> {
        val u = store.syncUser()
        val msgs = store.syncMessages()
        val rules = store.syncRules()
        val learned = store.syncLearner().values
        val backups = backups(store)
        val cats = (msgs.flatMap { it.categories } + rules.map { it.category } + learned.flatMap { it.categories.keys } + backups.flatMap { it.categories })
            .map { it.trim() }.filter { it.isNotEmpty() }
        val labels = (msgs.flatMap { it.labels } + rules.map { it.label } + learned.flatMap { it.labels.keys } + backups.flatMap { it.labels })
            .map { it.trim() }.filter { it.isNotEmpty() }
        fun addMissing(have: List<String>, found: List<String>): List<String> {
            val out = have.toMutableList()
            found.forEach { f -> if (out.none { it.equals(f, true) }) out += f }
            return out
        }
        val newCats = addMissing(u.categories, cats)
        val newLabels = addMissing(u.labels, labels)
        if (newCats != u.categories || newLabels != u.labels) store.applyUser { it.copy(categories = newCats, labels = newLabels) }
        return (newCats.size - u.categories.size) to (newLabels.size - u.labels.size)
    }

    /** Keeps one copy of the lists per day, for 14 days. */
    suspend fun dailyBackup(store: SyncStore) {
        val day = java.time.LocalDate.now().toString()
        val list = backups(store).filter { it.day != day }.takeLast(13).toMutableList()
        val u = store.syncUser()
        list += Backup(day, u.categories, u.labels)
        store.putSyncKv("backup.lists", json.encodeToString(list))
    }

    private suspend fun backups(store: SyncStore): List<Backup> =
        store.syncKv("backup.lists")?.let { runCatching { json.decodeFromString<List<Backup>>(it) }.getOrNull() }.orEmpty()
}
