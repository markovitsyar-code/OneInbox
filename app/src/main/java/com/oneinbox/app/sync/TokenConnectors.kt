package com.oneinbox.app.sync

import android.util.Base64
import com.oneinbox.app.auth.AuthExpiredException
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.data.Connector
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.data.metaValue
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime

// ---------------- small JSON helpers ----------------

private fun JsonElement?.o(): JsonObject? = this as? JsonObject
private fun JsonElement?.a(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())
private fun JsonElement?.s(): String? = (this as? JsonPrimitive)?.takeIf { it.isString || it.toString() != "null" }?.content
private fun JsonObject?.path(vararg keys: String): JsonElement? {
    var cur: JsonElement? = this
    for (k in keys) cur = (cur as? JsonObject)?.get(k) ?: return null
    return cur
}
private fun JsonObject?.str(vararg keys: String): String? = path(*keys).s()
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
private fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(10)
private fun time(s: String?): Long? = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
    ?: runCatching { OffsetDateTime.parse(it.replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")).toInstant().toEpochMilli() }.getOrNull()
    ?: runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

/** Turns 401/403 into "sign-in expired" so the account shows Fix. */
private suspend fun <T> guarded(block: suspend () -> T): T = try { block() } catch (e: HttpException) {
    if (e.code == 401 || e.code == 403) throw AuthExpiredException("The service refused the saved key") else throw e
}

// =====================================================================================================
// Jira + Confluence Cloud: one Atlassian account, email + API token (id.atlassian.com › Security › API tokens)
// =====================================================================================================

class AtlassianConnector(private val http: Http, private val auth: AuthManager, private val repo: Repository) : Connector {

    data class Who(val accountId: String, val name: String)

    private fun site(raw: String) = raw.trim().removePrefix("https://").removePrefix("http://").trimEnd('/').let {
        if (it.contains('.')) it else "$it.atlassian.net"
    }
    private fun basic(email: String, token: String) = "Basic " + Base64.encodeToString("$email:$token".toByteArray(), Base64.NO_WRAP)
    private fun authFor(acc: AccountEntity): String {
        val token = auth.secret(acc.metaValue("secretKey") ?: "") ?: throw AuthExpiredException("No API token saved")
        return basic(acc.metaValue("email") ?: acc.address, token)
    }

    /** Checks the token against Jira and/or Confluence. Returns who it belongs to, per product (null = not available). */
    suspend fun test(siteRaw: String, email: String, token: String): Pair<Who?, Who?> {
        val s = site(siteRaw); val a = basic(email.trim(), token.trim())
        var refused = false
        fun whoOf(o: JsonObject?) = o?.let { Who(it.str("accountId").orEmpty(), it.str("displayName") ?: it.str("publicName") ?: email) }
        val jira = runCatching { whoOf(http.request("GET", "https://$s/rest/api/3/myself", a)) }
            .onFailure { if (it is HttpException && it.code == 401) refused = true }.getOrNull()
        val conf = runCatching { whoOf(http.request("GET", "https://$s/wiki/rest/api/user/current", a)) }
            .onFailure { if (it is HttpException && it.code == 401) refused = true }.getOrNull()
        if (jira == null && conf == null) throw IllegalStateException(
            if (refused) "Atlassian refused the email or API token. Check both, and that the token isn't expired."
            else "Couldn't reach $s. Check the site address — it looks like yourcompany.atlassian.net.")
        return jira to conf
    }

    /** Saves the token encrypted and creates a Jira and/or a Confluence account. */
    suspend fun save(siteRaw: String, email: String, token: String, jira: Who?, conf: Who?): List<AccountEntity> {
        val s = site(siteRaw)
        val secretKey = "atlassian:$s:${email.trim().lowercase()}"
        auth.saveSecret(secretKey, token.trim())
        val out = mutableListOf<AccountEntity>()
        fun acc(src: Source, who: Who, appId: String) = AccountEntity("$src:${email.trim()}@$s", src.name, "${email.trim()} · $s", who.name, "ok", 0,
            buildJsonObject { put("site", s); put("email", email.trim()); put("secretKey", secretKey); put("accountId", who.accountId); put("appId", appId) }.toString())
        jira?.let { out += acc(Source.JIRA, it, "jira") }
        conf?.let { out += acc(Source.CONFLUENCE, it, "confluence") }
        out.forEach { repo.upsertAccount(it) }
        return out
    }

    // ---------------- Jira ----------------

    /** Comments by others on issues you're assigned, reported or watching, and new issues assigned to you. */
    suspend fun fetchJira(acc: AccountEntity, days: Int = 14): List<Message> = guarded {
        val s = acc.metaValue("site")!!; val me = acc.metaValue("accountId").orEmpty(); val a = authFor(acc)
        val since = System.currentTimeMillis() - days * 86_400_000L
        val jql = "(assignee = currentUser() OR reporter = currentUser() OR watcher = currentUser()) AND updated >= -${days}d ORDER BY updated DESC"
        val res = http.request("GET", "https://$s/rest/api/3/search/jql?jql=${enc(jql)}&maxResults=50&fields=summary,status,assignee,reporter,created,description,comment", a)
        val out = mutableListOf<Message>()
        for (issue in res?.get("issues").a()) {
            val io = issue.o() ?: continue
            val key = io.str("key") ?: continue
            val f = io["fields"].o()
            val summary = f.str("summary").orEmpty()
            val subject = "[$key] $summary"
            val comments = f.path("comment", "comments").a().mapNotNull { it.o() }
            val lastMine = comments.filter { it.str("author", "accountId") == me }.mapNotNull { time(it.str("created")) }.maxOrNull() ?: 0L
            for (c in comments) {
                if (c.str("author", "accountId") == me) continue
                val ts = time(c.str("created")) ?: continue
                if (ts < since) continue
                val body = adfText(c["body"])
                out += Message(
                    id = "jira_${sha(s)}_${key}_${c.str("id")}", appId = "jira", account = acc.address, source = Source.JIRA,
                    from = c.str("author", "displayName") ?: "Someone", subject = subject, body = body, ts = ts, group = key,
                    externalId = key, threadId = key, mention = adfMentions(c["body"], me),
                    status = if (ts > lastMine) Status.WAITING else Status.READ,
                )
            }
            // A new issue assigned to you by someone else.
            val created = time(f.str("created")) ?: 0L
            if (created >= since && f.str("assignee", "accountId") == me && f.str("reporter", "accountId") != me) {
                out += Message(
                    id = "jira_${sha(s)}_${key}_new", appId = "jira", account = acc.address, source = Source.JIRA,
                    from = f.str("reporter", "displayName") ?: "Jira", subject = "Assigned to you: $subject",
                    body = adfText(f?.get("description")).ifBlank { summary }, ts = created, group = key, externalId = key, threadId = key,
                    status = if (lastMine > created) Status.READ else Status.WAITING,
                )
            }
        }
        out
    }

    // ---------------- Confluence ----------------

    /** Comments on your pages and anything that mentions you. */
    suspend fun fetchConfluence(acc: AccountEntity, days: Int = 14): List<Message> = guarded {
        val s = acc.metaValue("site")!!; val a = authFor(acc)
        val since = System.currentTimeMillis() - days * 86_400_000L
        val expand = "content.body.storage,content.container,content.history,content.ancestors"
        suspend fun search(cql: String) = http.request("GET", "https://$s/wiki/rest/api/search?cql=${enc(cql)}&limit=50&expand=${enc(expand)}", a)?.get("results").a()
        val mine = runCatching {
            search("type = page AND creator = currentUser() AND lastmodified >= now(\"-90d\")")
                .mapNotNull { it.o()?.path("content")?.o()?.str("id") }
        }.getOrDefault(emptyList())
        val onMyPages = if (mine.isEmpty()) emptyList() else runCatching {
            search("type = comment AND created >= now(\"-${days}d\") AND creator != currentUser() AND container in (${mine.take(40).joinToString(",")})")
        }.getOrDefault(emptyList())
        val mentions = runCatching { search("mention = currentUser() AND lastmodified >= now(\"-${days}d\")") }.getOrDefault(emptyList())
        (onMyPages + mentions).mapNotNull { r ->
            val c = r.o()?.get("content").o() ?: return@mapNotNull null
            val id = c.str("id") ?: return@mapNotNull null
            val isComment = c.str("type") == "comment"
            val ts = time(c.str("history", "createdDate")) ?: return@mapNotNull null
            if (ts < since) return@mapNotNull null
            val page = if (isComment) c.str("container", "title").orEmpty() else c.str("title").orEmpty()
            val pageId = if (isComment) c.str("container", "id").orEmpty() else id
            val mentioned = r in mentions
            Message(
                id = "conf_${sha(s)}_$id", appId = "confluence", account = acc.address, source = Source.CONFLUENCE,
                from = c.str("history", "createdBy", "displayName") ?: "Confluence",
                subject = when { isComment && mentioned -> "Mentioned you in a comment on $page"; isComment -> "Comment on $page"; else -> "Mentioned you on $page" },
                body = htmlToText(c.str("body", "storage", "value").orEmpty()).ifBlank { page }, ts = ts, group = page,
                externalId = if (isComment) id else "", threadId = pageId, mention = mentioned,
            )
        }.distinctBy { it.id }
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = repo.account(accountIdOf(m)) ?: return SendResult.Failed("${if (m.source == Source.JIRA) "Jira" else "Confluence"} isn't connected", false)
        val s = acc.metaValue("site")!!; val a = authFor(acc)
        return guarded {
            if (m.source == Source.JIRA) {
                http.request("POST", "https://$s/rest/api/3/issue/${m.externalId}/comment", a, buildJsonObject { put("body", adfDoc(r.text)) })
            } else {
                val html = r.text.split("\n").joinToString("") { "<p>${escapeHtml(it)}</p>" }
                http.request("POST", "https://$s/wiki/rest/api/content", a, buildJsonObject {
                    put("type", "comment")
                    putJsonObject("container") { put("id", m.threadId); put("type", "page") }
                    if (m.externalId.isNotBlank()) putJsonArray("ancestors") { add(buildJsonObject { put("id", m.externalId) }) }
                    putJsonObject("body") { putJsonObject("storage") { put("value", html); put("representation", "storage") } }
                })
            }
            SendResult.Sent
        }
    }

    private suspend fun accountIdOf(m: Message): String =
        repo.accounts().firstOrNull { it.source == m.source.name && it.address == m.account }?.id ?: ""

    /** Plain text of an Atlassian Document Format body. */
    private fun adfText(e: JsonElement?): String {
        val sb = StringBuilder()
        fun walk(n: JsonElement?) {
            val o = n.o() ?: return
            when (o.str("type")) {
                "text" -> sb.append(o.str("text"))
                "mention" -> sb.append(o.str("attrs", "text") ?: "@someone")
                "hardBreak" -> sb.append('\n')
                "emoji" -> sb.append(o.str("attrs", "text") ?: "")
            }
            o["content"].a().forEach { walk(it) }
            if (o.str("type") in setOf("paragraph", "heading", "listItem", "codeBlock")) sb.append('\n')
        }
        walk(e)
        return sb.toString().trim()
    }

    private fun adfMentions(e: JsonElement?, me: String): Boolean {
        val o = e.o() ?: return false
        if (o.str("type") == "mention" && o.str("attrs", "id") == me) return true
        return o["content"].a().any { adfMentions(it, me) }
    }

    private fun adfDoc(text: String) = buildJsonObject {
        put("type", "doc"); put("version", 1)
        putJsonArray("content") {
            text.split("\n").forEach { line ->
                add(buildJsonObject {
                    put("type", "paragraph")
                    putJsonArray("content") { if (line.isNotEmpty()) add(buildJsonObject { put("type", "text"); put("text", line) }) }
                })
            }
        }
    }
}

// =====================================================================================================
// Slack: a user token (xoxp-…) from a small app the user adds to their workspace
// =====================================================================================================

class SlackConnector(private val http: Http, private val auth: AuthManager, private val repo: Repository) : Connector {

    private val names = HashMap<String, String>()

    private suspend fun api(token: String, method: String, params: Map<String, String> = emptyMap()): JsonObject {
        val q = params.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val res = http.request("GET", "https://slack.com/api/$method${if (q.isEmpty()) "" else "?$q"}", "Bearer $token") ?: JsonObject(emptyMap())
        if (res.str("ok") != "true") {
            val err = res.str("error") ?: "unknown_error"
            if (err in setOf("invalid_auth", "not_authed", "token_revoked", "account_inactive", "token_expired")) throw AuthExpiredException("Slack refused the token ($err)")
            throw IllegalStateException(when (err) {
                "missing_scope" -> "The Slack token is missing a permission (${res.str("needed") ?: "scope"}). Add it to the app and reinstall it."
                "ratelimited" -> "Slack asked to slow down — try again in a minute."
                else -> "Slack said: $err"
            })
        }
        return res
    }

    /** Checks a token. Returns (team name, team id, user id, user name). */
    suspend fun test(token: String): List<String> {
        val t = token.trim()
        if (!t.startsWith("xox")) throw IllegalStateException("That isn't a Slack token. Copy the “User OAuth Token” — it starts with xoxp-")
        val r = runCatching { api(t, "auth.test") }.getOrElse { throw IllegalStateException(it.message ?: "Slack refused the token") }
        return listOf(r.str("team").orEmpty(), r.str("team_id").orEmpty(), r.str("user_id").orEmpty(), r.str("user").orEmpty())
    }

    suspend fun save(token: String, info: List<String>): AccountEntity {
        val (team, teamId, userId, user) = info
        val secretKey = "slack:$teamId:$userId"
        auth.saveSecret(secretKey, token.trim())
        val acc = AccountEntity("${Source.SLACK}:$teamId:$userId", Source.SLACK.name, "$user · $team", user, "ok", 0,
            buildJsonObject { put("secretKey", secretKey); put("teamId", teamId); put("userId", userId); put("appId", "slack") }.toString())
        repo.upsertAccount(acc)
        return acc
    }

    private fun token(acc: AccountEntity) = auth.secret(acc.metaValue("secretKey") ?: "") ?: throw AuthExpiredException("No Slack token saved")

    private suspend fun userName(token: String, id: String): String = names[id] ?: runCatching {
        val u = api(token, "users.info", mapOf("user" to id))["user"].o()
        (u.str("profile", "display_name")?.takeIf { it.isNotBlank() } ?: u.str("real_name") ?: u.str("name") ?: id)
    }.getOrDefault(id).also { names[id] = it }

    private suspend fun clean(token: String, text: String): String {
        var out = text
        for (id in Regex("<@([A-Z0-9]+)>").findAll(text).map { it.groupValues[1] }.toSet()) out = out.replace("<@$id>", "@" + userName(token, id))
        return out.replace(Regex("<#[A-Z0-9]+\\|([^>]+)>"), "#$1").replace(Regex("<(https?://[^|>]+)\\|([^>]+)>"), "$2 ($1)").replace(Regex("<(https?://[^>]+)>"), "$1")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    }

    /** Direct and group messages from others; in channels, messages that @mention you. */
    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> = guarded {
        val t = token(acc); val me = acc.metaValue("userId").orEmpty(); val team = acc.metaValue("teamId").orEmpty()
        val oldest = ((System.currentTimeMillis() - days * 86_400_000L) / 1000).toString()
        val convs = api(t, "users.conversations", mapOf("types" to "im,mpim,private_channel,public_channel", "exclude_archived" to "true", "limit" to "200"))["channels"].a()
            .mapNotNull { it.o() }
        val out = mutableListOf<Message>()
        // Direct messages first; channels are capped to keep within Slack's limits.
        val ordered = convs.sortedBy { if (it.str("is_im") == "true") 0 else if (it.str("is_mpim") == "true") 1 else 2 }.take(60)
        for (c in ordered) {
            val ch = c.str("id") ?: continue
            val isIm = c.str("is_im") == "true"; val isMpim = c.str("is_mpim") == "true"
            val got = runCatching { api(t, "conversations.history", mapOf("channel" to ch, "oldest" to oldest, "limit" to "50"))["messages"].a() }
            got.exceptionOrNull()?.let { if (it is AuthExpiredException) throw it }
            val hist = got.getOrNull()?.mapNotNull { it.o() }.orEmpty()
            if (hist.isEmpty()) continue
            val lastMine = hist.filter { it.str("user") == me }.mapNotNull { it.str("ts")?.toDoubleOrNull() }.maxOrNull() ?: 0.0
            val group = when { isIm -> ""; isMpim -> "Group: " + (c.str("name") ?: "").removePrefix("mpdm-").substringBeforeLast("-").replace("--", ", "); else -> "#" + (c.str("name") ?: ch) }
            for (h in hist) {
                val user = h.str("user") ?: continue
                if (user == me || h.str("subtype") != null) continue
                val raw = h.str("text").orEmpty()
                val mentionsMe = raw.contains("<@$me>")
                if (!isIm && !isMpim && !mentionsMe) continue
                val ts = h.str("ts") ?: continue
                val tsd = ts.toDoubleOrNull() ?: continue
                val text = clean(t, raw).ifBlank { "(attachment)" }
                val threadTs = h.str("thread_ts").orEmpty()
                out += Message(
                    id = "slack_${team}_${ch}_$ts", appId = "slack", account = acc.address, source = Source.SLACK,
                    from = userName(t, user), subject = text.lineSequence().first().take(160), body = text,
                    ts = (tsd * 1000).toLong(), group = group, mention = mentionsMe,
                    // channel|message ts|thread to answer in (channels: reply in the message's thread).
                    externalId = "$ch|$ts|${threadTs.ifBlank { if (isIm || isMpim) "" else ts }}",
                    threadId = if (isIm || isMpim) ch else "$ch:${threadTs.ifBlank { ts }}",
                    attachment = h["files"].a().firstOrNull()?.o()?.str("name").orEmpty(),
                    status = if (tsd > lastMine) Status.WAITING else Status.READ,
                )
            }
        }
        out
    }

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = repo.accounts().firstOrNull { it.source == Source.SLACK.name && it.address == m.account } ?: return SendResult.Failed("Slack isn't connected", false)
        val (ch, _, thread) = (m.externalId.split('|') + listOf("", "", "")).take(3)
        return guarded {
            val res = http.request("POST", "https://slack.com/api/chat.postMessage", "Bearer ${token(acc)}", buildJsonObject {
                put("channel", ch); put("text", r.text)
                if (thread.isNotBlank()) put("thread_ts", thread)
            })
            if (res.str("ok") == "true") SendResult.Sent else SendResult.Failed("Slack said: ${res.str("error")}", false)
        }
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        if (!read) return
        val acc = repo.accounts().firstOrNull { it.source == Source.SLACK.name && it.address == m.account } ?: return
        val (ch, ts) = (m.externalId.split('|') + listOf("", "")).take(2)
        runCatching { http.request("POST", "https://slack.com/api/conversations.mark", "Bearer ${token(acc)}", form = mapOf("channel" to ch, "ts" to ts)) }
    }

    companion object {
        /** Pasted into "Create an app › From a manifest" at api.slack.com/apps. */
        val MANIFEST = """
            display_information:
              name: One Inbox
              description: Shows your Slack messages in One Inbox on your phone
            oauth_config:
              scopes:
                user:
                  - channels:history
                  - channels:read
                  - groups:history
                  - groups:read
                  - im:history
                  - im:read
                  - mpim:history
                  - mpim:read
                  - users:read
                  - chat:write
            settings:
              org_deploy_enabled: false
              socket_mode_enabled: false
              token_rotation_enabled: false
        """.trimIndent()
    }
}

// =====================================================================================================
// Zoho CRM: a "Self Client" (api-console.zoho.com) — client ID + secret + a one-time code
// =====================================================================================================

class ZohoConnector(private val http: Http, private val auth: AuthManager, private val repo: Repository) : Connector {

    /** Data centres: the part after "accounts.zoho." for each region. */
    val regions = listOf("com" to "US (zoho.com)", "eu" to "Europe (zoho.eu)", "in" to "India (zoho.in)", "com.au" to "Australia", "jp" to "Japan", "ca" to "Canada", "sa" to "Saudi Arabia", "com.cn" to "China")
    private val tokens = HashMap<String, Pair<String, Long>>()

    data class Grant(val refresh: String, val apiDomain: String, val userId: String, val userName: String, val email: String)

    /** Swaps the one-time code for a lasting refresh token and reads who you are. */
    suspend fun exchange(region: String, clientId: String, secret: String, code: String): Grant {
        val res = runCatching {
            http.request("POST", "https://accounts.zoho.$region/oauth/v2/token", null, form = mapOf(
                "grant_type" to "authorization_code", "client_id" to clientId.trim(), "client_secret" to secret.trim(), "code" to code.trim()))
        }.getOrElse { throw IllegalStateException("Zoho refused: ${it.message}") }
        res.str("error")?.let { e ->
            throw IllegalStateException(when (e) {
                "invalid_code" -> "The code was already used or has expired (codes last only a few minutes). Generate a new one and paste it right away."
                "invalid_client" -> "Zoho doesn't recognise the client ID and secret for the region you chose. Check both, and the region."
                else -> "Zoho said: $e"
            })
        }
        val refresh = res.str("refresh_token") ?: throw IllegalStateException("Zoho didn't return a refresh token. Generate the code again with “Duration” left at its default.")
        val access = res.str("access_token")!!
        val api = res.str("api_domain") ?: "https://www.zohoapis.$region"
        val me = http.request("GET", "$api/crm/v6/users?type=CurrentUser", "Zoho-oauthtoken $access")?.get("users").a().firstOrNull().o()
        return Grant(refresh, api, me.str("id").orEmpty(), me.str("full_name") ?: "Zoho CRM", me.str("email").orEmpty())
    }

    suspend fun save(region: String, clientId: String, secret: String, g: Grant): AccountEntity {
        val key = "zoho:${g.userId}"
        auth.saveSecret("$key:refresh", g.refresh); auth.saveSecret("$key:secret", secret.trim())
        val acc = AccountEntity("${Source.ZOHO}:${g.userId}", Source.ZOHO.name, g.email.ifBlank { g.userName }, g.userName, "ok", 0,
            buildJsonObject { put("region", region); put("clientId", clientId.trim()); put("secretKey", key); put("apiDomain", g.apiDomain); put("userId", g.userId); put("appId", "zoho") }.toString())
        repo.upsertAccount(acc)
        return acc
    }

    private suspend fun access(acc: AccountEntity): String {
        tokens[acc.id]?.let { (t, exp) -> if (exp > System.currentTimeMillis() + 60_000) return t }
        val key = acc.metaValue("secretKey") ?: throw AuthExpiredException("Not set up")
        val refresh = auth.secret("$key:refresh") ?: throw AuthExpiredException("No refresh token")
        val res = http.request("POST", "https://accounts.zoho.${acc.metaValue("region")}/oauth/v2/token", null, form = mapOf(
            "grant_type" to "refresh_token", "client_id" to acc.metaValue("clientId").orEmpty(),
            "client_secret" to auth.secret("$key:secret").orEmpty(), "refresh_token" to refresh))
        val t = res.str("access_token") ?: throw AuthExpiredException("Zoho refused the saved sign-in (${res.str("error")})")
        tokens[acc.id] = t to System.currentTimeMillis() + (res.str("expires_in")?.toLongOrNull() ?: 3600) * 1000
        return t
    }

    /** Open tasks someone else gave you, and notes others added. */
    suspend fun fetch(acc: AccountEntity, days: Int = 14): List<Message> = guarded {
        val a = "Zoho-oauthtoken ${access(acc)}"; val api = acc.metaValue("apiDomain")!!; val me = acc.metaValue("userId").orEmpty()
        val since = System.currentTimeMillis() - days * 86_400_000L
        val out = mutableListOf<Message>()
        val tasks = runCatching {
            http.request("GET", "$api/crm/v6/Tasks?fields=Subject,Due_Date,Status,Owner,Created_By,Modified_Time,Created_Time,What_Id,Description&sort_by=Modified_Time&sort_order=desc&per_page=100", a)?.get("data").a()
        }.getOrElse { if (it is HttpException && it.code == 204) JsonArray(emptyList()) else throw it }
        for (t in tasks.mapNotNull { it.o() }) {
            if (t.str("Owner", "id") != me || t.str("Created_By", "id") == me) continue
            if (t.str("Status").equals("Completed", true)) continue
            val ts = time(t.str("Modified_Time")) ?: continue
            if (ts < since) continue
            val what = t.str("What_Id", "name").orEmpty()
            out += Message(
                id = "zoho_task_${t.str("id")}", appId = "zoho", account = acc.address, source = Source.ZOHO,
                from = t.str("Created_By", "name") ?: "Zoho CRM", subject = "Task: ${t.str("Subject").orEmpty()}",
                body = listOfNotNull(t.str("Description"), t.str("Due_Date")?.let { "Due $it" }, what.takeIf { it.isNotBlank() }?.let { "About $it" }).joinToString("\n").ifBlank { t.str("Subject").orEmpty() },
                ts = ts, group = what, externalId = "${t.str("\$se_module").orEmpty()}|${t.str("What_Id", "id").orEmpty()}", threadId = "task:${t.str("id")}",
            )
        }
        val notes = runCatching {
            http.request("GET", "$api/crm/v6/Notes?fields=Note_Title,Note_Content,Parent_Id,Created_By,Created_Time&sort_by=Created_Time&sort_order=desc&per_page=100", a)?.get("data").a()
        }.getOrElse { if (it is HttpException && it.code == 204) JsonArray(emptyList()) else throw it }
        for (n in notes.mapNotNull { it.o() }) {
            if (n.str("Created_By", "id") == me) continue
            val ts = time(n.str("Created_Time")) ?: continue
            if (ts < since) continue
            val parent = n.str("Parent_Id", "name").orEmpty()
            val module = n.str("\$se_module") ?: n.str("Parent_Id", "module", "api_name").orEmpty()
            out += Message(
                id = "zoho_note_${n.str("id")}", appId = "zoho", account = acc.address, source = Source.ZOHO,
                from = n.str("Created_By", "name") ?: "Zoho CRM", subject = n.str("Note_Title")?.takeIf { it.isNotBlank() } ?: "Note on $parent",
                body = n.str("Note_Content").orEmpty(), ts = ts, group = parent,
                externalId = "$module|${n.str("Parent_Id", "id").orEmpty()}", threadId = "rec:${n.str("Parent_Id", "id")}",
            )
        }
        out
    }

    /** Replies are added as a note on the record (for a task: the record it's about). */
    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val acc = repo.accounts().firstOrNull { it.source == Source.ZOHO.name && it.address == m.account } ?: return SendResult.Failed("Zoho CRM isn't connected", false)
        val (module, recordId) = (m.externalId.split('|') + listOf("", "")).take(2)
        if (module.isBlank() || recordId.isBlank()) return SendResult.Failed("This task isn't linked to a record, so there's nowhere to add a note. Open Zoho CRM to update it.", false)
        return guarded {
            http.request("POST", "${acc.metaValue("apiDomain")}/crm/v6/Notes", "Zoho-oauthtoken ${access(acc)}", buildJsonObject {
                putJsonArray("data") {
                    add(buildJsonObject {
                        put("Note_Title", "Re: " + m.subject.removePrefix("Task: ").take(100))
                        put("Note_Content", r.text)
                        putJsonObject("Parent_Id") { putJsonObject("module") { put("api_name", module) }; put("id", recordId) }
                    })
                }
            })
            SendResult.Sent
        }
    }
}

@Suppress("unused")
private fun jsonArrayOf(vararg e: JsonElement) = buildJsonArray { e.forEach { add(it) } }
