package com.oneinbox.app.auth

import com.oneinbox.app.cloud.DriveClient
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.desktop.SecretStore
import com.oneinbox.app.domain.Source
import com.oneinbox.app.sync.Http
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The sign-in for this account has expired or was revoked; the user must sign in again. */
class AuthExpiredException(message: String) : Exception(message)

enum class Provider(val label: String) { GOOGLE("Google (Gmail)"), MICROSOFT("Microsoft (Outlook + Teams)") }

/**
 * Windows: sign-in with Google and Microsoft in the default browser (OAuth 2.0 + PKCE, answer received on
 * http://127.0.0.1). Tokens and passwords are kept encrypted for this Windows user (see [SecretStore])
 * and stay through upgrades.
 */
class AuthManager(private val repo: Repository, private val http: Http, private val secrets: SecretStore) {

    @Serializable
    private data class Tokens(
        val access: String, val refresh: String?, val expiresAt: Long, val tokenUrl: String,
        val clientId: String, val clientSecret: String? = null, val scope: String = "",
    )

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val locks = HashMap<String, Mutex>()

    // ---------------- app registrations entered by the user ----------------

    fun googleClientId() = secrets.get("cfg:googleClientId").orEmpty()
    fun googleClientSecret() = secrets.get("cfg:googleClientSecret").orEmpty()
    fun setGoogleApp(id: String, secret: String) { secrets.put("cfg:googleClientId", id.trim()); secrets.put("cfg:googleClientSecret", secret.trim()) }
    val isGoogleConfigured get() = googleClientId().endsWith(".apps.googleusercontent.com") && googleClientSecret().isNotBlank()

    fun microsoftClientId() = secrets.get("cfg:msClientId").orEmpty()
    fun microsoftTenant() = secrets.get("cfg:msTenant").orEmpty()
    fun setMicrosoftApp(clientId: String, tenant: String) { secrets.put("cfg:msClientId", clientId.trim()); secrets.put("cfg:msTenant", tenant.trim()) }
    val isMicrosoftConfigured get() = microsoftClientId().length >= 32

    private fun authUrl(p: Provider) = when (p) {
        Provider.GOOGLE -> "https://accounts.google.com/o/oauth2/v2/auth"
        Provider.MICROSOFT -> "https://login.microsoftonline.com/${microsoftTenant().ifBlank { "common" }}/oauth2/v2.0/authorize"
    }
    private fun tokenUrl(p: Provider) = when (p) {
        Provider.GOOGLE -> "https://oauth2.googleapis.com/token"
        Provider.MICROSOFT -> "https://login.microsoftonline.com/${microsoftTenant().ifBlank { "common" }}/oauth2/v2.0/token"
    }

    private val googleMail = listOf("openid", "email", "profile", "https://www.googleapis.com/auth/gmail.modify")
    private val microsoft = listOf("openid", "profile", "email", "offline_access", "User.Read",
        "Mail.ReadWrite", "Mail.Send", "Calendars.ReadWrite", "Chat.ReadWrite")

    // ---------------- sign-in ----------------

    /** Opens the provider's sign-in page in the browser and waits for the answer. Creates the account(s). */
    suspend fun signIn(p: Provider): Result<List<AccountEntity>> = runCatching {
        val scopes = if (p == Provider.GOOGLE) googleMail else microsoft
        val t = browserSignIn(p, scopes)
        when (p) {
            Provider.GOOGLE -> {
                val email = http.getJson("https://gmail.googleapis.com/gmail/v1/users/me/profile", t.access)["emailAddress"]!!.jsonPrimitive.content
                val key = "google:$email"
                saveTokens(key, t.tokens)
                val acc = AccountEntity("${Source.GMAIL}:$email", Source.GMAIL.name, email, email, "ok", 0,
                    buildJsonObject { put("tokenKey", key) }.toString())
                repo.upsertAccount(acc); listOf(acc)
            }
            Provider.MICROSOFT -> {
                val me = http.getJson("https://graph.microsoft.com/v1.0/me?\$select=id,displayName,mail,userPrincipalName", t.access)
                val email = me.str("mail") ?: me.str("userPrincipalName")!!
                val name = me.str("displayName") ?: email
                val userId = me.str("id")!!
                val tenant = claim(t.access, "tid").orEmpty()
                val key = "microsoft:$userId"
                saveTokens(key, t.tokens)
                val meta = buildJsonObject { put("tokenKey", key); put("userId", userId); put("tenantId", tenant) }.toString()
                val outlook = AccountEntity("${Source.OUTLOOK}:$email", Source.OUTLOOK.name, email, name, "ok", 0, meta)
                val teams = AccountEntity("${Source.TEAMS}:$email", Source.TEAMS.name, email, name, "ok", 0, meta)
                repo.upsertAccount(outlook); repo.upsertAccount(teams); listOf(outlook, teams)
            }
        }
    }

