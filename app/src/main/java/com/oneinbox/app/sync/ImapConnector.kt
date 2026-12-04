package com.oneinbox.app.sync

import android.content.Context
import android.net.Uri
import com.oneinbox.app.auth.AuthExpiredException
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.data.Connector
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.data.metaValue
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.util.Date
import java.util.Properties
import javax.activation.DataHandler
import javax.mail.AuthenticationFailedException
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.search.ComparisonTerm
import javax.mail.search.ReceivedDateTerm
import javax.mail.util.ByteArrayDataSource

/** Where an email account's mail servers are. */
data class MailServers(
    val imapHost: String, val imapPort: Int = 993, val imapSsl: Boolean = true,
    val smtpHost: String, val smtpPort: Int = 465, val smtpSsl: Boolean = true, val smtpStartTls: Boolean = false,
)

/** A provider One Inbox knows the settings for, plus where to make an app password. */
data class MailPreset(val appId: String, val name: String, val domains: List<String>, val servers: MailServers, val passwordHelp: String, val passwordLink: String?)

object MailPresets {
    val all = listOf(
        MailPreset("gmail", "Gmail", listOf("gmail.com", "googlemail.com"),
            MailServers("imap.gmail.com", smtpHost = "smtp.gmail.com"),
            "Gmail needs an app password, not your normal password. Turn on 2-Step Verification, then create one in your Google account.",
            "https://myaccount.google.com/apppasswords"),
        MailPreset("yahoo", "Yahoo Mail", listOf("yahoo.com", "ymail.com", "rocketmail.com"),
            MailServers("imap.mail.yahoo.com", smtpHost = "smtp.mail.yahoo.com"),
            "Yahoo needs an app password: Account info › Account security › Generate app password.",
            "https://login.yahoo.com/account/security"),
        MailPreset("icloud", "iCloud Mail", listOf("icloud.com", "me.com", "mac.com"),
            MailServers("imap.mail.me.com", smtpHost = "smtp.mail.me.com", smtpPort = 587, smtpSsl = false, smtpStartTls = true),
            "iCloud needs an app-specific password from your Apple Account page (Sign-In and Security).",
            "https://account.apple.com"),
        MailPreset("gmx", "GMX Mail", listOf("gmx.com", "gmx.net", "gmx.de", "gmx.at", "gmx.ch"),
            MailServers("imap.gmx.com", smtpHost = "mail.gmx.com", smtpPort = 587, smtpSsl = false, smtpStartTls = true),
            "Turn on POP3/IMAP access in GMX settings first; use your GMX password.", null),
        MailPreset("aol", "AOL Mail", listOf("aol.com"),
            MailServers("imap.aol.com", smtpHost = "smtp.aol.com"),
            "AOL needs an app password from Account Security.", "https://login.aol.com/account/security"),
        MailPreset("zohomail", "Zoho Mail", listOf("zoho.com", "zohomail.com"),
            MailServers("imap.zoho.com", smtpHost = "smtp.zoho.com"),
            "With two-factor sign-in on, Zoho needs an app-specific password.", "https://accounts.zoho.com/home#security/app_password"),
        MailPreset("fastmail", "Fastmail", listOf("fastmail.com", "fastmail.fm"),
            MailServers("imap.fastmail.com", smtpHost = "smtp.fastmail.com"),
            "Fastmail needs an app password: Settings › Privacy & Security › App passwords.", "https://app.fastmail.com/settings/security/devicekeys"),
        MailPreset("yandex", "Yandex Mail", listOf("yandex.com", "yandex.ru", "ya.ru"),
            MailServers("imap.yandex.com", smtpHost = "smtp.yandex.com"),
            "Yandex needs an app password for mail programs.", "https://id.yandex.com/security/app-passwords"),
    )

    fun forEmail(email: String): MailPreset? {
        val domain = email.substringAfter('@', "").lowercase()
        return all.firstOrNull { domain in it.domains }
    }

    fun byApp(appId: String) = all.firstOrNull { it.appId == appId }

    /** A first guess for an unknown domain; the user can change it under "Server settings". */
    fun guess(email: String): MailServers {
        val d = email.substringAfter('@', "example.com").lowercase()
        return MailServers("imap.$d", smtpHost = "smtp.$d")
    }
}

/**
 * Any email account by address + password (or app password) over IMAP (reading) and SMTP (sending).
 * The password is typed in One Inbox and kept encrypted on the phone (see AuthManager.saveSecret).
 */
