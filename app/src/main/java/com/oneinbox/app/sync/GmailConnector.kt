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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Gmail through the Gmail REST API: inbox sync, replies with attachments, read/unread. */
class GmailConnector(
    private val context: Context,
    private val http: Http,
    private val auth: AuthManager,
    private val repo: Repository,
) : Connector {
    private val base = "https://gmail.googleapis.com/gmail/v1/users/me"

    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> {
        val token = auth.accessToken(acc)
        val q = URLEncoder.encode("in:inbox newer_than:${days}d", "UTF-8")
        // Every message of the whole window (not just the newest few), page by page, up to 600.
        val ids = mutableListOf<String>()
        var page: String? = null
        do {
            val list = http.getJson("$base/messages?q=$q&maxResults=200" + (page?.let { "&pageToken=$it" } ?: ""), token)
            (list["messages"] as? JsonArray)?.forEach { ids += it.jsonObject["id"]!!.jsonPrimitive.content }
            page = (list["nextPageToken"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        } while (page != null && ids.size < 600)
        var checks = 0
        return ids.mapNotNull { gid ->
            runCatching {
                val known = repo.message("gm_$gid")
                // Already here and handled: nothing to ask Gmail. Still unread here: check (newest first) whether it was read elsewhere.
                if (known != null && (known.status != Status.WAITING || checks >= 120)) return@runCatching known
                if (known != null) {
                    checks++
                    val min = http.getJson("$base/messages/$gid?format=minimal", token)
                    val unread = labels(min).contains("UNREAD")
                    known.copy(status = if (!unread && known.status == Status.WAITING) Status.READ else known.status)
                } else parse(http.getJson("$base/messages/$gid?format=full", token), acc)
            }.getOrNull()
        }
    }

    private fun labels(o: JsonObject) = (o["labelIds"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

    private fun parse(o: JsonObject, acc: AccountEntity): Message {
        val payload = o["payload"]!!.jsonObject
        val headers = header(payload)
        val (name, address) = splitAddress(headers["from"].orEmpty())
        val parts = mutableListOf<JsonObject>().also { flatten(payload, it) }
        val plain = parts.firstOrNull { it.mime == "text/plain" }?.data
        val html = parts.firstOrNull { it.mime == "text/html" }?.data
        val body = (plain ?: html?.let(::htmlToText) ?: o["snippet"]?.jsonPrimitive?.content.orEmpty()).trim()
        val files = parts.mapNotNull { it["filename"]?.jsonPrimitive?.content?.ifBlank { null } }
        val ics = parts.firstOrNull { it.mime == "text/calendar" }?.data
        return Message(
            id = "gm_${o["id"]!!.jsonPrimitive.content}",
            appId = "gmail", account = acc.address, source = Source.GMAIL,
            from = name.ifBlank { address }, fromAddress = address,
            subject = headers["subject"].orEmpty().ifBlank { "(no subject)" },
            body = body.take(20_000),
            ts = o["internalDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: System.currentTimeMillis(),
            externalId = o["id"]!!.jsonPrimitive.content,
            threadId = o["threadId"]?.jsonPrimitive?.content.orEmpty(),
            status = if (labels(o).contains("UNREAD")) Status.WAITING else Status.READ,
            attachment = files.joinToString(", "),
            invite = ics?.let(::describeIcs).orEmpty(),
        )
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        val acc = account(m) ?: return
        val body = buildJsonObject {
            put(if (read) "removeLabelIds" else "addLabelIds", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("UNREAD")) })
        }
        http.call("POST", "$base/messages/${m.externalId}/modify", auth.accessToken(acc), body)
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = account(m) ?: return SendResult.Failed("Gmail account not connected", false)
        val token = auth.accessToken(acc)
        val meta = http.getJson(
            "$base/messages/${m.externalId}?format=metadata" +
                listOf("Message-ID", "References", "Reply-To", "From", "To", "Cc", "Subject").joinToString("") { "&metadataHeaders=$it" },
            token,
        )
        val h = header(meta["payload"]!!.jsonObject)
        val me = acc.address.lowercase()
        val replyTo = h["reply-to"] ?: h["from"].orEmpty()
        val to = r.to.ifBlank {
            when (r.mode) {
                ReplyMode.FORWARD -> return SendResult.Failed("Add who to forward to", false)
                else -> replyTo
            }
        }
        // Reply all: everyone else on the thread, plus anyone the user added.
        val threadCc = if (r.mode == ReplyMode.REPLY_ALL) (splitList(h["to"]) + splitList(h["cc"]))
            .filter { !it.lowercase().contains(me) && !replyTo.contains(it) } else emptyList()
        val cc = (threadCc + splitList(r.cc)).distinctBy { it.lowercase() }.joinToString(", ")
        val subject = r.subject.ifBlank {
            val s = h["subject"].orEmpty().replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")
            (if (r.mode == ReplyMode.FORWARD) "Fwd: " else "Re: ") + s
        }
        val text = buildString {
            append(r.text)
            if (r.addSignature) append("\n\n").append(repo.store.current().signature)
            if (r.mode == ReplyMode.FORWARD) append("\n\n---------- Forwarded message ----------\nFrom: ${h["from"]}\nSubject: ${h["subject"]}\n\n${m.body}")
        }
        val mime = buildMime(acc.address, to, cc, r.bcc, subject, h["message-id"], h["references"], text, r)
        val raw = Base64.encodeToString(mime, Base64.URL_SAFE or Base64.NO_WRAP)
        http.call("POST", "$base/messages/send", token, buildJsonObject {
            put("raw", raw)
            if (r.mode != ReplyMode.FORWARD && m.threadId.isNotBlank()) put("threadId", m.threadId)
        })
        runCatching { setRead(m, true) }
        return SendResult.Sent
    }

    override suspend fun rsvp(m: Message, response: RsvpResponse): SendResult =
        SendResult.Failed("Answer Gmail invitations in Google Calendar — Gmail's API can't send the reply.", false)

    private suspend fun account(m: Message) = repo.account("${Source.GMAIL}:${m.account}")

    private fun buildMime(
        from: String, to: String, cc: String, bcc: String, subject: String,
        messageId: String?, references: String?, text: String, r: ReplyRequest,
    ): ByteArray {
        val boundary = "oneinbox_" + System.nanoTime()
        val sb = StringBuilder()
        fun line(s: String) = sb.append(s).append("\r\n")
        line("From: $from")
        line("To: $to")
        if (cc.isNotBlank()) line("Cc: $cc")
        if (bcc.isNotBlank()) line("Bcc: $bcc")
        line("Subject: " + encodeHeader(subject))
        if (messageId != null && r.mode != ReplyMode.FORWARD) {
            line("In-Reply-To: $messageId")
            line("References: ${listOfNotNull(references, messageId).joinToString(" ")}")
        }
        when (r.importance) { "high" -> { line("Importance: High"); line("X-Priority: 1") }; "low" -> { line("Importance: Low"); line("X-Priority: 5") } }
        if (r.readReceipt) line("Disposition-Notification-To: $from")
        line("MIME-Version: 1.0")
        line("Content-Type: multipart/mixed; boundary=\"$boundary\"")
        line("")
        line("--$boundary")
        line("Content-Type: text/plain; charset=\"UTF-8\"")
        line("Content-Transfer-Encoding: base64")
        line("")
        line(Base64.encodeToString(text.toByteArray(), Base64.DEFAULT).trim())
        for (a in r.attachments) {
            val bytes = context.contentResolver.openInputStream(Uri.parse(a.uri))?.use { it.readBytes() } ?: continue
            line("--$boundary")
            line("Content-Type: ${a.mime}; name=\"${a.name}\"")
            line("Content-Disposition: attachment; filename=\"${a.name}\"")
            line("Content-Transfer-Encoding: base64")
            line("")
            line(Base64.encodeToString(bytes, Base64.DEFAULT).trim())
        }
        line("--$boundary--")
        return sb.toString().toByteArray()
    }

    private fun encodeHeader(s: String) =
        if (s.all { it.code < 128 }) s else "=?UTF-8?B?" + Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP) + "?="

    private fun header(payload: JsonObject): Map<String, String> =
        (payload["headers"] as? JsonArray)?.associate {
            it.jsonObject["name"]!!.jsonPrimitive.content.lowercase() to it.jsonObject["value"]!!.jsonPrimitive.content
        }.orEmpty()

    private fun flatten(part: JsonObject, out: MutableList<JsonObject>) {
        out += part
        (part["parts"] as? JsonArray)?.forEach { flatten(it.jsonObject, out) }
    }

    private val JsonObject.mime get() = this["mimeType"]?.jsonPrimitive?.content
    private val JsonObject.data: String?
        get() = (this["body"] as? JsonObject)?.get("data")?.jsonPrimitive?.content?.let {
            String(Base64.decode(it, Base64.URL_SAFE))
        }

    companion object {
        /** "Dana Levi <dana@x.com>" → ("Dana Levi", "dana@x.com") */
        fun splitAddress(s: String): Pair<String, String> {
            val m = Regex("""^\s*"?([^"<]*?)"?\s*<([^>]+)>\s*$""").find(s)
            return if (m != null) m.groupValues[1].trim() to m.groupValues[2].trim() else "" to s.trim()
        }

        fun splitList(s: String?): List<String> = s.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

        /** "Mon 7 Dec · 14:00–15:00 · Room 4" from an iCalendar invitation. */
        fun describeIcs(ics: String, zone: ZoneId = ZoneId.systemDefault()): String {
            val unfolded = ics.replace("\r\n ", "").replace("\n ", "")
            fun prop(name: String) = Regex("(?m)^$name(;[^:\\r\\n]*)?:(.*)$").find(unfolded)
            fun time(name: String): java.time.ZonedDateTime? {
                val m = prop(name) ?: return null
                val params = m.groupValues[1]; val v = m.groupValues[2].trim()
                return runCatching {
                    val ldt = LocalDateTime.parse(v.removeSuffix("Z"), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
                    val src = when {
                        v.endsWith("Z") -> ZoneOffset.UTC
                        params.contains("TZID=") -> runCatching { ZoneId.of(params.substringAfter("TZID=").substringBefore(';')) }.getOrDefault(zone)
                        else -> zone
                    }
                    ldt.atZone(src).withZoneSameInstant(zone)
                }.getOrNull()
            }
            val start = time("DTSTART") ?: return "Meeting invitation"
            val end = time("DTEND")
            val loc = prop("LOCATION")?.groupValues?.get(2)?.trim()?.replace("\\,", ",").orEmpty()
            val day = start.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
            val hm = DateTimeFormatter.ofPattern("HH:mm")
            return listOfNotNull(day, start.format(hm) + (end?.let { "–" + it.format(hm) } ?: ""), loc.ifBlank { null }).joinToString(" · ")
        }
    }
}