    /** Google sign-in for sync only (hidden One Inbox space in Google Drive). Returns the Google account's email. */
    suspend fun signInForSync(): Result<String> = runCatching {
        val t = browserSignIn(Provider.GOOGLE, listOf("openid", "email", DriveClient.SCOPE))
        val email = claim(t.idToken ?: "", "email") ?: "Google account"
        saveTokens(SYNC_KEY, t.tokens)
        email
    }

    fun hasSyncSignIn() = secrets.get(SYNC_KEY) != null
    fun forgetSyncSignIn() = secrets.remove(SYNC_KEY)
    suspend fun syncToken(): String = fresh(SYNC_KEY)

    private class SignInResult(val tokens: Tokens, val idToken: String?) { val access get() = tokens.access }

    private suspend fun browserSignIn(p: Provider, scopes: List<String>): SignInResult {
        val clientId = if (p == Provider.GOOGLE) googleClientId() else microsoftClientId()
        if (p == Provider.GOOGLE && !isGoogleConfigured) throw IllegalStateException("Enter your Google app's client ID and secret first")
        if (p == Provider.MICROSOFT && !isMicrosoftConfigured) throw IllegalStateException("Enter your Microsoft app's ID first")
        val verifier = random(48)
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = random(16)
        val answer = CompletableDeferred<Map<String, String>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val q = parseQuery(ex.requestURI.rawQuery.orEmpty())
            val ok = q["code"] != null
            val page = """<html><body style="font-family:Segoe UI,sans-serif;background:#0B0E13;color:#E6EAF0;text-align:center;padding-top:80px">
                <h2>${if (ok) "Signed in" else "Sign-in didn't finish"}</h2><p>${if (ok) "You can close this tab and go back to One Inbox." else (q["error_description"] ?: q["error"] ?: "")}</p></body></html>"""
            val bytes = page.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) }
            if (q.containsKey("code") || q.containsKey("error")) answer.complete(q)
        }
        server.start()
        try {
            val redirect = if (p == Provider.GOOGLE) "http://127.0.0.1:${server.address.port}" else "http://localhost:${server.address.port}"
            val url = authUrl(p) + "?" + form(
                "client_id" to clientId, "response_type" to "code", "redirect_uri" to redirect,
                "scope" to scopes.joinToString(" "), "state" to state, "code_challenge" to challenge,
                "code_challenge_method" to "S256", "prompt" to "select_account",
            ) + if (p == Provider.GOOGLE) "&access_type=offline&include_granted_scopes=true" else ""
            Browser.open(url)
            val q = withTimeout(5 * 60_000L) { answer.await() }
            if (q["state"] != state) throw IllegalStateException("Sign-in answer didn't match; try again")
            val code = q["code"] ?: throw IllegalStateException(q["error_description"] ?: q["error"] ?: "Sign-in was cancelled")
            val fields = mutableMapOf("client_id" to clientId, "grant_type" to "authorization_code", "code" to code,
                "redirect_uri" to redirect, "code_verifier" to verifier)
            if (p == Provider.GOOGLE) fields["client_secret"] = googleClientSecret()
            else fields["scope"] = scopes.joinToString(" ")
            val r = http.request("POST", tokenUrl(p), null, form = fields) ?: throw IllegalStateException("No answer from sign-in server")
            val tokens = Tokens(r.str("access_token")!!, r.str("refresh_token"),
                System.currentTimeMillis() + (r.str("expires_in")?.toLongOrNull() ?: 3600) * 1000, tokenUrl(p), clientId,
                if (p == Provider.GOOGLE) googleClientSecret() else null, scopes.joinToString(" "))
            return SignInResult(tokens, r.str("id_token"))
        } finally {
            server.stop(0)
        }
    }

    // ---------------- tokens ----------------

    /** A fresh access token for an account; refreshes when needed. */
    suspend fun accessToken(account: AccountEntity): String {
        val key = meta(account)["tokenKey"]?.jsonPrimitive?.content ?: throw AuthExpiredException("No sign-in stored")
        return fresh(key)
    }

    private suspend fun fresh(key: String): String {
        val lock = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
        return lock.withLock {
            val t = secrets.get(key)?.let { json.decodeFromString<Tokens>(it) } ?: throw AuthExpiredException("No sign-in stored")
            if (t.expiresAt > System.currentTimeMillis() + 120_000) return@withLock t.access
            val refresh = t.refresh ?: throw AuthExpiredException("Sign-in expired")
            val fields = mutableMapOf("client_id" to t.clientId, "grant_type" to "refresh_token", "refresh_token" to refresh)
            t.clientSecret?.let { fields["client_secret"] = it }
            if (t.tokenUrl.contains("microsoftonline")) fields["scope"] = t.scope
            val r = try {
                http.request("POST", t.tokenUrl, null, form = fields)!!
            } catch (e: com.oneinbox.app.sync.HttpException) {
                if (e.code in 400..401) throw AuthExpiredException("Sign-in expired") else throw e
            }
            val n = t.copy(access = r.str("access_token")!!, refresh = r.str("refresh_token") ?: refresh,
                expiresAt = System.currentTimeMillis() + (r.str("expires_in")?.toLongOrNull() ?: 3600) * 1000)
            saveTokens(key, n)
            n.access
        }
    }

    private fun saveTokens(key: String, t: Tokens) = secrets.put(key, json.encodeToString(t))

    fun meta(account: AccountEntity): JsonObject =
        runCatching { Http.json.parseToJsonElement(account.meta).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    /** Passwords and API tokens, encrypted like the sign-in tokens. */
    fun saveSecret(key: String, value: String) = secrets.put("secret:$key", value)
    fun secret(key: String): String? = secrets.get("secret:$key")

    suspend fun signOut(account: AccountEntity) {
        val secretKey = meta(account)["secretKey"]?.jsonPrimitive?.content
        val key = meta(account)["tokenKey"]?.jsonPrimitive?.content
        repo.removeAccount(account)
        if (secretKey != null && repo.accounts().none { meta(it)["secretKey"]?.jsonPrimitive?.content == secretKey }) {
            secrets.remove("secret:$secretKey"); secrets.remove("secret:$secretKey:refresh"); secrets.remove("secret:$secretKey:secret")
        }
        if (key != null && repo.accounts().none { meta(it)["tokenKey"]?.jsonPrimitive?.content == key }) secrets.remove(key)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content?.ifBlank { null }

    private fun claim(jwt: String, name: String): String? = runCatching {
        val payload = jwt.split('.')[1]
        Http.json.parseToJsonElement(String(Base64.getUrlDecoder().decode(payload))).jsonObject[name]?.jsonPrimitive?.content
    }.getOrNull()

    companion object {
        const val SYNC_KEY = "google:sync"
        private fun random(n: Int) = b64url(ByteArray(n).also { SecureRandom().nextBytes(it) })
        private fun b64url(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun form(vararg p: Pair<String, String>) = p.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
        private fun parseQuery(q: String) = q.split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
    }
}

/** Opens a web page in the default browser. */
object Browser {
    /** Windows Settings pages (ms-settings:…) must open through Windows, not the web browser. */
    fun openSettings(uri: String) {
        runCatching { ProcessBuilder("explorer.exe", uri).start() }.onFailure { open(uri) }
    }

    fun open(url: String) {
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }.onFailure {
            runCatching { Runtime.getRuntime().exec(arrayOf("rundll32", "url.dll,FileProtocolHandler", url)) }
        }
    }
}
