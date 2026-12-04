package com.oneinbox.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.oneinbox.app.domain.ConvFilter
import com.oneinbox.app.domain.DateRange
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Section
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.StatusFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ThemeId(val label: String, val description: String) {
    MIDNIGHT("Midnight", "Dark, dense, app bar"),
    CLARITY("Clarity", "Light cards, clean"),
    LANES("Priority Lanes", "Grouped by rating"),
    MONO("Mono", "Bold, editorial"),
    CONVERSATIONS("Conversations", "Chat-style, soft");

    /** Each design has a natural mode; picking a design switches to it. */
    val nativeDark get() = this == MIDNIGHT
}

enum class Mode { LIGHT, DARK, SYSTEM }
enum class SwipeAction(val label: String) { DONE("Mark done"), SNOOZE("Snooze"), IMPORTANT("Rate important"), RATE("Open rate & label"), SPAM("Mark as spam"), UNREAD("Mark unread") }
enum class NotifyLevel(val label: String) { ALL("All new messages"), IMPORTANT("Important and VIP only"), NONE("Nothing") }

@Serializable
data class Settings(
    val theme: ThemeId = ThemeId.MIDNIGHT,
    val mode: Mode = Mode.DARK,
    val textScale: Float = 1f,
    val compact: Boolean = false,
    val rtl: Boolean = false,
    val appBar: Boolean = true,
    val groupByRating: Boolean = false,
    val groupConversations: Boolean = true,
    val hideSpam: Boolean = true,
    /** Opening a message doesn't mark it read; replying or "done" does. */
    val keepUnreadUntilReply: Boolean = true,
    val tapPreviews: Boolean = false,
    val recentDays: Int = 7,
    val suggest: Boolean = true,
    /** Auto-rate new messages from what the app has learned. On by default. */
    val autoRate: Boolean = true,
    val confidence: String = "balanced",
    val notify: NotifyLevel = NotifyLevel.IMPORTANT,
    val quietHours: Boolean = true,
    val quietStart: Int = 22,
    val quietEnd: Int = 7,
    val digestHour: Int = 18,
    val digestOn: Boolean = true,
    val badgeImportantOnly: Boolean = false,
    val widgetImportantOnly: Boolean = false,
    val signature: String = "Best regards",
    val swipeRight: SwipeAction = SwipeAction.DONE,
    val swipeLeft: SwipeAction = SwipeAction.SNOOZE,
    /** 0 = off. */
    val followUpDays: Int = 3,
    val appLock: Boolean = false,
    /** App lock: how long One Inbox may be in the background before it locks again. */
    val lockAfterSeconds: Int = 30,
    /** Hide Android's Back / Home / Recents bar while One Inbox is open. */
    val fullScreen: Boolean = true,
    val hidePreviews: Boolean = false,
    /** Apps whose notifications should NOT be read (paused, still in the connected list). */
    val mutedApps: Set<String> = emptySet(),
    /** Apps the user connected to be read from their notifications (built-in app IDs; added apps are always connected). */
    val connectedApps: Set<String> = emptySet(),
    /** False until the connected list was first filled in (from the apps this phone has). */
    val appsChosen: Boolean = false,
    /** Also mark as read in the original app (uses the notification's own "Mark as read" button when it has one). */
    val markReadInSourceApp: Boolean = true,
    /** Names to detect @mentions in notification text. */
    val myNames: String = "",
    /** 7 = Sunday (Israel), 1 = Monday. ISO day number. */
    val weekStart: Int = 7,
    val onboarded: Boolean = false,
)

