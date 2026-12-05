package com.oneinbox.app.data

import com.oneinbox.app.cloud.CloudSync
import com.oneinbox.app.cloud.SyncStamps
import com.oneinbox.app.cloud.SyncStore
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.data.db.AppDatabase
import com.oneinbox.app.data.db.KvEntity
import com.oneinbox.app.data.db.MessageEntity
import com.oneinbox.app.data.db.OutboxEntity
import com.oneinbox.app.data.db.RuleEntity
import com.oneinbox.app.data.db.SentEntity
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class Repository(
    private val db: AppDatabase,
    val store: SettingsStore,
    private val scope: CoroutineScope,
) : SyncStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val learnMutex = Mutex()
    private var learner = Learner()
    private val learnerVersion = MutableStateFlow(0)

    /** Set by the app container once connections exist. */
    var connectors: Map<Source, Connector> = emptyMap()
    var onChanged: () -> Unit = {}

    init {
        // Changes to settings and the user's lists are stamped for Google Drive sync.
        store.onUserChange = { key -> touch(listOf(key)); onChanged() }
        scope.launch {
            learner = loadLearner()
            learnerVersion.value++
        }
    }

    val state: StateFlow<InboxState> = combine(
        db.messages().observeAll(),
        db.rules().observe(),
        db.sent().observe(),
        db.accounts().observe(),
        combine(store.settings, store.user, learnerVersion) { s, u, _ -> s to u },
    ) { msgs, rules, sent, accounts, (settings, user) ->
        com.oneinbox.app.domain.Apps.setCustom(user.customApps.map { it.toApp() })
        val domainRules = rules.map { it.toDomain() }
        val brain = Brain(
            rules = domainRules,
            vips = user.vips,
            aliases = user.aliases,
            learner = Learner(learner.snapshot),
            autoRate = settings.autoRate,
            confidence = Learner.Confidence.of(settings.confidence),
            groupConversations = settings.groupConversations,
            hideSpam = settings.hideSpam,
        )
        InboxState(msgs.map { it.toDomain() }, domainRules, sent.map { it.toDomain() }, accounts, settings, user, brain, true)
    }.stateIn(scope, SharingStarted.Eagerly, InboxState())

    /** The state once the database and settings have been read (worker processes start empty). */
    suspend fun loaded(): InboxState = state.first { it.loaded }

    // ---------------- messages ----------------

    suspend fun message(id: String): Message? = db.messages().get(id)?.toDomain()

    /**
     * Saves messages from a sync or a notification. Keeps everything the user set
     * (rating, labels, snooze, draft); only lets the server mark something read, never unread.
     */
    suspend fun ingest(incoming: List<Message>): List<Message> {
        if (incoming.isEmpty()) return emptyList()
        val existing = db.messages().getMany(incoming.map { it.id }).associateBy { it.id }
        val fresh = mutableListOf<Message>()
        val merged = incoming.map { m ->
            // Apps re-post notifications (new time, same text): match those to the message already here,
            // so one the user marked done stays done instead of coming back as a new unread message.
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
        db.messages().upsert(merged.map(MessageEntity::from))
        onChanged()
        return fresh
    }

    private fun norm(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase()

    /** The message a re-posted notification repeats: same app, sender, chat and text within a week. */
    private suspend fun repostOf(m: Message): Message? {
        val body = norm(m.body)
        if (body.length < 12) return null // "ok", "👍": too short to tell a repeat from a new message
        return db.messages().inWindow(m.appId, m.ts - 7 * 86_400_000L, m.ts + 3_600_000L).map { it.toDomain() }
            .firstOrNull { it.source == Source.NOTIFICATION && it.id != m.id && it.from == m.from && it.group == m.group && norm(it.body) == body }
    }

    /**
     * For each message that came through a full connection, removes the notification copy of it,
     * moving over the rating, labels, status and snooze the user gave the copy.
     */
    suspend fun absorbNotificationCopies(fresh: List<Message>, same: (Message, Message) -> Boolean) {
        if (fresh.isEmpty()) return
        val drop = mutableListOf<String>()
        val keep = mutableListOf<MessageEntity>()
        for (api in fresh) {
            val copies = db.messages().inWindow(api.appId, api.ts - 45 * 60_000L, api.ts + 45 * 60_000L)
                .map { it.toDomain() }.filter { it.source == Source.NOTIFICATION && it.id !in drop && same(api, it) }
            if (copies.isEmpty()) continue
            val c = copies.first()
            keep += MessageEntity.from(api.copy(
                rating = api.rating ?: c.rating, categories = (api.categories + c.categories).distinct(),
                labels = (api.labels + c.labels).distinct(), status = if (c.status != Status.WAITING) c.status else api.status,
                snoozeUntil = api.snoozeUntil ?: c.snoozeUntil, draft = api.draft.ifBlank { c.draft },
            ))
            drop += copies.map { it.id }
        }
        if (drop.isEmpty()) return
        db.messages().upsert(keep)
        db.messages().delete(drop)
        onChanged()
    }

    suspend fun markDone(ids: List<String>) = setStatus(ids, Status.READ)
    suspend fun markUnread(ids: List<String>) = setStatus(ids, Status.WAITING)

    private fun touch(keys: Collection<String>) { scope.launch { SyncStamps.touch(this@Repository, keys) } }
    private suspend fun touchMessages(ids: List<String>) = touch(db.messages().getMany(ids).map { SyncStamps.message(it.toDomain()) })

    private suspend fun setStatus(ids: List<String>, status: Status) {
        db.messages().setStatus(ids, status.key)
        touchMessages(ids)
        // Done means done: a snooze on it must not bring it back later.
        if (status != Status.WAITING) db.messages().setSnooze(ids, null)
        onChanged()
        val settings = store.current()
        db.messages().getMany(ids).map { it.toDomain() }.forEach { m ->
            if (m.source == Source.NOTIFICATION && !settings.markReadInSourceApp) return@forEach
            scope.launch { runCatching { connectors[m.source]?.setRead(m, status != Status.WAITING) } }
        }
    }

    suspend fun opened(id: String) {
        db.messages().clearBack(id)
        if (!store.current().keepUnreadUntilReply) markDone(listOf(id))
    }

    suspend fun snooze(ids: List<String>, until: Long?) { db.messages().setSnooze(ids, until); touchMessages(ids); onChanged() }
    suspend fun wakeSnoozed(now: Long = System.currentTimeMillis()): Int = db.messages().wakeSnoozed(now).also { if (it > 0) onChanged() }
    suspend fun nextSnooze(): Long? = db.messages().nextSnooze()
    suspend fun saveDraft(id: String, text: String) = db.messages().setDraft(id, text)

    /** Restores messages exactly as they were (for Undo). */
    suspend fun restore(snapshot: List<Message>) { db.messages().upsert(snapshot.map(MessageEntity::from)); touch(snapshot.map { SyncStamps.message(it) }); onChanged() }

    suspend fun snapshot(ids: List<String>): List<Message> = db.messages().getMany(ids).map { it.toDomain() }

    /** Rates/categorizes/labels and teaches the learner. Empty values on a multi-select keep what each message had. */
    suspend fun rate(
        ids: List<String>, rating: Rating?, categories: List<String>, labels: List<String>,
        multi: Boolean, alsoFromSameSender: Boolean = false, makeRule: Boolean = false, vip: Boolean? = null,
    ) {
        val brain = loaded().brain
        val targets = db.messages().getMany(ids).map { it.toDomain() }.toMutableList()
        if (alsoFromSameSender && targets.size == 1) {
            val from = targets[0].from
            targets += db.messages().all().map { it.toDomain() }.filter { it.from == from && it.id != targets[0].id }
        }
        val updated = targets.mapIndexed { i, m ->
            if (multi || i > 0) m.copy(
                rating = rating ?: m.rating,
                categories = (m.categories + categories).distinct(),
                labels = (m.labels + labels).distinct(),
            ) else m.copy(rating = rating, categories = categories, labels = labels)
        }
        db.messages().upsert(updated.map(MessageEntity::from))
        touch(updated.map { SyncStamps.message(it) })
        learnMutex.withLock {
            updated.forEach { learner.learn(it, brain.canon(it.from)) }
            saveLearner()
        }
        if (!multi && targets.isNotEmpty()) {
            val name = brain.canon(targets[0].from)
            if (vip != null) store.updateUser { u -> u.copy(vips = if (vip) u.vips + name else u.vips - name) }
            if (makeRule && (rating != null || categories.isNotEmpty() || labels.isNotEmpty())) {
                addRule(Rule(newId(), RuleField.FROM, name, rating, categories.firstOrNull().orEmpty(), labels.firstOrNull().orEmpty()))
            }
        }
        onChanged()
    }

    // ---------------- replies ----------------

    /** Sends now, or queues it in the outbox when [sendAt] is in the future or the network fails. */
    suspend fun reply(messageId: String, r: ReplyRequest, sendAt: Long? = null): SendResult {
        val original = message(messageId) ?: return SendResult.Failed("Message not found", false)
        // A message seen only as a notification, from an app that is also connected fully: answer through the connection.
        val m = if (original.source == Source.NOTIFICATION) fullCopy(original) ?: original else original
        if (sendAt != null && sendAt > System.currentTimeMillis()) {
            db.outbox().upsert(OutboxEntity(newId(), m.id, json.encodeToString(r), sendAt, 0, ""))
            afterReply(m, r)
            if (original.id != m.id) db.messages().setStatus(listOf(original.id), Status.REPLIED.key)
            return SendResult.Sent
        }
        val c = connectors[m.source] ?: return SendResult.Failed("This app isn't connected", false)
        val res = runCatching { c.reply(m, r) }.getOrElse { SendResult.Failed(it.message ?: "Couldn't send", true) }
        when (res) {
            SendResult.Sent -> { afterReply(m, r); if (original.id != m.id) db.messages().setStatus(listOf(original.id), Status.REPLIED.key) }
            is SendResult.Failed -> if (res.retryable) {
                db.outbox().upsert(OutboxEntity(newId(), m.id, json.encodeToString(r), System.currentTimeMillis() + 60_000, 1, res.reason))
            }
        }
        return res
    }

    /** The same message as it came through a full connection (Gmail, Outlook, IMAP, Slack…), if it has arrived. */
    suspend fun fullCopy(n: Message): Message? =
        db.messages().inWindow(n.appId, n.ts - 45 * 60_000L, n.ts + 45 * 60_000L).map { it.toDomain() }
            .firstOrNull { it.source != Source.NOTIFICATION && com.oneinbox.app.domain.sameMessage(it, n) }

    /** True when the app this message came from also has a full connection (so replies can go through it). */
    suspend fun hasFullConnection(appId: String) = accounts().any { it.appId == appId }

    private suspend fun afterReply(m: Message, r: ReplyRequest) {
        val st = loaded()
        val ids = st.brain.actionIds(m.id, st.messages, System.currentTimeMillis()) + m.id
        db.messages().setStatus(ids.distinct(), Status.REPLIED.key)
        touchMessages(ids.distinct())
        db.messages().setDraft(m.id, "")
        if (r.followUpDays > 0) {
            val now = System.currentTimeMillis()
            val item = SentItem(newId(), m.appId, m.account, m.from,
                m.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), ""),
                now, now + r.followUpDays * 86_400_000L, replyToId = m.id)
            db.sent().upsert(SentEntity.from(item))
            touch(listOf(SyncStamps.sent(item.id)))
        }
        onChanged()
    }

    /** Called by the outbox worker. */
    suspend fun flushOutbox(now: Long = System.currentTimeMillis()): Long? {
        for (o in db.outbox().due(now)) {
            val m = message(o.messageId)
            val r = runCatching { json.decodeFromString<ReplyRequest>(o.request) }.getOrNull()
            if (m == null || r == null) { db.outbox().delete(o.id); continue }
            val res = runCatching { connectors[m.source]?.reply(m, r) }.getOrNull() ?: SendResult.Failed("Not connected", false)
            if (res == SendResult.Sent || o.attempts >= 5 || (res is SendResult.Failed && !res.retryable)) db.outbox().delete(o.id)
            else db.outbox().upsert(o.copy(attempts = o.attempts + 1, sendAt = now + (o.attempts + 1) * 5 * 60_000L, lastError = (res as? SendResult.Failed)?.reason.orEmpty()))
        }
        return db.outbox().next()
    }

    suspend fun rsvp(id: String, response: RsvpResponse): SendResult {
        val m = message(id) ?: return SendResult.Failed("Message not found", false)
        val c = connectors[m.source] ?: return SendResult.Failed("This app isn't connected", false)
        val res = runCatching { c.rsvp(m, response) }.getOrElse { SendResult.Failed(it.message ?: "Couldn't answer", true) }
        if (res == SendResult.Sent) { db.messages().setRsvp(id, response.key); onChanged() }
        return res
    }

    // ---------------- follow-ups ----------------

    suspend fun followUpSent(id: String, days: Int) {
        val s = db.sent().get(id)?.toDomain() ?: return
        db.sent().upsert(SentEntity.from(s.copy(nudges = s.nudges + 1, due = System.currentTimeMillis() + days.coerceAtLeast(1) * 86_400_000L)))
        touch(listOf(SyncStamps.sent(id)))
    }
    suspend fun setSentState(id: String, state: SentState) {
        val s = db.sent().get(id)?.toDomain() ?: return
        db.sent().upsert(SentEntity.from(s.copy(state = state)))
        touch(listOf(SyncStamps.sent(id)))
    }
    suspend fun dueFollowUps(now: Long) = db.sent().due(now).map { it.toDomain() }

    /** "Waiting on others" items: done = answered, snooze = remind me later, unread = waiting again. */
    suspend fun sentItems(ids: List<String>) = ids.mapNotNull { db.sent().get(it)?.toDomain() }
    suspend fun setSentStates(ids: List<String>, state: SentState) {
        sentItems(ids).forEach { db.sent().upsert(SentEntity.from(it.copy(state = state))) }; touch(ids.map { SyncStamps.sent(it) }); onChanged()
    }
    suspend fun snoozeSent(ids: List<String>, until: Long) {
        sentItems(ids).forEach { db.sent().upsert(SentEntity.from(it.copy(due = until, state = SentState.OPEN))) }; touch(ids.map { SyncStamps.sent(it) }); onChanged()
    }
    suspend fun restoreSent(items: List<SentItem>) { items.forEach { db.sent().upsert(SentEntity.from(it)) }; touch(items.map { SyncStamps.sent(it.id) }); onChanged() }

    // ---------------- rules, people, learning ----------------

    suspend fun addRule(r: Rule) { db.rules().upsert(RuleEntity.from(r, System.currentTimeMillis())); touch(listOf(SyncStamps.RULES)) }
    suspend fun deleteRule(id: String) { db.rules().delete(id); touch(listOf(SyncStamps.RULES)) }
    suspend fun setRuleEnabled(id: String, on: Boolean) { db.rules().setEnabled(id, on); touch(listOf(SyncStamps.RULES)) }

    suspend fun toggleVip(name: String) = store.updateUser { u -> u.copy(vips = if (name in u.vips) u.vips - name else u.vips + name) }

    /** Treats [other] as the same person as [contact] from now on. */
    suspend fun link(other: String, contact: String) {
        if (other == contact) return
        store.updateUser { u ->
            val a = u.aliases.mapValues { (_, v) -> if (v == other) contact else v } + (other to contact)
            u.copy(aliases = a, vips = u.vips.map { if (it == other) contact else it }.toSet())
        }
    }
    suspend fun unlinkAll(contact: String) = store.updateUser { u -> u.copy(aliases = u.aliases.filterValues { it != contact }) }

    fun learnedSnapshot(): Map<String, Learner.Signal> = learner.snapshot

    suspend fun forgetSignal(key: String) = learnMutex.withLock { learner.forget(key); saveLearner(); learnerVersion.value++ }
    suspend fun resetLearning() = learnMutex.withLock { learner.clear(); saveLearner(); learnerVersion.value++ }

    // ---------------- accounts ----------------

    suspend fun upsertAccount(a: AccountEntity) = db.accounts().upsert(a)
    suspend fun accounts() = db.accounts().all()
    suspend fun account(id: String) = db.accounts().get(id)
    suspend fun setAccountHealth(id: String, health: String) = db.accounts().setHealth(id, health)
    suspend fun accountSynced(id: String) = db.accounts().synced(id, System.currentTimeMillis())
    suspend fun removeAccount(a: AccountEntity) {
        db.accounts().delete(a.id)
        db.messages().deleteAccount(a.address, a.source)
        onChanged()
    }

    suspend fun existingByExternal(source: Source, externalId: String) = db.messages().byExternal(source.name, externalId)?.toDomain()
    suspend fun inWindow(appId: String, from: Long, to: Long) = db.messages().inWindow(appId, from, to).map { it.toDomain() }
    suspend fun prune(olderThanDays: Int = 45) = db.messages().prune(System.currentTimeMillis() - olderThanDays * 86_400_000L)

    // ---------------- learner persistence ----------------

    @Serializable
    private data class SignalDto(val r: Map<String, Int> = emptyMap(), val c: Map<String, Int> = emptyMap(), val l: Map<String, Int> = emptyMap())

    private suspend fun loadLearner(): Learner {
        val raw = db.kv().get("learner") ?: return Learner()
        val map = runCatching { json.decodeFromString<Map<String, SignalDto>>(raw) }.getOrNull() ?: return Learner()
        return Learner(map.mapValues { (_, d) -> Learner.Signal(d.r.toMutableMap(), d.c.toMutableMap(), d.l.toMutableMap()) })
    }

    private suspend fun saveLearner() {
        val dto = learner.snapshot.mapValues { (_, s) -> SignalDto(s.ratings, s.categories, s.labels) }
        db.kv().put(KvEntity("learner", json.encodeToString(dto)))
        learnerVersion.value++
    }

    // ---------------- Google Drive sync (see cloud/CloudSync.kt) ----------------

    override suspend fun syncMessages() = db.messages().all().map { it.toDomain() }
    override suspend fun syncSent() = db.sent().observe().first().map { it.toDomain() }
    override suspend fun syncRules() = db.rules().observe().first().map { it.toDomain() }
    override suspend fun syncUser() = store.currentUser()
    override suspend fun syncSettings() = store.current()
    override fun syncLearner(): Map<String, Learner.Signal> = learner.snapshot
    override suspend fun syncKv(key: String): String? = db.kv().get(key)
    override suspend fun putSyncKv(key: String, value: String) = db.kv().put(KvEntity(key, value))
    override suspend fun applyMessages(list: List<Message>) { db.messages().upsert(list.map(MessageEntity::from)); onChanged() }
    override suspend fun applySent(list: List<SentItem>) { list.forEach { db.sent().upsert(SentEntity.from(it)) }; onChanged() }
    override suspend fun applyRules(list: List<Rule>) {
        val keep = list.map { it.id }.toSet()
        db.rules().observe().first().filter { it.id !in keep }.forEach { db.rules().delete(it.id) }
        val now = System.currentTimeMillis()
        list.forEach { db.rules().upsert(RuleEntity.from(it, now)) }
    }
    override suspend fun applyUser(f: (UserData) -> UserData) = store.updateUserQuietly(f)
    override suspend fun applySettings(f: (Settings) -> Settings) = store.updateQuietly(f)
    override suspend fun mergeLearner(remote: Map<String, Learner.Signal>) = learnMutex.withLock {
        learner = Learner(CloudSync.mergeSignals(learner.snapshot, remote))
        saveLearner()
    }

    companion object {
        fun newId() = UUID.randomUUID().toString()
    }
}
