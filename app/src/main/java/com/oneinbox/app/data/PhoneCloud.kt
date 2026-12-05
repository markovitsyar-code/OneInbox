package com.oneinbox.app.data

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.cloud.CloudSync
import com.oneinbox.app.cloud.DriveClient
import com.oneinbox.app.sync.Http
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Phone side of "Sync with your PC" through Google Drive (see cloud/CloudSync.kt, shared with the Windows app).
 * Google access comes from Google Play services (the phone's Google account), so nothing extra is typed here
 * except the sync passphrase, which is kept encrypted like the other passwords.
 */
class PhoneCloud(private val context: Context, private val repo: Repository, private val auth: AuthManager, private val http: Http) {

    data class Status(val on: Boolean, val account: String = "", val lastRun: Long = 0, val devices: List<String> = emptyList(),
                      val error: String? = null, val running: Boolean = false)

    companion object {
        /** True while One Inbox is on screen (sync checks more often). */
        @Volatile var foreground = false
    }

    private val _status = MutableStateFlow(Status(false))
    val status: StateFlow<Status> = _status
    private val mutex = Mutex()

    /** Thrown when Google needs the user to choose an account or allow access: launch [intent] from the screen. */
    class NeedsConsent(val intent: IntentSender) : Exception("Google needs your OK")

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DriveClient.SCOPE), Scope("email")))
        .build()

    private suspend fun authorize(): AuthorizationResult = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context).authorize(request())
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** A Drive access token; throws [NeedsConsent] when the user has to approve first. */
    suspend fun token(): String {
        val r = authorize()
        if (r.hasResolution()) throw NeedsConsent(r.pendingIntent!!.intentSender)
        return r.accessToken ?: throw IllegalStateException("Google didn't give access")
    }

    /** After the consent screen: true when access was granted. */
    fun consentResult(data: Intent?): Boolean = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken != null
    }.getOrDefault(false)

    suspend fun isOn() = repo.syncKv("sync.on") == "1" && !auth.secret("sync:passphrase").isNullOrBlank()

    suspend fun refreshStatus() {
        _status.value = Status(isOn(), repo.syncKv("sync.account").orEmpty(), repo.syncKv("sync.lastRun")?.toLongOrNull() ?: 0)
    }

    /** Saves the passphrase and turns sync on. Throws [NeedsConsent] the first time. */
    suspend fun turnOn(passphrase: String): CloudSync.Result? {
        auth.saveSecret("sync:passphrase", passphrase)
        val t = token()
        val email = runCatching {
            http.request("GET", "https://www.googleapis.com/oauth2/v3/userinfo", "Bearer $t")?.get("email")?.jsonPrimitive?.content
        }.getOrNull() ?: "Google account"
        repo.putSyncKv("sync.on", "1"); repo.putSyncKv("sync.account", email)
        return run()
    }

    suspend fun changePassphrase(p: String) {
        auth.saveSecret("sync:passphrase", p)
        repo.putSyncKv("sync.lastHash", ""); repo.putSyncKv("sync.seen", "{}")
        run()
    }

    suspend fun turnOff(removeData: Boolean) {
        if (removeData) runCatching { DriveClient(http) { token() }.deleteAll() }
        repo.putSyncKv("sync.on", "0")
        auth.saveSecret("sync:passphrase", "")
        refreshStatus()
    }

    /** One sync round; quiet when sync is off. */
    suspend fun run(): CloudSync.Result? {
        if (!isOn()) return null
        return mutex.withLock {
            _status.value = _status.value.copy(on = true, running = true)
            val name = "Phone " + listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).distinct().joinToString(" ")
            val r = runCatching { CloudSync(repo, DriveClient(http) { token() }, auth.secret("sync:passphrase").orEmpty(), name).run() }
                .getOrElse { CloudSync.Result(false, emptyList(), friendly(it)) }
            _status.value = Status(true, repo.syncKv("sync.account").orEmpty(),
                if (r.ok) System.currentTimeMillis() else _status.value.lastRun, r.devices, r.error, false)
            r
        }
    }

    private fun friendly(e: Throwable): String = when {
        e is NeedsConsent -> "Open One Inbox › Settings › Sync to allow Google Drive again"
        e is com.oneinbox.app.sync.HttpException && e.code == 403 && e.body.contains("accessNotConfigured") ->
            "Turn on the Google Drive API in your Google Cloud project"
        e is java.io.IOException -> "No connection to Google Drive right now"
        else -> e.message ?: "Sync failed"
    }
}
