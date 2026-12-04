package com.oneinbox.app.ui

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.FilterDto
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.data.Settings
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.UserData
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Snooze
import com.oneinbox.app.domain.SortBy
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Reply(val id: String) : Screen
    data object Search : Screen
    data object Settings : Screen
    data class Contact(val name: String) : Screen
    data object Rules : Screen
    data object Learned : Screen
    data object AddApp : Screen
    /** Email + password form. [appId] picks the provider's settings; [fixAccount] re-enters a password. */
    data class EmailAccount(val appId: String? = null, val fixAccount: String? = null) : Screen
}

/** An app installed on the phone, for the "add an app" search. */
data class InstalledApp(val label: String, val packageName: String, val icon: android.graphics.drawable.Drawable?)

sealed interface Sheet {
    data class Rate(val ids: List<String>, val multi: Boolean) : Sheet
    data class SnoozeFor(val ids: List<String>) : Sheet
    /** sectionId null = filter for every section; "new" = define a new section. */
    data class FilterFor(val sectionId: String?) : Sheet
    data class FollowUp(val id: String) : Sheet
    data object NewRule : Sheet
    data object Vips : Sheet
    data object AddSection : Sheet
    data object Digest : Sheet
}

data class Toast(val text: String, val id: Long = System.nanoTime(), val undo: (suspend () -> Unit)? = null)

