package com.oneinbox.app.data

import com.oneinbox.app.cloud.CloudSync
import com.oneinbox.app.cloud.SyncStamps
import com.oneinbox.app.cloud.SyncStore
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Brain
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import com.oneinbox.app.domain.sameMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Settings and the user's lists, kept in the data file. Same calls as the Android SettingsStore. */
class SettingsStore(private val file: DbFile, private val onUserChange: (String) -> Unit) {
    val settings: StateFlow<Settings> get() = _settings
    val user: StateFlow<UserData> get() = _user
    private val _settings = file.db.map { it.settings }.stateIn(CoroutineScope(kotlinx.coroutines.Dispatchers.Default), SharingStarted.Eagerly, file.current.settings)
    private val _user = file.db.map { it.user }.stateIn(CoroutineScope(kotlinx.coroutines.Dispatchers.Default), SharingStarted.Eagerly, file.current.user)

    fun current() = file.current.settings
    fun currentUser() = file.current.user

    /** A change by the user (synced to the other devices). */
    fun update(f: (Settings) -> Settings) { file.update { it.copy(settings = f(it.settings)) }; onUserChange(SyncStamps.SETTINGS) }
    fun updateUser(f: (UserData) -> UserData) { file.update { it.copy(user = f(it.user)) }; onUserChange(SyncStamps.USER) }

    /** A change that came from sync (not stamped again). */
    fun updateQuietly(f: (Settings) -> Settings) = file.update { it.copy(settings = f(it.settings)) }
    fun updateUserQuietly(f: (UserData) -> UserData) = file.update { it.copy(user = f(it.user)) }
}

/**
 * Windows: the same calls as the Android Repository, on top of one data file (see [DbFile]).
 * Every change the user makes is stamped so Google Drive sync knows which device changed it last.
 */
