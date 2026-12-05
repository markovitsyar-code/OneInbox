package com.oneinbox.app.winnotify

import com.oneinbox.app.cloud.CloudSync
import com.oneinbox.app.data.Repository
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.sameMessage
import com.oneinbox.app.sync.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Reads new messages from the Windows notification center (WhatsApp Desktop and other apps), like the Android app
 * reads phone notifications. Windows only lets a packaged app do this, so it runs the small helper
 * OneInboxNotify.exe that comes inside the One Inbox package, and reads what it prints.
 */
class WindowsNotifications(private val repo: Repository, private val scope: CoroutineScope, private val onNew: (List<Message>) -> Unit) {

    /** "Allowed", "Denied", "Unspecified" (not asked yet), or "Unavailable" (helper missing, e.g. not installed from the package). */
    private val _access = MutableStateFlow("Unknown")
    val access: StateFlow<String> = _access

    /** Apps seen in the notification center (display names), for the list in Settings. */
    private val _seenApps = MutableStateFlow(repo.kv("win.seenApps")?.split('\n')?.filter { it.isNotBlank() }?.toSet() ?: emptySet())
    val seenApps: StateFlow<Set<String>> = _seenApps

    /** The last error the helper reported (shown in the setup window). */
    val lastError = MutableStateFlow<String?>(null)

    private var job: Job? = null
    private var process: Process? = null

    private val helper: File? by lazy {
        val dir = System.getProperty("compose.application.resources.dir")?.let { File(it) }
        listOfNotNull(
            dir?.let { File(it, "OneInboxNotify.exe") },
            File(System.getProperty("user.dir"), "OneInboxNotify.exe"),
            ProcessHandle.current().info().command().orElse(null)?.let { File(File(it).parentFile, "OneInboxNotify.exe") },
            ProcessHandle.current().info().command().orElse(null)?.let { File(File(it).parentFile.parentFile, "OneInboxNotify.exe") },
        ).firstOrNull { it.exists() }
    }

    /** Screenshots for the user guide: behave as if notification access were set up. */
    var demo = false
    fun demoAccess(a: String) { demo = true; _access.value = a }

    val available get() = demo || helper != null

    suspend fun refreshStatus(): String = withContext(Dispatchers.IO) {
        if (demo) return@withContext _access.value
        val h = helper ?: return@withContext "Unavailable".also { _access.value = it }
        val out = runOnce(h, "status")
        if (out?.get("access") == null) lastError.value = out?.get("message")?.jsonPrimitive?.content
        (out?.get("access")?.jsonPrimitive?.content ?: "Unknown").also { _access.value = it }
    }

    /** Shows Windows' own "Let One Inbox access your notifications?" prompt (only when not asked before). */
    suspend fun requestAccess(): String = withContext(Dispatchers.IO) {
        val h = helper ?: return@withContext "Unavailable"
        val out = runOnce(h, "request")
        lastError.value = out?.get("message")?.jsonPrimitive?.content ?: if (out == null) "no answer from the helper" else null
        (out?.get("access")?.jsonPrimitive?.content ?: "Unknown").also { _access.value = it }
    }