/** Holds navigation and turns user actions into repository calls. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as OneInboxApp).container
    val state: StateFlow<InboxState> = c.repo.state
    private val repo: Repository get() = c.repo

    var stack by mutableStateOf(listOf<Screen>(Screen.Home)); private set
    var sheet by mutableStateOf<Sheet?>(null)
    var toast by mutableStateOf<Toast?>(null)
    /** null = not selecting. */
    var selection by mutableStateOf<Set<String>?>(null)
    var locked by mutableStateOf(false)
    private var maximizedFrom: List<Pair<String, Boolean>>? = null
    var maximized by mutableStateOf<String?>(null); private set

    val screen get() = stack.last()
    fun go(s: Screen) { stack = stack + s }
    fun back(): Boolean { if (stack.size <= 1) return false; stack = stack.dropLast(1); return true }

    fun say(text: String, undo: (suspend () -> Unit)? = null) { toast = Toast(text, undo = undo) }
    fun undo() { val t = toast ?: return; toast = null; t.undo?.let { viewModelScope.launch { it() } } }

    private val now get() = System.currentTimeMillis()
    private fun actionIds(id: String) = state.value.brain.actionIds(id, state.value.messages, now)

    // ---------------- messages ----------------

    fun open(id: String) {
        val sel = selection
        if (sel != null) { selection = if (id in sel) sel - id else sel + id; return }
        viewModelScope.launch {
            repo.opened(id)
            val st = state.value
            val bodyOpen = st.user.sections.any { it.type == "body" && !it.collapsed }
            if (st.settings.tapPreviews && bodyOpen) previewId = id else { previewId = id; go(Screen.Reply(id)) }
        }
    }

    /** The message shown in the "Message" section. */
    var previewId by mutableStateOf<String?>(null)

    private fun withUndo(ids: List<String>, text: String, action: suspend () -> Unit) = viewModelScope.launch {
        val before = repo.snapshot(ids)
        action()
        say(text) { repo.restore(before) }
    }

    fun markDone(ids: List<String>) = withUndo(ids, if (ids.size > 1) "${ids.size} marked done" else "Marked done") { repo.markDone(ids) }
    fun markUnread(ids: List<String>) = withUndo(ids, "Marked unread") { repo.markUnread(ids) }

    fun toggleDone(m: Message) = if (m.status.key == "waiting") markDone(listOf(m.id)) else markUnread(listOf(m.id))

    fun swipe(action: SwipeAction, id: String) {
        val ids = actionIds(id)
        when (action) {
            SwipeAction.DONE -> markDone(ids)
            SwipeAction.UNREAD -> markUnread(ids)
            SwipeAction.SNOOZE -> sheet = Sheet.SnoozeFor(ids)
            SwipeAction.RATE -> sheet = Sheet.Rate(listOf(id), false)
            SwipeAction.IMPORTANT -> withUndo(ids, "Rated Important") { repo.rate(ids, Rating.IMPORTANT, "", emptyList(), multi = true) }
            SwipeAction.SPAM -> withUndo(ids, "Moved to spam") { repo.rate(ids, Rating.SPAM, "", emptyList(), multi = true) }
        }
    }

    fun snooze(ids: List<String>, at: Long) {
        if (at <= now) { say("Pick a time in the future"); return }
        sheet = null; selection = null
        if (screen is Screen.Reply && (screen as Screen.Reply).id in ids) back()
        withUndo(ids, "Snoozed until ${Snooze.describe(at, now)}") { repo.snooze(ids, at); c.jobs.scheduleTick() }
    }

    fun rate(ids: List<String>, multi: Boolean, rating: Rating?, category: String, labels: List<String>, alsoSender: Boolean, makeRule: Boolean, vip: Boolean?) =
        viewModelScope.launch {
            repo.rate(ids, rating, category, labels, multi, alsoSender, makeRule, vip)
            sheet = null; selection = null
            say(if (makeRule) "Saved and rule created" else "Saved — the app learns from this")
        }

    fun reply(id: String, r: ReplyRequest, sendAt: Long?) = viewModelScope.launch {
        when (val res = repo.reply(id, r, sendAt)) {
            SendResult.Sent -> {
                back()
                say(if (sendAt != null) "Scheduled for ${Snooze.describe(sendAt, now)}" else "Sent" + if (r.followUpDays > 0) " · follow-up reminder in ${r.followUpDays} d" else "")
                if (sendAt != null) c.jobs.scheduleTick()
            }
            is SendResult.Failed -> say(if (res.retryable) "Couldn't send now — it will retry automatically" else res.reason)
        }
    }

    fun saveDraft(id: String, text: String) = viewModelScope.launch { repo.saveDraft(id, text) }

    fun rsvp(id: String, r: RsvpResponse) = viewModelScope.launch {
        when (val res = repo.rsvp(id, r)) {
            SendResult.Sent -> say("${r.label} — the organizer was told")
            is SendResult.Failed -> say(res.reason)
        }
    }

    fun openSourceApp(m: Message) = c.notifications.openApp(m)
    fun canReplyByNotification(m: Message) = c.notifications.canReply(m)

    // ---------------- selection ----------------

    fun toggleSelection() { selection = if (selection == null) emptySet() else null }
    fun selectAll(ids: List<String>) { selection = (selection ?: emptySet()) + ids }
    fun bulk(action: String) {
        val picked = selection ?: return
        if (picked.isEmpty()) { say("Tap messages to select them first"); return }
        val ids = picked.flatMap { actionIds(it) }.distinct()
        when (action) {
            "done" -> { markDone(ids); selection = null }
            "unread" -> { markUnread(ids); selection = null }
            "snooze" -> sheet = Sheet.SnoozeFor(ids)
            "rate" -> sheet = Sheet.Rate(ids, true)
        }
    }

    // ---------------- sections & filters ----------------

    private fun user(f: (UserData) -> UserData) = viewModelScope.launch { c.store.updateUser(f) }
    fun settings(f: (Settings) -> Settings) = viewModelScope.launch {
        c.store.update(f)
        val s = c.store.current()
        c.jobs.scheduleDigest(s.digestHour, s.digestOn)
    }

    private fun section(id: String, f: (SectionDto) -> SectionDto) = user { u -> u.copy(sections = u.sections.map { if (it.id == id) f(it) else it }) }

    fun setSort(id: String, sort: SortBy) = section(id) { it.copy(sort = sort.key) }
    fun cycleSort(id: String) = section(id) { it.copy(sort = SortBy.of(it.sort).next().key) }
    fun toggleCollapse(id: String) { maximized = null; maximizedFrom = null; section(id) { it.copy(collapsed = !it.collapsed) } }
    fun setWeights(w: Map<String, Float>, collapse: Set<String>) = user { u ->
        u.copy(sections = u.sections.map { s -> s.copy(weight = w[s.id] ?: s.weight, collapsed = if (s.id in collapse) true else if (s.id in w) false else s.collapsed) })
    }
    fun toggleMaximize(id: String) {
        val restore = maximizedFrom
        if (maximized == id && restore != null) {
            user { u -> u.copy(sections = u.sections.map { s -> s.copy(collapsed = restore.firstOrNull { it.first == s.id }?.second ?: s.collapsed) }) }
            maximized = null; maximizedFrom = null
        } else {
            maximizedFrom = state.value.user.sections.map { it.id to it.collapsed }
            maximized = id
            user { u -> u.copy(sections = u.sections.map { it.copy(collapsed = it.id != id) }) }
        }
    }
    fun renameSection(id: String, title: String) = section(id) { it.copy(title = title) }
    fun moveSection(i: Int, delta: Int) = user { u ->
        val l = u.sections.toMutableList(); val j = i + delta
        if (j in l.indices) { val t = l[i]; l[i] = l[j]; l[j] = t }
        u.copy(sections = l)
    }
    fun removeSection(id: String) = user { u -> u.copy(sections = u.sections.filterNot { it.id == id }) }
    fun addSection(type: SectionType, title: String = "", filter: Filter = Filter()) {
        val id = if (type == SectionType.CUSTOM) Repository.newId() else type.key
        val sort = if (type == SectionType.UNREAD || type == SectionType.CUSTOM) "importance" else "date"
        user { u -> u.copy(sections = u.sections + SectionDto(id, type.key, title, if (type == SectionType.UNREAD) 3f else 2f, false, sort, FilterDto.from(filter))) }
        sheet = null
        say("Section added to your home screen")
    }
    fun resetLayout() = user { it.copy(sections = UserData.defaultSections()) }

    fun setFilter(sectionId: String?, f: Filter) {
        if (sectionId == null) user { it.copy(globalFilter = FilterDto.from(f)) } else section(sectionId) { it.copy(filter = FilterDto.from(f)) }
    }
    fun toggleAppFilter(appId: String) {
        val g = state.value.user.globalFilter.toDomain()
        setFilter(null, g.copy(apps = if (appId in g.apps) g.apps - appId else g.apps + appId))
    }
    fun rememberSearch(q: String) { if (q.isNotBlank()) user { u -> u.copy(recentSearches = (listOf(q.trim()) + u.recentSearches.filter { it != q.trim() }).take(6)) } }

    // ---------------- people, rules, learning ----------------

    fun toggleVip(name: String) = viewModelScope.launch { repo.toggleVip(name) }
    fun link(other: String, contact: String) = viewModelScope.launch { repo.link(other, contact); say("$other linked to $contact") }
    fun unlink(contact: String) = viewModelScope.launch { repo.unlinkAll(contact) }
    fun addRule(r: Rule) = viewModelScope.launch { repo.addRule(r); say("Rule saved") }
    fun quickRule(name: String, rating: Rating) = addRule(Rule(Repository.newId(), RuleField.FROM, name, rating))
    fun deleteRule(id: String) = viewModelScope.launch { repo.deleteRule(id) }
    fun setRuleEnabled(id: String, on: Boolean) = viewModelScope.launch { repo.setRuleEnabled(id, on) }
    fun forget(key: String) = viewModelScope.launch { repo.forgetSignal(key) }
    fun resetLearning() = viewModelScope.launch { repo.resetLearning(); say("Learning reset") }
    fun learned() = repo.learnedSnapshot()
    fun addCategory(v: String) = user { u -> if (v.isBlank() || v in u.categories) u else u.copy(categories = u.categories + v.trim()) }
    fun removeCategory(v: String) = user { u -> u.copy(categories = u.categories - v) }
    fun addLabel(v: String) = user { u -> if (v.isBlank() || v in u.labels) u else u.copy(labels = u.labels + v.trim()) }
    fun removeLabel(v: String) = user { u -> u.copy(labels = u.labels - v) }

    fun followUpSent(id: String) = viewModelScope.launch { repo.followUpSent(id, state.value.settings.followUpDays); sheet = null; say("Follow-up reminder reset") }
    fun setSentState(id: String, s: SentState) = viewModelScope.launch { repo.setSentState(id, s); sheet = null }

    // ---------------- design ----------------

    fun pickTheme(t: ThemeId) {
        settings { it.copy(theme = t, mode = if (t.nativeDark) Mode.DARK else Mode.LIGHT) }
        stack = listOf(Screen.Home)
        say("${t.label} view — change it anytime in Settings")
    }

    // ---------------- accounts ----------------

    fun signInIntent(p: Provider): Intent? {
        val ok = if (p == Provider.GOOGLE) c.auth.isGoogleConfigured else c.auth.isMicrosoftConfigured
        if (!ok) { say("Add your ${if (p == Provider.GOOGLE) "Google" else "Microsoft"} client ID first — see docs/SETUP.md"); return null }
        return c.auth.signInIntent(p)
    }
    fun completeSignIn(p: Provider, data: Intent?) = viewModelScope.launch {
        if (data == null) { say("Sign-in cancelled"); return@launch }
        c.auth.completeSignIn(p, data)
            .onSuccess { say("Connected ${it.first().address} — syncing…"); c.jobs.syncNow() }
            .onFailure { say("Sign-in failed: ${it.message}") }
    }
    fun signOut(a: AccountEntity) = viewModelScope.launch { c.auth.signOut(a); say("${a.address} removed") }
    fun syncNow() { c.jobs.syncNow(); say("Checking for new messages…") }

    fun exportSettings(onReady: (String) -> Unit) = viewModelScope.launch { onReady(c.store.exportJson()) }

    // ---------------- adding apps by name ----------------

    /** Apps with a launcher icon on this phone (loaded once, off the main thread). */
    var installed by mutableStateOf<List<InstalledApp>?>(null); private set

    fun loadInstalled() {
        if (installed != null) return
        viewModelScope.launch {
            installed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(launcher, 0)
                    .filter { it.activityInfo.packageName != getApplication<Application>().packageName }
                    .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName, runCatching { it.loadIcon(pm) }.getOrNull()) }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }
        }
    }

    /** Starts reading an installed app that isn't in the built-in list, as the chosen kind. */
    fun addCustomApp(app: InstalledApp, kind: com.oneinbox.app.domain.Kind) {
        user { u ->
            if (u.customApps.any { it.packageName == app.packageName }) u
            else u.copy(customApps = u.customApps + com.oneinbox.app.data.CustomAppDto("c_" + app.packageName, app.label, app.packageName, kind.name))
        }
        settings { it.copy(mutedApps = it.mutedApps - ("c_" + app.packageName)) }
        say("${app.label} added — new messages arrive from its notifications")
    }

    fun removeCustomApp(id: String) = user { u -> u.copy(customApps = u.customApps.filterNot { it.id == id }) }

    /** Reads a built-in app from its notifications (removes it from the muted list). */
    fun useNotifications(appId: String) {
        settings { it.copy(mutedApps = it.mutedApps - appId) }
        say("${com.oneinbox.app.domain.Apps.get(appId).name} is read from its notifications")
    }

    // ---------------- email accounts (address + password) ----------------

    var emailBusy by mutableStateOf(false); private set
    var emailError by mutableStateOf<String?>(null)

    /** Tests the login, then saves the account with its password encrypted on the phone. */
    fun connectEmail(email: String, user: String, password: String, appId: String, servers: com.oneinbox.app.sync.MailServers) {
        if (email.isBlank() || !email.contains('@') || password.isBlank()) { emailError = "Enter the email address and password"; return }
        emailBusy = true; emailError = null
        viewModelScope.launch {
            c.imap.test(servers, user.ifBlank { email }, password)
                .onSuccess {
                    c.imap.save(email.trim(), user.ifBlank { email }.trim(), password, appId, servers)
                    emailBusy = false
                    stack = stack.filterNot { it is Screen.EmailAccount || it is Screen.AddApp }.ifEmpty { listOf(Screen.Home) }
                    say("$email connected — getting your messages…")
                    c.jobs.syncNow()
                }
                .onFailure { emailBusy = false; emailError = it.message ?: "Couldn't connect" }
        }
    }

    suspend fun lookupServers(email: String) = com.oneinbox.app.sync.AutoConfig.lookup(email)
}