class ImapConnector(
    private val context: Context,
    private val auth: AuthManager,
    private val repo: Repository,
) : Connector {

    class LoginFailed(message: String) : Exception(message)

    fun servers(acc: AccountEntity) = MailServers(
        acc.metaValue("imapHost").orEmpty(), acc.metaValue("imapPort")?.toIntOrNull() ?: 993, acc.metaValue("imapSsl") != "false",
        acc.metaValue("smtpHost").orEmpty(), acc.metaValue("smtpPort")?.toIntOrNull() ?: 465, acc.metaValue("smtpSsl") != "false",
        acc.metaValue("smtpStartTls") == "true",
    )

    private fun password(acc: AccountEntity): String =
        acc.metaValue("secretKey")?.let { auth.secret(it) } ?: throw AuthExpiredException("Password missing — connect the account again")

    private fun session(s: MailServers): Session {
        val p = Properties()
        val imap = if (s.imapSsl) "imaps" else "imap"
        p["mail.store.protocol"] = imap
        p["mail.$imap.host"] = s.imapHost; p["mail.$imap.port"] = s.imapPort.toString()
        p["mail.$imap.connectiontimeout"] = "20000"; p["mail.$imap.timeout"] = "40000"
        if (!s.imapSsl) p["mail.imap.starttls.enable"] = "true"
        val smtp = if (s.smtpSsl) "smtps" else "smtp"
        p["mail.$smtp.host"] = s.smtpHost; p["mail.$smtp.port"] = s.smtpPort.toString(); p["mail.$smtp.auth"] = "true"
        p["mail.$smtp.connectiontimeout"] = "20000"; p["mail.$smtp.timeout"] = "40000"
        if (s.smtpStartTls) { p["mail.smtp.starttls.enable"] = "true"; p["mail.smtp.starttls.required"] = "true" }
        return Session.getInstance(p)
    }

    /** Logs in to both servers without saving anything. Used by the connect screen. */
    suspend fun test(s: MailServers, user: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val session = session(s)
            try {
                session.getStore(if (s.imapSsl) "imaps" else "imap").apply { connect(s.imapHost, s.imapPort, user, password) }.close()
            } catch (e: AuthenticationFailedException) {
                throw LoginFailed("The email server refused the address or password. Many providers need an app password instead of your normal password.")
            } catch (e: Exception) {
                throw LoginFailed("Couldn't reach ${s.imapHost}:${s.imapPort}. Check the server settings and your connection. (${e.message})")
            }
            try {
                session.getTransport(if (s.smtpSsl) "smtps" else "smtp").apply { connect(s.smtpHost, s.smtpPort, user, password) }.close()
            } catch (e: Exception) {
                throw LoginFailed("Reading works, but sending through ${s.smtpHost}:${s.smtpPort} failed. Check the outgoing server settings. (${e.message})")
            }
        }
    }

    /** Saves a tested account: settings in the database, password encrypted. */
    suspend fun save(email: String, user: String, password: String, appId: String, s: MailServers): AccountEntity {
        val secretKey = "imap:$email"
        auth.saveSecret(secretKey, password)
        val meta = buildJsonObject {
            put("appId", appId); put("username", user); put("secretKey", secretKey)
            put("imapHost", s.imapHost); put("imapPort", s.imapPort.toString()); put("imapSsl", s.imapSsl.toString())
            put("smtpHost", s.smtpHost); put("smtpPort", s.smtpPort.toString()); put("smtpSsl", s.smtpSsl.toString())
            put("smtpStartTls", s.smtpStartTls.toString())
        }.toString()
        val acc = AccountEntity("${Source.IMAP}:$email", Source.IMAP.name, email, email, "ok", 0, meta)
        repo.upsertAccount(acc)
        return acc
    }

    private fun <T> withFolder(acc: AccountEntity, write: Boolean, block: (Folder) -> T): T {
        val s = servers(acc)
        val store = session(s).getStore(if (s.imapSsl) "imaps" else "imap")
        try {
            store.connect(s.imapHost, s.imapPort, acc.metaValue("username") ?: acc.address, password(acc))
        } catch (e: AuthenticationFailedException) {
            throw AuthExpiredException("The email server refused the password")
        }
        return try {
            val inbox = store.getFolder("INBOX")
            inbox.open(if (write) Folder.READ_WRITE else Folder.READ_ONLY)
            try { block(inbox) } finally { runCatching { inbox.close(false) } }
        } finally { runCatching { store.close() } }
    }

    private fun idFor(acc: AccountEntity, uid: Long) = "im_" + sha(acc.address).take(10) + "_" + uid

    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> {
        // What we already have: only their read state needs refreshing.
        val known = repo.loaded().messages.filter { it.source == Source.IMAP && it.account == acc.address }.associateBy { it.id }
        return withContext(Dispatchers.IO) {
            withFolder(acc, false) { folder ->
                val uf = folder as UIDFolder
                val since = Date(System.currentTimeMillis() - days * 86_400_000L)
                val found = folder.search(ReceivedDateTerm(ComparisonTerm.GE, since)).takeLast(150).toTypedArray()
                folder.fetch(found, FetchProfile().apply { add(FetchProfile.Item.ENVELOPE); add(FetchProfile.Item.FLAGS); add(UIDFolder.FetchProfileItem.UID) })
                found.mapNotNull { m ->
                    runCatching {
                        val uid = uf.getUID(m)
                        val seen = m.isSet(Flags.Flag.SEEN)
                        val old = known[idFor(acc, uid)]
                        if (old != null) old.copy(status = if (seen && old.status == Status.WAITING) Status.READ else old.status)
                        else parse(m as MimeMessage, acc, uid).copy(status = if (seen) Status.READ else Status.WAITING)
                    }.getOrNull()
                }
            }
        }
    }

    private fun parse(m: MimeMessage, acc: AccountEntity, uid: Long): Message {
        val from = (m.from?.firstOrNull() as? InternetAddress)
        val files = mutableListOf<String>()
        var ics: String? = null
        val body = text(m, files) { ics = it }.trim()
        return Message(
            id = idFor(acc, uid), appId = acc.metaValue("appId") ?: "imap", account = acc.address, source = Source.IMAP,
            from = from?.personal?.ifBlank { null } ?: from?.address ?: "Unknown",
            fromAddress = from?.address.orEmpty(),
            subject = m.subject?.ifBlank { null } ?: "(no subject)",
            body = body.take(20_000),
            ts = (m.receivedDate ?: m.sentDate ?: Date()).time,
            externalId = uid.toString(),
            attachment = files.joinToString(", "),
            invite = ics?.let { GmailConnector.describeIcs(it) }.orEmpty(),
        )
    }

    /** Plain text of a message: text/plain preferred, HTML converted; collects attachment names and any invitation. */
    private fun text(p: Part, files: MutableList<String>, onIcs: (String) -> Unit): String {
        if (Part.ATTACHMENT.equals(p.disposition, true) || (p.fileName != null && !p.isMimeType("text/*"))) {
            p.fileName?.let { files += it }; return ""
        }
        return when {
            p.isMimeType("text/calendar") -> { (p.content as? String)?.let(onIcs); "" }
            p.isMimeType("text/plain") -> p.content as? String ?: ""
            p.isMimeType("text/html") -> htmlToText(p.content as? String ?: "")
            p.isMimeType("multipart/alternative") -> {
                val mp = p.content as MimeMultipart
                val parts = (0 until mp.count).map { mp.getBodyPart(it) }
                val plain = parts.firstOrNull { it.isMimeType("text/plain") }
                parts.filter { it.isMimeType("text/calendar") }.forEach { (it.content as? String)?.let(onIcs) }
                if (plain != null) text(plain, files, onIcs) else parts.joinToString("\n") { text(it, files, onIcs) }
            }
            p.isMimeType("multipart/*") -> {
                val mp = p.content as MimeMultipart
                (0 until mp.count).joinToString("\n") { text(mp.getBodyPart(it), files, onIcs) }
            }
            else -> ""
        }
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        val acc = account(m) ?: return
        withContext(Dispatchers.IO) {
            withFolder(acc, true) { folder ->
                (folder as UIDFolder).getMessageByUID(m.externalId.toLong())?.setFlag(Flags.Flag.SEEN, read)
            }
        }
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult = withContext(Dispatchers.IO) {
        val acc = account(m) ?: return@withContext SendResult.Failed("Email account not connected", false)
        val s = servers(acc)
        val session = session(s)
        val signature = repo.store.current().signature
        // Read the original's headers for threading and reply-all.
        val orig = withFolder(acc, false) { folder ->
            (folder as UIDFolder).getMessageByUID(m.externalId.toLong())?.let { o ->
                val mm = o as MimeMessage
                Orig(mm.messageID, mm.getHeader("References", " "), mm.replyTo?.map { it.toString() }.orEmpty(),
                    mm.getRecipients(javax.mail.Message.RecipientType.TO)?.map { it.toString() }.orEmpty(),
                    mm.getRecipients(javax.mail.Message.RecipientType.CC)?.map { it.toString() }.orEmpty())
            }
        }
        val me = acc.address.lowercase()
        val replyTo = orig?.replyTo?.firstOrNull() ?: m.fromAddress
        val to = r.to.ifBlank { if (r.mode == ReplyMode.FORWARD) return@withContext SendResult.Failed("Add who to forward to", false) else replyTo }
        // Reply all: everyone else on the thread, plus anyone the user added.
        val threadCc = if (r.mode == ReplyMode.REPLY_ALL && orig != null) (orig.to + orig.cc).filter { !it.lowercase().contains(me) && !replyTo.contains(it) } else emptyList()
        val cc = (threadCc + r.cc.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }).distinctBy { it.lowercase() }.joinToString(", ")
        val base = m.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")
        val msg = MimeMessage(session).apply {
            setFrom(InternetAddress(acc.address))
            setRecipients(javax.mail.Message.RecipientType.TO, InternetAddress.parse(to))
            if (cc.isNotBlank()) setRecipients(javax.mail.Message.RecipientType.CC, InternetAddress.parse(cc))
            if (r.bcc.isNotBlank()) setRecipients(javax.mail.Message.RecipientType.BCC, InternetAddress.parse(r.bcc))
            setSubject(r.subject.ifBlank { (if (r.mode == ReplyMode.FORWARD) "Fwd: " else "Re: ") + base }, "UTF-8")
            if (r.mode != ReplyMode.FORWARD && orig?.messageId != null) {
                setHeader("In-Reply-To", orig.messageId)
                setHeader("References", listOfNotNull(orig.references, orig.messageId).joinToString(" "))
            }
            when (r.importance) { "high" -> { setHeader("Importance", "High"); setHeader("X-Priority", "1") }; "low" -> { setHeader("Importance", "Low"); setHeader("X-Priority", "5") } }
            if (r.readReceipt) setHeader("Disposition-Notification-To", acc.address)
            val text = buildString {
                append(r.text)
                if (r.addSignature) append("\n\n").append(signature)
                if (r.mode == ReplyMode.FORWARD) append("\n\n---------- Forwarded message ----------\nFrom: ${m.from} <${m.fromAddress}>\nSubject: ${m.subject}\n\n${m.body}")
            }
            val mp = MimeMultipart()
            mp.addBodyPart(MimeBodyPart().apply { setText(text, "UTF-8") })
            for (a in r.attachments) {
                val bytes = context.contentResolver.openInputStream(Uri.parse(a.uri))?.use { it.readBytes() } ?: continue
                mp.addBodyPart(MimeBodyPart().apply { dataHandler = DataHandler(ByteArrayDataSource(bytes, a.mime)); fileName = a.name })
            }
            setContent(mp)
            sentDate = Date()
        }
        try {
            val t = session.getTransport(if (s.smtpSsl) "smtps" else "smtp")
            try {
                t.connect(s.smtpHost, s.smtpPort, acc.metaValue("username") ?: acc.address, password(acc))
                t.sendMessage(msg, msg.allRecipients)
            } finally { runCatching { t.close() } }
        } catch (e: AuthenticationFailedException) {
            return@withContext SendResult.Failed("The mail server refused the password — reconnect the account in Settings", false)
        }
        runCatching { setRead(m, true) }
        SendResult.Sent
    }

    private data class Orig(val messageId: String?, val references: String?, val replyTo: List<String>, val to: List<String>, val cc: List<String>)

    private suspend fun account(m: Message) = repo.account("${Source.IMAP}:${m.account}")

    private fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Looks up an unknown domain's mail servers in Thunderbird's public settings directory (ISPDB). */