    private fun runOnce(h: File, mode: String): JsonObject? = try {
        val p = ProcessBuilder(h.absolutePath, mode).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader(Charsets.UTF_8).readText()
        val code = p.waitFor()
        val line = out.lines().lastOrNull { it.trim().startsWith("{") }
        line?.let { runCatching { Http.json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: kotlinx.serialization.json.buildJsonObject {
                put("message", kotlinx.serialization.json.JsonPrimitive("helper ended (code $code) ${out.take(300)}".trim()))
            }
    } catch (e: Exception) {
        kotlinx.serialization.json.buildJsonObject { put("message", kotlinx.serialization.json.JsonPrimitive("couldn't start the helper: ${e.message}")) }
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val h = helper
                if (h == null) { _access.value = "Unavailable"; return@launch }
                runCatching {
                    val p = ProcessBuilder(h.absolutePath, "listen").redirectErrorStream(true).start()
                    process = p
                    p.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (!isActive) break
                            val o = runCatching { Http.json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                            when (o["type"]?.jsonPrimitive?.content) {
                                "status" -> _access.value = o["access"]?.jsonPrimitive?.content ?: "Unknown"
                                "note" -> { _access.value = "Allowed"; handle(o) }
                            }
                        }
                    }
                }
                delay(5_000) // helper stopped (e.g. after sleep): start it again
            }
        }
    }

    fun stop() { job?.cancel(); process?.destroy() }

    private fun handle(o: JsonObject) {
        val appName = o["app"]?.jsonPrimitive?.content.orEmpty()
        if (appName.isBlank() || appName.contains("One Inbox", true)) return
        if (appName !in _seenApps.value) {
            _seenApps.value = _seenApps.value + appName
            repo.putKv("win.seenApps", _seenApps.value.joinToString("\n"))
        }
        // Apps you added yourself (Claude, ChatGPT, Visual Studio…) are matched by their name.
        val custom = repo.store.currentUser().customApps
        val appId = custom.firstOrNull { appName.contains(it.packageName, true) || appName.contains(it.name, true) }?.id ?: appIdFor(appName) ?: return
        val s = repo.store.current()
        if (appId !in readApps(s.connectedApps) || appId in s.mutedApps) return
        // Apps fully connected (Gmail, Outlook, Teams, Slack…) come in through their connection instead.
        if (repo.hasFullConnection(appId)) return
        val title = o["title"]?.jsonPrimitive?.content.orEmpty().trim()
        var body = o["body"]?.jsonPrimitive?.content.orEmpty().trim()
        if (title.isBlank() && body.isBlank()) return
        val ts = o["ts"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        // Group chats: "Sender: text" under the group's name.
        var from = title; var group = ""
        val m = Regex("^([^:\\n]{1,40}):\\s+(.+)$", RegexOption.DOT_MATCHES_ALL).find(body)
        if (m != null && appId in setOf("whatsapp", "telegram", "signal")) { group = title; from = m.groupValues[1].trim(); body = m.groupValues[2].trim() }
        if (isSummary(body)) return
        val me = s.myNames.split(',').map { it.trim() }.filter { it.length >= 2 }
        val msg = Message(
            id = "win_" + CloudSync.sha("$appId|$title|$body|${ts / 60_000}").take(24), appId = appId, account = "",
            source = Source.NOTIFICATION, from = from.ifBlank { Apps.get(appId).name }, subject = "", body = body, ts = ts, group = group,
            mention = me.any { body.contains("@$it", true) },
        )
        val fresh = repo.ingest(listOf(msg))
        if (fresh.isNotEmpty()) onNew(fresh)
    }

    /** "3 new messages", "You have 2 unread chats": counters, not messages. */
    private fun isSummary(body: String) = Regex("^\\d+ (new )?(messages?|chats?)\\b.*", RegexOption.IGNORE_CASE).matches(body)

    companion object {
        /** Apps read from Windows notifications by default. */
        val DEFAULT_APPS = setOf("whatsapp")

        fun readApps(connected: Set<String>) = connected.ifEmpty { DEFAULT_APPS }

        fun appIdFor(displayName: String): String? {
            val n = displayName.lowercase()
            return when {
                "whatsapp" in n -> "whatsapp"
                "telegram" in n -> "telegram"
                "signal" in n -> "signal"
                "messenger" in n -> "messenger"
                "discord" in n -> "discord"
                "viber" in n -> "viber"
                "skype" in n -> "skype"
                "slack" in n -> "slack"
                "teams" in n -> "teams"
                "outlook" in n || n == "mail" -> "outlook"
                "zoom" in n -> "zoom"
                "webex" in n -> "webex"
                "line" == n -> "line"
                "wechat" in n -> "wechat"
                "element" == n -> "element"
                "mattermost" in n -> "mattermost"
                else -> Apps.catalog.firstOrNull { it.name.equals(displayName, true) }?.id
            }
        }
    }
}
