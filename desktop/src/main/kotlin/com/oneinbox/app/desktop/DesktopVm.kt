package com.oneinbox.app.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oneinbox.app.cloud.SyncStamps
import com.oneinbox.app.data.FilterDto
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.data.Settings
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.UserData
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.Status
import kotlinx.coroutines.launch

enum class Page { HOME, SETTINGS, RULES, LEARNED }

/** Dialogs over the window. */
sealed interface Dialog {
    data class Rate(val ids: List<String>, val multi: Boolean) : Dialog
    data class Snooze(val ids: List<String>, val sent: Boolean = false) : Dialog
    data class EditFilter(val sectionId: String?) : Dialog
    data class EditSection(val sectionId: String?) : Dialog
    data class Connect(val kind: String) : Dialog
    data object WindowsSetup : Dialog
    data object CloudSetup : Dialog
    /** Add an account (full connection) or an app read from Windows notifications, with search. */
    data object AddApp : Dialog
}

data class Toast(val text: String, val id: Long = System.nanoTime(), val undo: (suspend () -> Unit)? = null)

/** Reply being written in the reading pane. */
data class Draft(val messageId: String, val mode: ReplyMode)

class DesktopVm(val g: AppGraph) {
    val repo = g.repo
    private val scope = g.scope

    var page by mutableStateOf(Page.HOME)
    var dialog by mutableStateOf<Dialog?>(null)
    var toast by mutableStateOf<Toast?>(null)
    var openId by mutableStateOf<String?>(null)
    var draft by mutableStateOf<Draft?>(null)
    /** Selected rows (ids) when picking several messages; null = not selecting. */
    var selection by mutableStateOf<Set<String>?>(null)
    /** The section whose rows are being selected. */
    var selectingSection by mutableStateOf<String?>(null)
    var listWidth by mutableStateOf(repo.kv("ui.listWidth")?.toFloatOrNull() ?: 460f)
    var search by mutableStateOf("")
    var focusSearch by mutableStateOf(false)

    // Settings: the open topic, the search, and each page's scroll position (Back returns to the same place).
    var settingsTopic by mutableStateOf("accounts")
    var settingsQuery by mutableStateOf("")
    var settingsHighlight by mutableStateOf<String?>(null)
    private val scrolls = mutableMapOf<String, androidx.compose.foundation.ScrollState>()
    fun scrollFor(key: String) = scrolls.getOrPut(key) { androidx.compose.foundation.ScrollState(0) }

    fun say(text: String, undo: (suspend () -> Unit)? = null) { toast = Toast(text, undo = undo) }

    // ---------------- messages ----------------

    private fun ids(id: String): List<String> {
        val st = repo.loaded()
        return st.brain.actionIds(id, st.messages, System.currentTimeMillis())
    }

    fun open(id: String) {
        openId = id; draft = null
        repo.opened(id)
    }

    fun done(idsIn: List<String>, expand: Boolean = true) {
        val ids = if (expand) idsIn.flatMap { ids(it) }.distinct() else idsIn
        val before = repo.snapshot(ids)
        repo.markDone(ids)
        selection = null
        say(if (ids.size == 1) "Marked done" else "${ids.size} marked done") { repo.restore(before) }
    }

    fun unread(ids: List<String>) {
        val before = repo.snapshot(ids)
        repo.markUnread(ids); selection = null
        say("Marked unread") { repo.restore(before) }
    }

    fun snooze(ids: List<String>, until: Long) {
        val all = ids.flatMap { ids(it) }.distinct()
        val before = repo.snapshot(all)
        repo.snooze(all, until); selection = null; dialog = null
        if (openId in all) openId = null
        say("Snoozed until " + com.oneinbox.app.domain.Snooze.describe(until, System.currentTimeMillis())) { repo.restore(before) }
    }

    fun quickRate(ids: List<String>, r: Rating) {
        val before = repo.snapshot(ids)
        repo.rate(ids, r, emptyList(), emptyList(), multi = true)
        selection = null
        say("Rated ${r.label.lowercase()}") { repo.restore(before) }
    }

    fun rate(ids: List<String>, multi: Boolean, rating: Rating?, categories: List<String>, labels: List<String>,
             alsoSender: Boolean, makeRule: Boolean, vip: Boolean?) {
        repo.rate(ids, rating, categories, labels, multi, alsoSender, makeRule, vip)
        dialog = null; selection = null
        say("Saved — One Inbox will learn from this")
    }

    fun swipe(id: String, a: SwipeAction) = when (a) {
        SwipeAction.DONE -> done(listOf(id))
        SwipeAction.SNOOZE -> { dialog = Dialog.Snooze(listOf(id)) }
        SwipeAction.IMPORTANT -> quickRate(listOf(id), Rating.IMPORTANT)
        SwipeAction.RATE -> { dialog = Dialog.Rate(listOf(id), false) }
        SwipeAction.SPAM -> quickRate(listOf(id), Rating.SPAM)
        SwipeAction.UNREAD -> unread(listOf(id))
    }

    fun rsvp(id: String, r: RsvpResponse) = scope.launch {
        when (val res = repo.rsvp(id, r)) {
            SendResult.Sent -> say("Answered: ${r.label}")
            is SendResult.Failed -> say(res.reason)
        }
    }

    fun startReply(id: String, mode: ReplyMode) { openId = id; draft = Draft(id, mode) }

