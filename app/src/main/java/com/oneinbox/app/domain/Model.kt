package com.oneinbox.app.domain

/** What kind of reply screen and options a source gets. */
enum class Kind { EMAIL, TEAM, CHAT, ISSUE, WIKI, CRM }

/**
 * How a message reached One Inbox. GMAIL/OUTLOOK/TEAMS = provider sign-in; IMAP = email address + password
 * (or app password) entered in One Inbox; NOTIFICATION = read from Android notifications.
 */
enum class Source { NOTIFICATION, GMAIL, OUTLOOK, TEAMS, IMAP, JIRA, CONFLUENCE, SLACK, ZOHO }

enum class Rating(val key: String, val label: String, val order: Int) {
    IMPORTANT("important", "Important", 0),
    REGULAR("regular", "Regular", 1),
    NOT("not", "Not important", 3),
    SPAM("spam", "Spam", 4);

    companion object {
        const val UNRATED_ORDER = 2
        fun of(key: String?): Rating? = entries.firstOrNull { it.key == key }
    }
}

/** Unread messages are the ones waiting for a reply. */
enum class Status(val key: String) {
    WAITING("waiting"), READ("read"), REPLIED("replied");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: WAITING }
}

enum class RsvpResponse(val key: String, val label: String) {
    ACCEPT("accept", "Accepted"), TENTATIVE("tentative", "Maybe"), DECLINE("decline", "Declined");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

data class Message(
    val id: String,
    val appId: String,
    val account: String,
    val source: Source,
    val from: String,
    val subject: String,
    val body: String,
    val ts: Long,
    val fromAddress: String = "",
    val group: String = "",
    /** Provider IDs used to reply / mark read (Gmail message id, Graph message id, Teams chat id…). */
    val externalId: String = "",
    val threadId: String = "",
    val rating: Rating? = null,
    /** A message can be in several categories. */
    val categories: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    val status: Status = Status.WAITING,
    val attachment: String = "",
    val mention: Boolean = false,
    /** Human-readable meeting time/place when the message is an invitation. */
    val invite: String = "",
    val inviteResponse: RsvpResponse? = null,
    val snoozeUntil: Long? = null,
    /** Came back from snooze and hasn't been opened yet. */
    val back: Boolean = false,
    /** Android notification key, used to reply through the notification while it still exists. */
    val notificationKey: String = "",
    val draft: String = "",
) {
    fun isSnoozed(now: Long) = snoozeUntil != null && snoozeUntil > now
}

enum class RuleField(val key: String, val label: String) {
    FROM("from", "From"), APP("app", "App"), GROUP("group", "Group"), SUBJECT("subject", "Subject has");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: FROM }
}

data class Rule(
    val id: String,
    val field: RuleField,
    val value: String,
    val rating: Rating? = null,
    val category: String = "",
    val label: String = "",
    val vip: Boolean = false,
    val enabled: Boolean = true,
)

enum class SentState { OPEN, ANSWERED, STOPPED }

/** A message the user sent that is still waiting for someone else's answer. */
data class SentItem(
    val id: String,
    val appId: String,
    val account: String,
    val to: String,
    val subject: String,
    val ts: Long,
    val due: Long,
    val state: SentState = SentState.OPEN,
    val nudges: Int = 0,
    /** Message id we replied to, so a follow-up can go to the same thread. */
    val replyToId: String = "",
)

enum class SectionType(val key: String) {
    UNREAD("unread"), RECENT("all"), BODY("body"), OTHERS("others"), SNOOZED("snoozed"), CUSTOM("custom");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: CUSTOM }
}

enum class SortBy(val key: String, val label: String) {
    IMPORTANCE("importance", "Importance"), APP("app", "Source app"), DATE("date", "Date & time");
    fun next() = entries[(ordinal + 1) % entries.size]
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DATE }
}

data class Section(
    val id: String,
    val type: SectionType,
    val title: String = "",
    val weight: Float = 2f,
    val collapsed: Boolean = false,
    val sort: SortBy = SortBy.DATE,
    val filter: Filter = Filter(),
)
