package com.oneinbox.app.data

import com.oneinbox.app.data.db.AccountEntity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class MessageDto(
    val id: String, val appId: String, val account: String, val source: String, val from: String, val subject: String,
    val body: String, val ts: Long, val fromAddress: String = "", val group: String = "", val externalId: String = "",
    val threadId: String = "", val rating: String? = null, val categories: List<String> = emptyList(),
    val labels: List<String> = emptyList(), val status: String = "waiting", val attachment: String = "",
    val mention: Boolean = false, val invite: String = "", val inviteResponse: String? = null, val snoozeUntil: Long? = null,
    val back: Boolean = false, val notificationKey: String = "", val draft: String = "",
) {
    fun toDomain() = Message(id, appId, account, runCatching { Source.valueOf(source) }.getOrDefault(Source.NOTIFICATION), from, subject, body, ts,
        fromAddress, group, externalId, threadId, Rating.of(rating), categories, labels, Status.of(status), attachment, mention,
        invite, RsvpResponse.of(inviteResponse), snoozeUntil, back, notificationKey, draft)
    companion object {
        fun from(m: Message) = MessageDto(m.id, m.appId, m.account, m.source.name, m.from, m.subject, m.body, m.ts, m.fromAddress,
            m.group, m.externalId, m.threadId, m.rating?.key, m.categories, m.labels, m.status.key, m.attachment, m.mention, m.invite,
            m.inviteResponse?.key, m.snoozeUntil, m.back, m.notificationKey, m.draft)
    }
}

@Serializable
data class RuleDto(val id: String, val field: String, val value: String, val rating: String? = null, val category: String = "",
                   val label: String = "", val vip: Boolean = false, val enabled: Boolean = true, val created: Long = 0) {
    fun toDomain() = Rule(id, RuleField.of(field), value, Rating.of(rating), category, label, vip, enabled)
    companion object { fun from(r: Rule, created: Long) = RuleDto(r.id, r.field.key, r.value, r.rating?.key, r.category, r.label, r.vip, r.enabled, created) }
}

@Serializable
data class SentDto(val id: String, val appId: String, val account: String, val to: String, val subject: String, val ts: Long,
                   val due: Long, val state: String = "OPEN", val nudges: Int = 0, val replyToId: String = "") {
    fun toDomain() = SentItem(id, appId, account, to, subject, ts, due, runCatching { SentState.valueOf(state) }.getOrDefault(SentState.OPEN), nudges, replyToId)
    companion object { fun from(s: SentItem) = SentDto(s.id, s.appId, s.account, s.to, s.subject, s.ts, s.due, s.state.name, s.nudges, s.replyToId) }
}

@Serializable
data class OutboxDto(val id: String, val messageId: String, val request: String, val sendAt: Long, val attempts: Int, val lastError: String)

@Serializable
data class SignalDto(val r: Map<String, Int> = emptyMap(), val c: Map<String, Int> = emptyMap(), val l: Map<String, Int> = emptyMap())

/** Everything One Inbox keeps on this PC (passwords and sign-ins are in SecretStore instead). */
@Serializable
data class Db(
    val messages: List<MessageDto> = emptyList(),
    val rules: List<RuleDto> = emptyList(),
    val sent: List<SentDto> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val outbox: List<OutboxDto> = emptyList(),
    val settings: Settings = Settings(),
    val user: UserData = UserData(),
    val learner: Map<String, SignalDto> = emptyMap(),
    val kv: Map<String, String> = emptyMap(),
)

/** The data file: read once, kept in memory, written a moment after each change. */
class DbFile(private val file: File, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _db = MutableStateFlow(load())
    val db: StateFlow<Db> = _db
    private var saveJob: Job? = null

    val current get() = _db.value

    @Synchronized
    fun update(f: (Db) -> Db) {
        _db.value = f(_db.value)
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) { delay(600); flush() }
    }

    @Synchronized
    fun flush() {
        runCatching {
            file.parentFile.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(_db.value))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    private fun load(): Db = runCatching { if (file.exists()) json.decodeFromString<Db>(file.readText()) else Db() }
        .getOrElse {
            // A damaged file is kept aside instead of being overwritten.
            runCatching { file.copyTo(File(file.parentFile, file.name + ".damaged"), overwrite = true) }
            Db()
        }
}