class Repository(private val file: DbFile, private val scope: CoroutineScope) : SyncStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val store = SettingsStore(file) { key -> touch(listOf(key)); onChanged() }

    var connectors: Map<Source, Connector> = emptyMap()
    var onChanged: () -> Unit = {}

    private var learner = Learner(file.current.learner.mapValues { (_, d) -> Learner.Signal(d.r.toMutableMap(), d.c.toMutableMap(), d.l.toMutableMap()) })

    val state: StateFlow<InboxState> = file.db.map { db ->
        Apps.setCustom(db.user.customApps.map { it.toApp() })
        val rules = db.rules.map { it.toDomain() }
        val brain = Brain(
            rules = rules, vips = db.user.vips, aliases = db.user.aliases, learner = Learner(learner.snapshot),
            autoRate = db.settings.autoRate, confidence = Learner.Confidence.of(db.settings.confidence),
            groupConversations = db.settings.groupConversations, hideSpam = db.settings.hideSpam,
        )
        InboxState(db.messages.map { it.toDomain() }, rules, db.sent.map { it.toDomain() }, db.accounts, db.settings, db.user, brain, true)
    }.stateIn(scope, SharingStarted.Eagerly, InboxState())

    fun loaded(): InboxState = state.value.takeIf { it.loaded } ?: run {
        val db = file.current
        InboxState(db.messages.map { it.toDomain() }, db.rules.map { it.toDomain() }, db.sent.map { it.toDomain() }, db.accounts,
            db.settings, db.user, Brain(rules = db.rules.map { it.toDomain() }, vips = db.user.vips, aliases = db.user.aliases,
                learner = Learner(learner.snapshot)), true)
    }

    private val msgs get() = file.current.messages
    private fun saveMessages(list: List<Message>) {
        if (list.isEmpty()) return
        val byId = list.associateBy { it.id }
        file.update { db ->
            val existing = db.messages.map { m -> byId[m.id]?.let(MessageDto::from) ?: m }
            val known = db.messages.map { it.id }.toHashSet()
            db.copy(messages = existing + list.filter { it.id !in known }.map(MessageDto::from))
        }
        onChanged()
    }
    private fun touch(keys: Collection<String>) { scope.launch { SyncStamps.touch(this@Repository, keys) } }
    private fun touchMessages(list: List<Message>) = touch(list.map { SyncStamps.message(it) })

    // ---------------- messages ----------------

    fun message(id: String): Message? = msgs.firstOrNull { it.id == id }?.toDomain()

    fun ingest(incoming: List<Message>): List<Message> {
        if (incoming.isEmpty()) return emptyList()
        val existing = msgs.associateBy { it.id }
        val fresh = mutableListOf<Message>()
        val merged = incoming.map { m ->
            val old = existing[m.id]?.toDomain() ?: if (m.source == Source.NOTIFICATION) repostOf(m) else null
            if (old == null) { fresh += m; m }
            else old.copy(
                subject = m.subject.ifBlank { old.subject },
                body = if (m.body.length > old.body.length) m.body else old.body,
                status = if (old.status == Status.WAITING && m.status != Status.WAITING) m.status else old.status,
                notificationKey = m.notificationKey.ifBlank { old.notificationKey },
                attachment = m.attachment.ifBlank { old.attachment },
                invite = m.invite.ifBlank { old.invite },
                mention = old.mention || m.mention,
            )
        }
        saveMessages(merged)
        return fresh
    }

    private fun norm(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun repostOf(m: Message): Message? {
        val body = norm(m.body)
        if (body.length < 12) return null
        return inWindow(m.appId, m.ts - 7 * 86_400_000L, m.ts + 3_600_000L)
            .firstOrNull { it.source == Source.NOTIFICATION && it.id != m.id && it.from == m.from && it.group == m.group && norm(it.body) == body }
    }

    fun absorbNotificationCopies(fresh: List<Message>, same: (Message, Message) -> Boolean) {
        if (fresh.isEmpty()) return
        val drop = mutableSetOf<String>()
        val keep = mutableListOf<Message>()
        for (api in fresh) {
            val copies = inWindow(api.appId, api.ts - 45 * 60_000L, api.ts + 45 * 60_000L)
                .filter { it.source == Source.NOTIFICATION && it.id !in drop && same(api, it) }
            if (copies.isEmpty()) continue
            val c = copies.first()
            keep += api.copy(
                rating = api.rating ?: c.rating, categories = (api.categories + c.categories).distinct(),
                labels = (api.labels + c.labels).distinct(), status = if (c.status != Status.WAITING) c.status else api.status,
                snoozeUntil = api.snoozeUntil ?: c.snoozeUntil, draft = api.draft.ifBlank { c.draft },
            )
            drop += copies.map { it.id }
        }
        if (drop.isEmpty()) return
        file.update { db -> db.copy(messages = db.messages.filter { it.id !in drop }) }
        saveMessages(keep)
    }

    fun markDone(ids: List<String>) = setStatus(ids, Status.READ)
    fun markUnread(ids: List<String>) = setStatus(ids, Status.WAITING)

    private fun setStatus(ids: List<String>, status: Status) {
        val set = ids.toSet()
        val changed = msgs.filter { it.id in set }.map { it.toDomain() }
            .map { it.copy(status = status, snoozeUntil = if (status != Status.WAITING) null else it.snoozeUntil) }
        saveMessages(changed)
        touchMessages(changed)
        val settings = store.current()
        changed.forEach { m ->
            if (m.source == Source.NOTIFICATION && !settings.markReadInSourceApp) return@forEach
            scope.launch { runCatching { connectors[m.source]?.setRead(m, status != Status.WAITING) } }
        }
    }

    fun opened(id: String) {
        message(id)?.let { if (it.back) saveMessages(listOf(it.copy(back = false))) }
        if (!store.current().keepUnreadUntilReply) markDone(listOf(id))
    }

    fun snooze(ids: List<String>, until: Long?) {
        val set = ids.toSet()
        val changed = msgs.filter { it.id in set }.map { it.toDomain().copy(snoozeUntil = until) }
        saveMessages(changed); touchMessages(changed)
    }

    fun wakeSnoozed(now: Long = System.currentTimeMillis()): Int {
        val due = msgs.filter { (it.snoozeUntil ?: Long.MAX_VALUE) <= now }.map { it.toDomain().copy(snoozeUntil = null, back = true, status = Status.WAITING) }
        saveMessages(due)
        return due.size
    }
    fun saveDraft(id: String, text: String) { message(id)?.let { saveMessages(listOf(it.copy(draft = text))) } }
    fun restore(snapshot: List<Message>) { saveMessages(snapshot); touchMessages(snapshot) }
    fun snapshot(ids: List<String>): List<Message> = ids.toSet().let { s -> msgs.filter { it.id in s }.map { it.toDomain() } }

    fun rate(
        ids: List<String>, rating: Rating?, categories: List<String>, labels: List<String>,
        multi: Boolean, alsoFromSameSender: Boolean = false, makeRule: Boolean = false, vip: Boolean? = null,
    ) {
        val brain = loaded().brain
        val targets = snapshot(ids).toMutableList()
        if (alsoFromSameSender && targets.size == 1) {
            val from = targets[0].from
            targets += msgs.map { it.toDomain() }.filter { it.from == from && it.id != targets[0].id }
        }
        val updated = targets.mapIndexed { i, m ->
            if (multi || i > 0) m.copy(rating = rating ?: m.rating, categories = (m.categories + categories).distinct(), labels = (m.labels + labels).distinct())
            else m.copy(rating = rating, categories = categories, labels = labels)
        }
        updated.forEach { learner.learn(it, brain.canon(it.from)) }
        saveLearner()
        saveMessages(updated); touchMessages(updated)
        if (!multi && targets.isNotEmpty()) {
            val name = brain.canon(targets[0].from)
            if (vip != null) store.updateUser { u -> u.copy(vips = if (vip) u.vips + name else u.vips - name) }
            if (makeRule && (rating != null || categories.isNotEmpty() || labels.isNotEmpty())) {
                addRule(Rule(newId(), RuleField.FROM, name, rating, categories.firstOrNull().orEmpty(), labels.firstOrNull().orEmpty()))
            }
        }
    }

    // ---------------- replies ----------------

    suspend fun reply(messageId: String, r: ReplyRequest, sendAt: Long? = null): SendResult {
        val original = message(messageId) ?: return SendResult.Failed("Message not found", false)
        val m = if (original.source == Source.NOTIFICATION) fullCopy(original) ?: original else original
        if (sendAt != null && sendAt > System.currentTimeMillis()) {
            file.update { it.copy(outbox = it.outbox + OutboxDto(newId(), m.id, json.encodeToString(r), sendAt, 0, "")) }
            afterReply(m, r)
            if (original.id != m.id) setStatus(listOf(original.id), Status.REPLIED)
            return SendResult.Sent
        }
        val c = connectors[m.source] ?: return SendResult.Failed(
            if (m.source == Source.NOTIFICATION) "Answer this one in ${Apps.get(m.appId).name} on your phone or PC" else "This app isn't connected", false)
        val res = runCatching { c.reply(m, r) }.getOrElse { SendResult.Failed(it.message ?: "Couldn't send", true) }
        when (res) {
            SendResult.Sent -> { afterReply(m, r); if (original.id != m.id) setStatus(listOf(original.id), Status.REPLIED) }
            is SendResult.Failed -> if (res.retryable) {
                file.update { it.copy(outbox = it.outbox + OutboxDto(newId(), m.id, json.encodeToString(r), System.currentTimeMillis() + 60_000, 1, res.reason)) }
            }
        }
        return res
    }

    fun fullCopy(n: Message): Message? = inWindow(n.appId, n.ts - 45 * 60_000L, n.ts + 45 * 60_000L)
        .firstOrNull { it.source != Source.NOTIFICATION && sameMessage(it, n) }

    fun hasFullConnection(appId: String) = accounts().any { it.appId == appId }

    private fun afterReply(m: Message, r: ReplyRequest) {
        val st = loaded()
        val ids = (st.brain.actionIds(m.id, st.messages, System.currentTimeMillis()) + m.id).distinct()
        setStatus(ids, Status.REPLIED)
        saveDraft(m.id, "")
        if (r.followUpDays > 0) {
            val now = System.currentTimeMillis()
            val item = SentItem(newId(), m.appId, m.account, m.from, m.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), ""),
                now, now + r.followUpDays * 86_400_000L, replyToId = m.id)
            file.update { it.copy(sent = it.sent + SentDto.from(item)) }
            touch(listOf(SyncStamps.sent(item.id)))
        }
    }

    suspend fun flushOutbox(now: Long = System.currentTimeMillis()): Long? {
        for (o in file.current.outbox.filter { it.sendAt <= now }) {
            val m = message(o.messageId)
            val r = runCatching { json.decodeFromString<ReplyRequest>(o.request) }.getOrNull()
            if (m == null || r == null) { file.update { db -> db.copy(outbox = db.outbox.filter { it.id != o.id }) }; continue }
            val res = runCatching { connectors[m.source]?.reply(m, r) }.getOrNull() ?: SendResult.Failed("Not connected", false)
            if (res == SendResult.Sent || o.attempts >= 5 || (res is SendResult.Failed && !res.retryable))
                file.update { db -> db.copy(outbox = db.outbox.filter { it.id != o.id }) }
            else file.update { db -> db.copy(outbox = db.outbox.map { if (it.id == o.id) it.copy(attempts = o.attempts + 1,
                sendAt = now + (o.attempts + 1) * 5 * 60_000L, lastError = (res as? SendResult.Failed)?.reason.orEmpty()) else it }) }
        }
        return file.current.outbox.minOfOrNull { it.sendAt }
    }

    suspend fun rsvp(id: String, response: RsvpResponse): SendResult {
        val m = message(id) ?: return SendResult.Failed("Message not found", false)
        val c = connectors[m.source] ?: return SendResult.Failed("This app isn't connected", false)
        val res = runCatching { c.rsvp(m, response) }.getOrElse { SendResult.Failed(it.message ?: "Couldn't answer", true) }
        if (res == SendResult.Sent) saveMessages(listOf(m.copy(inviteResponse = response)))
        return res
    }

    // ---------------- waiting on others ----------------

    private fun saveSent(items: List<SentItem>, stamp: Boolean = true) {
        val byId = items.associateBy { it.id }
        file.update { db ->
            val known = db.sent.map { it.id }.toSet()
            db.copy(sent = db.sent.map { s -> byId[s.id]?.let(SentDto::from) ?: s } + items.filter { it.id !in known }.map(SentDto::from))
        }
        if (stamp) touch(items.map { SyncStamps.sent(it.id) })
        onChanged()
    }
    fun sentItems(ids: List<String>) = ids.toSet().let { s -> file.current.sent.filter { it.id in s }.map { it.toDomain() } }
    fun followUpSent(id: String, days: Int) = sentItems(listOf(id)).forEach {
        saveSent(listOf(it.copy(nudges = it.nudges + 1, due = System.currentTimeMillis() + days.coerceAtLeast(1) * 86_400_000L)))
    }
    fun setSentStates(ids: List<String>, state: SentState) = saveSent(sentItems(ids).map { it.copy(state = state) })
    fun snoozeSent(ids: List<String>, until: Long) = saveSent(sentItems(ids).map { it.copy(due = until, state = SentState.OPEN) })
    fun restoreSent(items: List<SentItem>) = saveSent(items)
    fun dueFollowUps(now: Long) = file.current.sent.map { it.toDomain() }.filter { it.state == SentState.OPEN && it.due <= now }

    // ---------------- rules, people, learning ----------------

    fun addRule(r: Rule) {
        file.update { db -> db.copy(rules = db.rules.filter { it.id != r.id } + RuleDto.from(r, System.currentTimeMillis())) }
        touch(listOf(SyncStamps.RULES))
    }
    fun deleteRule(id: String) { file.update { db -> db.copy(rules = db.rules.filter { it.id != id }) }; touch(listOf(SyncStamps.RULES)) }
    fun setRuleEnabled(id: String, on: Boolean) {
        file.update { db -> db.copy(rules = db.rules.map { if (it.id == id) it.copy(enabled = on) else it }) }; touch(listOf(SyncStamps.RULES))
    }
    fun toggleVip(name: String) = store.updateUser { u -> u.copy(vips = if (name in u.vips) u.vips - name else u.vips + name) }
    fun link(other: String, contact: String) {
        if (other == contact) return
        store.updateUser { u ->
            val a = u.aliases.mapValues { (_, v) -> if (v == other) contact else v } + (other to contact)
            u.copy(aliases = a, vips = u.vips.map { if (it == other) contact else it }.toSet())
        }
    }
    fun unlinkAll(contact: String) = store.updateUser { u -> u.copy(aliases = u.aliases.filterValues { it != contact }) }

    fun learnedSnapshot(): Map<String, Learner.Signal> = learner.snapshot
    fun forgetSignal(key: String) { learner.forget(key); saveLearner() }
    fun resetLearning() { learner.clear(); saveLearner() }
    private fun saveLearner() {
        val dto = learner.snapshot.mapValues { (_, s) -> SignalDto(s.ratings.toMap(), s.categories.toMap(), s.labels.toMap()) }
        file.update { it.copy(learner = dto) }
    }

    // ---------------- accounts ----------------

    fun upsertAccount(a: AccountEntity) { file.update { db -> db.copy(accounts = db.accounts.filter { it.id != a.id } + a) }; onChanged() }
    fun accounts() = file.current.accounts
    fun account(id: String) = file.current.accounts.firstOrNull { it.id == id }
    fun setAccountHealth(id: String, health: String) = file.update { db -> db.copy(accounts = db.accounts.map { if (it.id == id) it.copy(health = health) else it }) }
    fun accountSynced(id: String) = file.update { db -> db.copy(accounts = db.accounts.map { if (it.id == id) it.copy(lastSync = System.currentTimeMillis(), health = "ok") else it }) }
    fun removeAccount(a: AccountEntity) {
        file.update { db -> db.copy(accounts = db.accounts.filter { it.id != a.id },
            messages = db.messages.filter { !(it.account == a.address && it.source == a.source) }) }
        onChanged()
    }

    fun inWindow(appId: String, from: Long, to: Long) = msgs.filter { it.appId == appId && it.ts in from..to }.map { it.toDomain() }
    fun prune(olderThanDays: Int = 45) {
        val cut = System.currentTimeMillis() - olderThanDays * 86_400_000L
        if (msgs.any { it.ts < cut && it.snoozeUntil == null }) file.update { db -> db.copy(messages = db.messages.filter { it.ts >= cut || it.snoozeUntil != null }) }
    }

    fun kv(key: String): String? = file.current.kv[key]
    fun putKv(key: String, value: String) = file.update { it.copy(kv = it.kv + (key to value)) }

    // ---------------- Google Drive sync ----------------

    override suspend fun syncMessages() = msgs.map { it.toDomain() }
    override suspend fun syncSent() = file.current.sent.map { it.toDomain() }
    override suspend fun syncRules() = file.current.rules.map { it.toDomain() }
    override suspend fun syncUser() = store.currentUser()
    override suspend fun syncSettings() = store.current()
    override fun syncLearner() = learner.snapshot
    override suspend fun syncKv(key: String) = kv(key)
    override suspend fun putSyncKv(key: String, value: String) = putKv(key, value)
    override suspend fun applyMessages(list: List<Message>) = saveMessages(list)
    override suspend fun applySent(list: List<SentItem>) = saveSent(list, stamp = false)
    override suspend fun applyRules(list: List<Rule>) {
        val now = System.currentTimeMillis()
        file.update { db -> db.copy(rules = list.map { RuleDto.from(it, now) }) }
    }
    override suspend fun applyUser(f: (UserData) -> UserData) = store.updateUserQuietly(f)
    override suspend fun applySettings(f: (Settings) -> Settings) = store.updateQuietly(f)
    override suspend fun mergeLearner(remote: Map<String, Learner.Signal>) {
        learner = Learner(CloudSync.mergeSignals(learner.snapshot, remote))
        saveLearner()
    }

    companion object {
        fun newId() = UUID.randomUUID().toString()
    }
}