    fun send(id: String, r: ReplyRequest, sendAt: Long?, onDone: (Boolean) -> Unit) = scope.launch {
        when (val res = repo.reply(id, r, sendAt)) {
            SendResult.Sent -> { say(if (sendAt != null) "Scheduled" else "Sent"); draft = null; onDone(true) }
            is SendResult.Failed -> { say(if (res.retryable) "${res.reason} — will retry from the outbox" else res.reason); onDone(res.retryable) }
        }
    }

    fun saveDraft(id: String, text: String) = repo.saveDraft(id, text)

    // ---------------- waiting on others ----------------

    fun sentDone(ids: List<String>) {
        val before = repo.sentItems(ids)
        repo.setSentStates(ids, SentState.ANSWERED); selection = null
        say("Marked answered") { repo.restoreSent(before) }
    }
    fun sentUnread(ids: List<String>) { repo.setSentStates(ids, SentState.OPEN); selection = null }
    fun sentStop(ids: List<String>) {
        val before = repo.sentItems(ids)
        repo.setSentStates(ids, SentState.STOPPED); selection = null
        say("Stopped waiting") { repo.restoreSent(before) }
    }
    fun snoozeSent(ids: List<String>, until: Long) { repo.snoozeSent(ids, until); dialog = null; selection = null; say("Reminder moved") }

    // ---------------- sections and filters ----------------

    fun updateUser(f: (UserData) -> UserData) = repo.store.updateUser(f)
    fun updateSettings(f: (Settings) -> Settings) = repo.store.update(f)

    fun setSort(sectionId: String, sort: SortBy) = updateUser { u -> u.copy(sections = u.sections.map { if (it.id == sectionId) it.copy(sort = sort.key) else it }) }
    fun toggleCollapse(sectionId: String) = updateUser { u -> u.copy(sections = u.sections.map { if (it.id == sectionId) it.copy(collapsed = !it.collapsed) else it }) }
    fun setWeights(w: Map<String, Float>, collapse: Set<String>) = updateUser { u ->
        u.copy(sections = u.sections.map { s -> w[s.id]?.let { s.copy(weight = it, collapsed = s.id in collapse) } ?: s })
    }

    /** sectionId null = the filter over the whole inbox. */
    fun setFilter(sectionId: String?, f: Filter) = updateUser { u ->
        if (sectionId == null) u.copy(globalFilter = FilterDto.from(f))
        else u.copy(sections = u.sections.map { if (it.id == sectionId) it.copy(filter = FilterDto.from(f)) else it })
    }
    fun toggleAppFilter(appId: String) {
        val g = repo.store.currentUser().globalFilter.toDomain()
        setFilter(null, g.copy(apps = if (appId in g.apps) g.apps - appId else g.apps + appId))
    }
    fun applySearch(q: String) {
        search = q
        val g = repo.store.currentUser().globalFilter.toDomain()
        setFilter(null, g.copy(q = q))
        if (q.isNotBlank()) updateUser { u -> u.copy(recentSearches = (listOf(q) + u.recentSearches.filter { it != q }).take(8)) }
    }

    fun saveSection(s: SectionDto) = updateUser { u ->
        if (u.sections.any { it.id == s.id }) u.copy(sections = u.sections.map { if (it.id == s.id) s else it })
        else u.copy(sections = u.sections + s)
    }
    fun removeSection(id: String) = updateUser { u -> u.copy(sections = u.sections.filter { it.id != id }) }
    fun moveSection(id: String, by: Int) = updateUser { u ->
        val l = u.sections.toMutableList(); val i = l.indexOfFirst { it.id == id }; val j = i + by
        if (i < 0 || j !in l.indices) u else { val x = l.removeAt(i); l.add(j, x); u.copy(sections = l) }
    }

    /** Reads [appId] from Windows notifications (a known app). */
    fun addNotificationApp(appId: String) = updateSettings { s ->
        val read = com.oneinbox.app.winnotify.WindowsNotifications.readApps(s.connectedApps)
        s.copy(connectedApps = read + appId, mutedApps = s.mutedApps - appId)
    }
    /** Reads any other Windows app (matched by the name it shows in its notifications). */
    fun addCustomNotificationApp(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val id = "w_" + clean.lowercase().filter { it.isLetterOrDigit() }
        updateUser { u -> if (u.customApps.any { it.id == id }) u else u.copy(customApps = u.customApps + com.oneinbox.app.data.CustomAppDto(id, clean, clean, "CHAT")) }
        addNotificationApp(id)
    }
    fun removeNotificationApp(appId: String) = updateSettings { s ->
        s.copy(connectedApps = com.oneinbox.app.winnotify.WindowsNotifications.readApps(s.connectedApps) - appId)
    }

    fun addCategory(c: String) = updateUser { u -> if (u.categories.any { it.equals(c, true) }) u else u.copy(categories = u.categories + c) }
    fun addLabel(l: String) = updateUser { u -> if (u.labels.any { it.equals(l, true) }) u else u.copy(labels = u.labels + l) }

    fun refresh() = scope.launch {
        val r = g.syncNow()
        when {
            r == null -> {}
            r.failedAccounts.isNotEmpty() -> say("Some accounts didn't sync: " + r.failedAccounts.joinToString { it.substringAfter(':') })
            r.newMessages > 0 -> say("${r.newMessages} new")
            else -> say("Up to date")
        }
        g.cloudNow()
    }

    fun saveListWidth(w: Float) { listWidth = w; repo.putKv("ui.listWidth", w.toString()) }

    fun launch(block: suspend () -> Unit) = scope.launch { block() }

}
