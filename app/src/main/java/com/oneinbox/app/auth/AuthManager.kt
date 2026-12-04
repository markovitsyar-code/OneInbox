package com.oneinbox.app.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.oneinbox.app.BuildConfig
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Source
import com.oneinbox.app.sync.Http
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** The sign-in for this account has expired or was revoked; the user must sign in again. */
class AuthExpiredException(message: String) : Exception(message)

enum class Provider(val label: String) { GOOGLE("Google (Gmail)"), MICROSOFT("Microsoft (Outlook + Teams)") }

/**
 * Sign-in with Google and Microsoft using AppAuth (OAuth 2.0 + PKCE, in the system browser).
 * Tokens are kept in EncryptedSharedPreferences and refreshed automatically.
 */
class AuthManager(private val context: Context, private val repo: Repository, private val http: Http) {

    private val service by lazy { AuthorizationService(context) }
    private val locks = HashMap<String, Mutex>()

    private val prefs by lazy {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "tokens", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    val isGoogleConfigured get() = !BuildConfig.GOOGLE_CLIENT_ID.startsWith("REPLACE_ME")
    val isMicrosoftConfigured get() = microsoftClientId() != "00000000-0000-0000-0000-000000000000"

    /** The Microsoft app (client) ID: entered in Settings, or built in from the GitHub secret. */
    fun microsoftClientId(): String = prefs.getString("cfg:msClientId", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.MICROSOFT_CLIENT_ID
    /** Directory (tenant) ID for an app registered for one organization only; blank = any account. */
    fun microsoftTenant(): String = prefs.getString("cfg:msTenant", null).orEmpty()
    fun setMicrosoftApp(clientId: String, tenant: String) =
        prefs.edit().putString("cfg:msClientId", clientId.trim()).putString("cfg:msTenant", tenant.trim()).apply()

    private fun config(p: Provider) = when (p) {
        Provider.GOOGLE -> AuthorizationServiceConfiguration(
            Uri.parse("https://accounts.google.com/o/oauth2/v2/auth"),
            Uri.parse("https://oauth2.googleapis.com/token"),
        )
        Provider.MICROSOFT -> microsoftTenant().ifBlank { "common" }.let { t ->
            AuthorizationServiceConfiguration(
                Uri.parse("https://login.microsoftonline.com/$t/oauth2/v2.0/authorize"),
                Uri.parse("https://login.microsoftonline.com/$t/oauth2/v2.0/token"),
            )
        }
    }

    private fun scopes(p: Provider) = when (p) {
        // gmail.modify = read, send, and mark read/unread. It is a "restricted" scope: see docs/SETUP.md.
        Provider.GOOGLE -> listOf("openid", "email", "profile", "https://www.googleapis.com/auth/gmail.modify")
        Provider.MICROSOFT -> listOf(
            "openid", "profile", "email", "offline_access", "User.Read",
            "Mail.ReadWrite", "Mail.Send", "Calendars.ReadWrite", "Chat.ReadWrite",
        )
    }

    /** Intent that opens the provider's sign-in page in the browser. */
    fun signInIntent(p: Provider): Intent {
        val (clientId, redirect) = when (p) {
            Provider.GOOGLE -> BuildConfig.GOOGLE_CLIENT_ID to BuildConfig.GOOGLE_REDIRECT_URI
            Provider.MICROSOFT -> microsoftClientId() to BuildConfig.MICROSOFT_REDIRECT_URI
        }
        val request = AuthorizationRequest.Builder(config(p), clientId, ResponseTypeValues.CODE, Uri.parse(redirect))
            .setScopes(scopes(p))
            .setPrompt("select_account")
            .build()
        return service.getAuthorizationRequestIntent(request)
    }

    /** Finishes sign-in after the browser returns. Creates the account(s): Microsoft adds both Outlook and Teams. */
    suspend fun completeSignIn(p: Provider, data: Intent): Result<List<AccountEntity>> = runCatching {
        val resp = AuthorizationResponse.fromIntent(data)
        val err = AuthorizationException.fromIntent(data)
        if (resp == null) throw IllegalStateException(err?.errorDescription ?: err?.error ?: "Sign-in was cancelled")
        val state = AuthState(resp, err)
        val tokenResp = suspendCancellableCoroutine { cont ->
            service.performTokenRequest(resp.createTokenExchangeRequest()) { tr, ex ->
                if (tr != null) cont.resume(tr) else cont.resumeWithException(ex ?: IllegalStateException("Token request failed"))
            }
        }
        state.update(tokenResp, null)
        val access = tokenResp.accessToken ?: throw IllegalStateException("No access token")
        when (p) {
            Provider.GOOGLE -> {
                val profile = http.getJson("https://gmail.googleapis.com/gmail/v1/users/me/profile", access)
                val email = profile["emailAddress"]!!.jsonPrimitive.content
                val tokenKey = "google:$email"
                save(tokenKey, state)
                val acc = AccountEntity("${Source.GMAIL}:$email", Source.GMAIL.name, email, email, "ok", 0,
                    buildJsonObject { put("tokenKey", tokenKey) }.toString())
                repo.upsertAccount(acc); listOf(acc)
            }
            Provider.MICROSOFT -> {
                val me = http.getJson("https://graph.microsoft.com/v1.0/me?\$select=id,displayName,mail,userPrincipalName", access)
                val email = me["mail"]?.jsonPrimitive?.contentOrNullSafe() ?: me["userPrincipalName"]!!.jsonPrimitive.content
                val name = me["displayName"]?.jsonPrimitive?.contentOrNullSafe() ?: email
                val userId = me["id"]!!.jsonPrimitive.content
                val tenant = claim(tokenResp.idToken, "tid").orEmpty()
                val tokenKey = "microsoft:$userId"
                save(tokenKey, state)
                val meta = buildJsonObject { put("tokenKey", tokenKey); put("userId", userId); put("tenantId", tenant) }.toString()
                val outlook = AccountEntity("${Source.OUTLOOK}:$email", Source.OUTLOOK.name, email, name, "ok", 0, meta)
                val teams = AccountEntity("${Source.TEAMS}:$email", Source.TEAMS.name, email, name, "ok", 0, meta)
                repo.upsertAccount(outlook); repo.upsertAccount(teams); listOf(outlook, teams)
            }
        }
    }

    /** A fresh access token for an account; refreshes when needed. */
    suspend fun accessToken(account: AccountEntity): String {
        val key = meta(account)["tokenKey"]?.jsonPrimitive?.content ?: throw AuthExpiredException("No sign-in stored")
        val lock = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
        return lock.withLock {
            val raw = prefs.getString(key, null) ?: throw AuthExpiredException("No sign-in stored")
            val state = AuthState.jsonDeserialize(raw)
            suspendCancellableCoroutine { cont ->
                state.performActionWithFreshTokens(service) { token, _, ex ->
                    if (token != null) {
                        prefs.edit().putString(key, state.jsonSerializeString()).apply()
                        cont.resume(token)
                    } else if (ex != null && ex.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR) {
                        cont.resumeWithException(AuthExpiredException(ex.errorDescription ?: "Sign-in expired"))
                    } else {
                        cont.resumeWithException(java.io.IOException(ex?.errorDescription ?: "Couldn't refresh sign-in"))
                    }
                }
            }
        }
    }

    fun meta(account: AccountEntity): JsonObject =
        runCatching { Http.json.parseToJsonElement(account.meta).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    /** Passwords for email accounts (IMAP/SMTP), encrypted like the sign-in tokens. */
    fun saveSecret(key: String, value: String) = prefs.edit().putString("secret:$key", value).apply()
    fun secret(key: String): String? = prefs.getString("secret:$key", null)
    private fun removeSecret(key: String) = prefs.edit().remove("secret:$key").apply()

    suspend fun signOut(account: AccountEntity) {
        val secretKey = meta(account)["secretKey"]?.jsonPrimitive?.content
        val key = meta(account)["tokenKey"]?.jsonPrimitive?.content
        repo.removeAccount(account)
        // Jira and Confluence share one Atlassian token: keep it while either remains.
        if (secretKey != null && repo.accounts().none { meta(it)["secretKey"]?.jsonPrimitive?.content == secretKey }) {
            removeSecret(secretKey); removeSecret("$secretKey:refresh"); removeSecret("$secretKey:secret")
        }
        // Microsoft tokens are shared by Outlook and Teams: keep them while either remains.
        if (key != null && repo.accounts().none { meta(it)["tokenKey"]?.jsonPrimitive?.content == key }) {
            prefs.edit().remove(key).apply()
        }
    }

    private fun save(key: String, state: AuthState) = prefs.edit().putString(key, state.jsonSerializeString()).apply()

    private fun claim(idToken: String?, name: String): String? = runCatching {
        val payload = idToken!!.split('.')[1]
        JSONObject(String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))).optString(name)
    }.getOrNull()
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content.ifBlank { null }