object AutoConfig {
    suspend fun lookup(email: String): MailServers? = withContext(Dispatchers.IO) {
        val domain = email.substringAfter('@', "").lowercase().ifBlank { return@withContext null }
        runCatching {
            val xml = okhttp3.OkHttpClient().newCall(
                okhttp3.Request.Builder().url("https://autoconfig.thunderbird.net/v1.1/$domain").build()
            ).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return@runCatching null
            fun server(tag: String, type: String): Triple<String, Int, String>? {
                val block = Regex("<$tag type=\"$type\">(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1) ?: return null
                val host = Regex("<hostname>(.*?)</hostname>").find(block)?.groupValues?.get(1) ?: return null
                val port = Regex("<port>(\\d+)</port>").find(block)?.groupValues?.get(1)?.toInt() ?: return null
                val sock = Regex("<socketType>(.*?)</socketType>").find(block)?.groupValues?.get(1) ?: "SSL"
                return Triple(host.replace("%EMAILDOMAIN%", domain), port, sock)
            }
            val i = server("incomingServer", "imap") ?: return@runCatching null
            val o = server("outgoingServer", "smtp") ?: return@runCatching null
            MailServers(i.first, i.second, i.third == "SSL", o.first, o.second, o.third == "SSL", o.third == "STARTTLS")
        }.getOrNull()
    }
}
