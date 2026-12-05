package com.oneinbox.app.sync

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.data.Connector
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val GRAPH = "https://graph.microsoft.com/v1.0"

private fun JsonObject.str(vararg path: String): String? {
    var cur: JsonElement? = this
    for (p in path) cur = (cur as? JsonObject)?.get(p) ?: return null
    return (cur as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
}

private fun recipients(list: String) = buildJsonArray {
    list.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { raw ->
        val (name, addr) = GmailConnector.splitAddress(raw)
        add(buildJsonObject { putJsonObject("emailAddress") { put("address", addr); if (name.isNotBlank()) put("name", name) } })
    }
}

/** Outlook / Microsoft 365 mail and calendar invitations through Microsoft Graph. */
class OutlookConnector(
    private val context: Context,
    private val http: Http,
    private val auth: AuthManager,
    private val repo: Repository,
) : Connector {
    private val zone get() = ZoneId.systemDefault().id
    private val prefer get() = mapOf("Prefer" to "outlook.body-content-type=\"text\", outlook.timezone=\"$zone\"")

    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> {
        val token = auth.accessToken(acc)
        val since = Instant.now().minusSeconds(days * 86_400L).toString()
        val filter = URLEncoder.encode("receivedDateTime ge $since", "UTF-8")
        val select = "id,subject,body,from,receivedDateTime,isRead,conversationId,hasAttachments"
        // Every message of the whole window, page by page, up to 600.
        val all = mutableListOf<JsonObject>()
        var url: String? = "$GRAPH/me/mailFolders/inbox/messages?\$top=100&\$orderby=receivedDateTime%20desc&\$filter=$filter&\$select=$select"
        while (url != null && all.size < 600) {
            val res = http.getJson(url, token, prefer)
            (res["value"] as? JsonArray)?.forEach { all += it.jsonObject }
            url = (res["@odata.nextLink"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        }
        return all.map { o ->
            val isInvite = o.str("@odata.type")?.contains("eventMessage") == true
            val invite = if (isInvite) runCatching { describeEvent(eventFor(o.str("id")!!, token)) }.getOrDefault("Meeting invitation") else ""
            Message(
                id = "ol_" + o.str("id")!!,
                appId = "outlook", account = acc.address, source = Source.OUTLOOK,
                from = o.str("from", "emailAddress", "name") ?: o.str("from", "emailAddress", "address").orEmpty(),
                fromAddress = o.str("from", "emailAddress", "address").orEmpty(),
                subject = o.str("subject").orEmpty().ifBlank { "(no subject)" },
                body = o.str("body", "content").orEmpty().trim().take(20_000),
                ts = o.str("receivedDateTime")?.let { Instant.parse(it).toEpochMilli() } ?: System.currentTimeMillis(),
                externalId = o.str("id")!!,
                threadId = o.str("conversationId").orEmpty(),
                status = if (o["isRead"]?.jsonPrimitive?.content == "true") Status.READ else Status.WAITING,
                attachment = if (o["hasAttachments"]?.jsonPrimitive?.content == "true") "Attachment" else "",
                invite = invite,
            )
        }
    }

    private suspend fun eventFor(messageId: String, token: String): JsonObject =
        http.getJson("$GRAPH/me/messages/$messageId?\$expand=microsoft.graph.eventMessage/event", token, prefer)["event"]!!.jsonObject

    private fun describeEvent(e: JsonObject): String {
        val start = e.str("start", "dateTime")?.let { LocalDateTime.parse(it.take(19)) } ?: return "Meeting invitation"
        val end = e.str("end", "dateTime")?.let { LocalDateTime.parse(it.take(19)) }
        val hm = DateTimeFormatter.ofPattern("HH:mm")
        val place = e.str("location", "displayName").orEmpty().ifBlank { if (e["isOnlineMeeting"]?.jsonPrimitive?.content == "true") "Online" else "" }
        return listOfNotNull(
            start.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())),
            start.format(hm) + (end?.let { "–" + it.format(hm) } ?: ""),
            place.ifBlank { null },
        ).joinToString(" · ")
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        val acc = account(m) ?: return
        http.call("PATCH", "$GRAPH/me/messages/${m.externalId}", auth.accessToken(acc), buildJsonObject { put("isRead", read) })
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = account(m) ?: return SendResult.Failed("Outlook account not connected", false)
        val token = auth.accessToken(acc)
        val action = when (r.mode) { ReplyMode.REPLY -> "createReply"; ReplyMode.REPLY_ALL -> "createReplyAll"; ReplyMode.FORWARD -> "createForward" }
        if (r.mode == ReplyMode.FORWARD && r.to.isBlank()) return SendResult.Failed("Add who to forward to", false)
        // 1) Draft with the original quoted below, 2) put our text + options on it, 3) attachments, 4) send.
        val draft = http.call("POST", "$GRAPH/me/messages/${m.externalId}/$action", token, JsonObject(emptyMap()), mapOf("Prefer" to "outlook.body-content-type=\"html\""))!!
        val draftId = draft.str("id")!!
        val quoted = draft.str("body", "content").orEmpty()
        val mine = textToHtml(r.text) + if (r.addSignature) "<br><br>" + textToHtml(repo.store.current().signature) else ""
        http.call("PATCH", "$GRAPH/me/messages/$draftId", token, buildJsonObject {
            putJsonObject("body") { put("contentType", "HTML"); put("content", "<div>$mine</div>$quoted") }
            if (r.subject.isNotBlank()) put("subject", r.subject)
            put("importance", r.importance.takeIf { it in setOf("low", "normal", "high") } ?: "normal")
            put("isReadReceiptRequested", r.readReceipt)
            if (r.to.isNotBlank()) put("toRecipients", recipients(r.to))
            if (r.cc.isNotBlank()) {
                // Reply all keeps the thread's Cc and adds the user's.
                val keep = if (r.mode == ReplyMode.REPLY_ALL) (draft["ccRecipients"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.str("emailAddress", "address") }.joinToString(",") else ""
                put("ccRecipients", recipients(listOf(keep, r.cc).filter { it.isNotBlank() }.joinToString(",")))
            }
            if (r.bcc.isNotBlank()) put("bccRecipients", recipients(r.bcc))
        })
        for (a in r.attachments) {
            val bytes = context.contentResolver.openInputStream(Uri.parse(a.uri))?.use { it.readBytes() } ?: continue
            if (bytes.size > 3_000_000) return SendResult.Failed("“${a.name}” is over 3 MB — send large files from Outlook", false)
            http.call("POST", "$GRAPH/me/messages/$draftId/attachments", token, buildJsonObject {
                put("@odata.type", "#microsoft.graph.fileAttachment")
                put("name", a.name); put("contentType", a.mime)
                put("contentBytes", Base64.encodeToString(bytes, Base64.NO_WRAP))
            })
        }
        http.call("POST", "$GRAPH/me/messages/$draftId/send", token, null)
        runCatching { setRead(m, true) }
        return SendResult.Sent
    }

    override suspend fun rsvp(m: Message, response: RsvpResponse): SendResult {
        val acc = account(m) ?: return SendResult.Failed("Outlook account not connected", false)
        val token = auth.accessToken(acc)
        val eventId = eventFor(m.externalId, token).str("id") ?: return SendResult.Failed("Couldn't find the meeting", false)
        val verb = when (response) { RsvpResponse.ACCEPT -> "accept"; RsvpResponse.TENTATIVE -> "tentativelyAccept"; RsvpResponse.DECLINE -> "decline" }
        http.call("POST", "$GRAPH/me/events/$eventId/$verb", token, buildJsonObject { put("sendResponse", true) })
        return SendResult.Sent
    }

    private suspend fun account(m: Message) = repo.account("${Source.OUTLOOK}:${m.account}")
}

/**
 * Microsoft Teams chats (1:1, group and meeting chats) through Microsoft Graph.
 * Channel posts need admin-approved permissions, so they still come in through Teams notifications.
 */
class TeamsConnector(
    private val http: Http,
    private val auth: AuthManager,
    private val repo: Repository,
) : Connector {

    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> {
        val token = auth.accessToken(acc)
        val me = auth.meta(acc)["userId"]?.jsonPrimitive?.content.orEmpty()
        val since = Instant.now().minusSeconds(days * 86_400L)
        val chats = (http.getJson("$GRAPH/me/chats?\$expand=lastMessagePreview&\$top=50", token)["value"] as? JsonArray)
            ?.map { it.jsonObject }.orEmpty()
            .filter { c -> c.str("lastMessagePreview", "createdDateTime")?.let { Instant.parse(it).isAfter(since) } == true }
            .take(25)
        val out = mutableListOf<Message>()
        for (chat in chats) {
            val chatId = chat.str("id")!!
            val lastRead = chat.str("viewpoint", "lastMessageReadDateTime")?.let { runCatching { Instant.parse(it) }.getOrNull() }
            val isGroup = chat.str("chatType") != "oneOnOne"
            val msgs = (runCatching { http.getJson("$GRAPH/chats/$chatId/messages?\$top=15", token) }.getOrNull()?.get("value") as? JsonArray)
                ?.map { it.jsonObject }.orEmpty()
                .filter { it.str("messageType") == "message" && it.str("deletedDateTime") == null }
            val lastMine = msgs.filter { it.str("from", "user", "id") == me }.mapNotNull { it.str("createdDateTime")?.let(Instant::parse) }.maxOrNull()
            for (msg in msgs) {
                val senderId = msg.str("from", "user", "id") ?: continue
                if (senderId == me) continue
                val created = Instant.parse(msg.str("createdDateTime")!!)
                if (created.isBefore(since)) continue
                val text = htmlToText(msg.str("body", "content").orEmpty())
                if (text.isBlank()) continue
                val mentioned = (msg["mentions"] as? JsonArray)?.any { it.jsonObject.str("mentioned", "user", "id") == me } == true
                val status = when {
                    lastMine != null && lastMine.isAfter(created) -> Status.REPLIED
                    lastRead != null && !created.isAfter(lastRead) -> Status.READ
                    else -> Status.WAITING
                }
                out += Message(
                    id = "tm_" + msg.str("id")!!,
                    appId = "teams", account = acc.address, source = Source.TEAMS,
                    from = msg.str("from", "user", "displayName").orEmpty().ifBlank { "Someone" },
                    group = if (isGroup) chat.str("topic").orEmpty().ifBlank { "Group chat" } else "",
                    subject = text.lineSequence().first().take(160), body = text,
                    ts = created.toEpochMilli(), externalId = msg.str("id")!!, threadId = chatId,
                    status = status, mention = mentioned,
                    attachment = (msg["attachments"] as? JsonArray)?.mapNotNull { it.jsonObject.str("name") }?.joinToString(", ").orEmpty(),
                )
            }
        }
        return out
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = account(m) ?: return SendResult.Failed("Teams account not connected", false)
        http.call("POST", "$GRAPH/chats/${m.threadId}/messages", auth.accessToken(acc), buildJsonObject {
            putJsonObject("body") { put("contentType", "text"); put("content", r.text) }
            put("importance", r.importance.takeIf { it in setOf("normal", "high", "urgent") } ?: "normal")
        })
        runCatching { setRead(m, true) }
        return SendResult.Sent
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        val acc = account(m) ?: return
        val meta = auth.meta(acc)
        val user = buildJsonObject {
            put("id", meta["userId"]?.jsonPrimitive?.content.orEmpty())
            put("tenantId", meta["tenantId"]?.jsonPrimitive?.content.orEmpty())
        }
        val verb = if (read) "markChatReadForUser" else "markChatUnreadForUser"
        http.call("POST", "$GRAPH/chats/${m.threadId}/$verb", auth.accessToken(acc), buildJsonObject {
            put("user", user)
            if (!read) put("lastMessageReadDateTime", Instant.ofEpochMilli(m.ts - 1000).toString())
        })
    }

    private suspend fun account(m: Message) = repo.account("${Source.TEAMS}:${m.account}")
}