@Serializable
data class FilterDto(
    val q: String = "", val apps: Set<String> = emptySet(), val ratings: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(), val labels: Set<String> = emptySet(), val groups: Set<String> = emptySet(),
    val senders: Set<String> = emptySet(), val subject: String = "", val date: String? = null, val status: String? = null,
    val conv: String? = null, val attachment: Boolean = false, val mention: Boolean = false,
    val autoRated: Boolean = false, val vip: Boolean = false, val includeAuto: Boolean = true,
) {
    fun toDomain() = Filter(q, apps, ratings, categories, labels, groups, senders, subject, DateRange.of(date),
        StatusFilter.of(status), ConvFilter.of(conv), attachment, mention, autoRated, vip, includeAuto)
    companion object {
        fun from(f: Filter) = FilterDto(f.q, f.apps, f.ratings, f.categories, f.labels, f.groups, f.senders, f.subject,
            f.date?.key, f.status?.key, f.conv?.key, f.attachment, f.mention, f.autoRated, f.vip, f.includeAuto)
    }
}

@Serializable
data class SectionDto(
    val id: String, val type: String, val title: String = "", val weight: Float = 2f,
    val collapsed: Boolean = false, val sort: String = "date", val filter: FilterDto = FilterDto(),
) {
    fun toDomain() = Section(id, SectionType.of(type), title, weight, collapsed, SortBy.of(sort), filter.toDomain())
    companion object {
        fun from(s: Section) = SectionDto(s.id, s.type.key, s.title, s.weight, s.collapsed, s.sort.key, FilterDto.from(s.filter))
    }
}

/** An app the user added by searching their phone; read from its notifications. */
@Serializable
data class CustomAppDto(val id: String, val name: String, val packageName: String, val kind: String) {
    fun toApp() = com.oneinbox.app.domain.AppInfo(
        id, name, name.filter { it.isLetterOrDigit() }.take(2).ifEmpty { "?" }.replaceFirstChar { it.uppercase() },
        com.oneinbox.app.domain.Apps.colorFor(name),
        runCatching { com.oneinbox.app.domain.Kind.valueOf(kind) }.getOrDefault(com.oneinbox.app.domain.Kind.CHAT),
        listOf(packageName),
    )
}

/** The user's own lists and layout. */
@Serializable
data class UserData(
    val sections: List<SectionDto> = defaultSections(),
    val vips: Set<String> = emptySet(),
    val aliases: Map<String, String> = emptyMap(),
    val categories: List<String> = listOf("Work", "Projects", "Sales", "Finance", "Admin", "Personal"),
    val labels: List<String> = listOf("Contracts", "Projects", "Partners", "Invoicing", "Family", "Travel", "Follow-up", "Waiting on others"),
    val globalFilter: FilterDto = FilterDto(),
    val recentSearches: List<String> = emptyList(),
    val customApps: List<CustomAppDto> = emptyList(),
) {
    companion object {
        fun defaultSections() = listOf(
            SectionDto("unread", "unread", weight = 3f, sort = "importance"),
            SectionDto("all", "all", weight = 2f, sort = "date"),
            SectionDto("others", "others", collapsed = true),
            SectionDto("body", "body", collapsed = true),
        )
    }
}

private val Context.store by preferencesDataStore("oneinbox")

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val kSettings = stringPreferencesKey("settings")
    private val kUser = stringPreferencesKey("user")

    val settings: Flow<Settings> = context.store.data.map { p ->
        p[kSettings]?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
    }
    val user: Flow<UserData> = context.store.data.map { p ->
        p[kUser]?.let { runCatching { json.decodeFromString<UserData>(it) }.getOrNull() } ?: UserData()
    }

    suspend fun current() = settings.first()
    suspend fun currentUser() = user.first()

    suspend fun update(f: (Settings) -> Settings) {
        context.store.edit { p ->
            val cur = p[kSettings]?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
            p[kSettings] = json.encodeToString(f(cur))
        }
    }

    suspend fun updateUser(f: (UserData) -> UserData) {
        context.store.edit { p ->
            val cur = p[kUser]?.let { runCatching { json.decodeFromString<UserData>(it) }.getOrNull() } ?: UserData()
            p[kUser] = json.encodeToString(f(cur))
        }
    }

    suspend fun exportJson(): String = json.encodeToString(mapOf("settings" to json.encodeToString(current()), "user" to json.encodeToString(currentUser())))
}
