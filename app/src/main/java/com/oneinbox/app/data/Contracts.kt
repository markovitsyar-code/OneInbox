package com.oneinbox.app.data

import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Brain
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.SentItem
import kotlinx.serialization.Serializable

/* Shared with the Windows app (desktop/): keep free of Android imports. */

enum class ReplyMode { REPLY, REPLY_ALL, FORWARD }

@Serializable
data class AttachmentRef(val uri: String, val name: String, val mime: String, val size: Long)

/** Everything needed to send one reply. Serializable so it can wait in the outbox. */
@Serializable
data class ReplyRequest(
    val text: String,
    val mode: ReplyMode = ReplyMode.REPLY,
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val fromAccount: String = "",
    /** "low" | "normal" | "high" (email) or "normal" | "high" | "urgent" (Teams). */
    val importance: String = "normal",
    val attachments: List<AttachmentRef> = emptyList(),
    val addSignature: Boolean = false,
    val readReceipt: Boolean = false,
    /** Follow-up reminder in days, 0 = none. */
    val followUpDays: Int = 0,
)

sealed interface SendResult {
    data object Sent : SendResult
    data class Failed(val reason: String, val retryable: Boolean) : SendResult
}

/** One way of talking to a source: an API (Gmail, Outlook, Teams) or the Android notification. */
interface Connector {
    suspend fun reply(m: Message, r: ReplyRequest): SendResult
    suspend fun setRead(m: Message, read: Boolean) {}
    suspend fun rsvp(m: Message, response: RsvpResponse): SendResult = SendResult.Failed("Not supported for this app", false)
}

data class InboxState(
    val messages: List<Message> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val sent: List<SentItem> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val settings: Settings = Settings(),
    val user: UserData = UserData(),
    val brain: Brain = Brain(),
    val loaded: Boolean = false,
)

