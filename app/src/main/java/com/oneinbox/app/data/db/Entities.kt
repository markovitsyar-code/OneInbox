package com.oneinbox.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status

private const val SEP = "\u001F"

@Entity(
    tableName = "messages",
    indices = [Index("ts"), Index("status"), Index(value = ["source", "externalId"])],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val appId: String,
    val account: String,
    val source: String,
    val fromName: String,
    val fromAddress: String,
    val groupName: String,
    val subject: String,
    val body: String,
    val ts: Long,
    val externalId: String,
    val threadId: String,
    val rating: String?,
    val category: String,
    val labels: String,
    val status: String,
    val attachment: String,
    val mention: Boolean,
    val invite: String,
    val inviteResponse: String?,
    val snoozeUntil: Long?,
    val back: Boolean,
    val notificationKey: String,
    val draft: String,
) {
    fun toDomain() = Message(
        id = id, appId = appId, account = account, source = Source.valueOf(source), from = fromName,
        subject = subject, body = body, ts = ts, fromAddress = fromAddress, group = groupName,
        externalId = externalId, threadId = threadId, rating = Rating.of(rating), categories = category.split('|').map { it.trim() }.filter { it.isNotEmpty() },
        labels = if (labels.isEmpty()) emptyList() else labels.split(SEP), status = Status.of(status),
        attachment = attachment, mention = mention, invite = invite, inviteResponse = RsvpResponse.of(inviteResponse),
        snoozeUntil = snoozeUntil, back = back, notificationKey = notificationKey, draft = draft,
    )

    companion object {
        fun from(m: Message) = MessageEntity(
            id = m.id, appId = m.appId, account = m.account, source = m.source.name, fromName = m.from,
            fromAddress = m.fromAddress, groupName = m.group, subject = m.subject, body = m.body, ts = m.ts,
            externalId = m.externalId, threadId = m.threadId, rating = m.rating?.key, category = m.categories.joinToString("|"),
            labels = m.labels.joinToString(SEP), status = m.status.key, attachment = m.attachment, mention = m.mention,
            invite = m.invite, inviteResponse = m.inviteResponse?.key, snoozeUntil = m.snoozeUntil, back = m.back,
            notificationKey = m.notificationKey, draft = m.draft,
        )
    }
}

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val id: String,
    val field: String,
    val value: String,
    val rating: String?,
    val category: String,
    val label: String,
    val vip: Boolean,
    val enabled: Boolean,
    val position: Long,
) {
    fun toDomain() = Rule(id, RuleField.of(field), value, Rating.of(rating), category, label, vip, enabled)
    companion object {
        fun from(r: Rule, position: Long) = RuleEntity(r.id, r.field.key, r.value, r.rating?.key, r.category, r.label, r.vip, r.enabled, position)
    }
}

@Entity(tableName = "sent")
data class SentEntity(
    @PrimaryKey val id: String,
    val appId: String,
    val account: String,
    val toName: String,
    val subject: String,
    val ts: Long,
    val due: Long,
    val state: String,
    val nudges: Int,
    val replyToId: String,
) {
    fun toDomain() = SentItem(id, appId, account, toName, subject, ts, due, SentState.valueOf(state), nudges, replyToId)
    companion object {
        fun from(s: SentItem) = SentEntity(s.id, s.appId, s.account, s.to, s.subject, s.ts, s.due, s.state.name, s.nudges, s.replyToId)
    }
}

/** A signed-in API account (Gmail, Outlook, Teams). Tokens are stored encrypted elsewhere, keyed by [id]. */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val source: String,
    val address: String,
    val displayName: String,
    /** "ok" or "expired" (sign-in needs to be redone). */
    val health: String,
    val lastSync: Long,
    /** Microsoft: tenant + user id, needed for Teams. JSON. */
    val meta: String,
)

/** Replies waiting to be sent: scheduled sends and sends that failed offline. */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val id: String,
    val messageId: String,
    val request: String,
    val sendAt: Long,
    val attempts: Int,
    val lastError: String,
)

/** Small JSON blobs: learned preferences. */
@Entity(tableName = "kv")
data class KvEntity(@PrimaryKey val key: String, val value: String)
