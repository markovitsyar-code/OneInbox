package com.oneinbox.app.domain

/**
 * Every app One Inbox knows about.
 * [packages] are Android package names whose notifications are read.
 * [api] is the full connection that replaces notification reading when the user signs in.
 */
data class AppInfo(
    val id: String,
    val name: String,
    val letter: String,
    val color: Long,
    val kind: Kind,
    val packages: List<String>,
    val api: Source? = null,
)

object Apps {
    val all: List<AppInfo> = listOf(
        AppInfo("outlook", "Outlook", "O", 0xFF0F6CBD, Kind.EMAIL, listOf("com.microsoft.office.outlook"), Source.OUTLOOK),
        AppInfo("gmail", "Gmail", "G", 0xFFC5221F, Kind.EMAIL, listOf("com.google.android.gm"), Source.GMAIL),
        AppInfo("teams", "Teams", "T", 0xFF5B5FC7, Kind.TEAM, listOf("com.microsoft.teams"), Source.TEAMS),
        AppInfo("slack", "Slack", "S", 0xFF611F69, Kind.TEAM, listOf("com.Slack")),
        AppInfo("whatsapp", "WhatsApp", "W", 0xFF128C7E, Kind.CHAT, listOf("com.whatsapp", "com.whatsapp.w4b")),
        AppInfo("viber", "Viber", "V", 0xFF7360F2, Kind.CHAT, listOf("com.viber.voip")),
        AppInfo("skype", "Skype", "K", 0xFF0078D4, Kind.CHAT, listOf("com.skype.raider", "com.skype.m2")),
        AppInfo("jira", "Jira", "J", 0xFF0052CC, Kind.ISSUE, listOf("com.atlassian.android.jira.core")),
        AppInfo("confluence", "Confluence", "C", 0xFF1868DB, Kind.WIKI, listOf("com.atlassian.android.confluence.core")),
        AppInfo("zoho", "Zoho CRM", "Z", 0xFFC8202F, Kind.CRM, listOf("com.zoho.crm")),
        AppInfo("telegram", "Telegram", "Tg", 0xFF1C7FC7, Kind.CHAT, listOf("org.telegram.messenger", "org.telegram.messenger.web")),
        AppInfo("signal", "Signal", "Si", 0xFF3A76F0, Kind.CHAT, listOf("org.thoughtcrime.securesms")),
        AppInfo("messenger", "Messenger", "M", 0xFF0866FF, Kind.CHAT, listOf("com.facebook.orca")),
        AppInfo("sms", "SMS / RCS", "Sm", 0xFF15803D, Kind.CHAT, listOf("com.google.android.apps.messaging", "com.samsung.android.messaging")),
        AppInfo("linkedin", "LinkedIn", "in", 0xFF0A66C2, Kind.CHAT, listOf("com.linkedin.android")),
        AppInfo("gchat", "Google Chat", "GC", 0xFF1E8E3E, Kind.TEAM, listOf("com.google.android.apps.dynamite")),
        AppInfo("discord", "Discord", "D", 0xFF5865F2, Kind.TEAM, listOf("com.discord")),
        AppInfo("github", "GitHub", "GH", 0xFF24292F, Kind.ISSUE, listOf("com.github.android")),
        AppInfo("asana", "Asana", "A", 0xFFC92C5E, Kind.ISSUE, listOf("com.asana.app")),
        AppInfo("trello", "Trello", "Tr", 0xFF0C66E4, Kind.ISSUE, listOf("com.trello")),
        AppInfo("notion", "Notion", "N", 0xFF191919, Kind.WIKI, listOf("notion.id")),
        AppInfo("salesforce", "Salesforce", "SF", 0xFF0B5CAB, Kind.CRM, listOf("com.salesforce.chatter")),
        AppInfo("hubspot", "HubSpot", "H", 0xFFC2410C, Kind.CRM, listOf("com.hubspot.android")),
        AppInfo("zendesk", "Zendesk", "ZD", 0xFF03363D, Kind.CRM, listOf("com.zendesk.android")),
    )
    private val byId = all.associateBy { it.id }
    private val byPackage = all.flatMap { a -> a.packages.map { it to a } }.toMap()

    fun get(id: String): AppInfo = byId[id] ?: AppInfo(id, id.replaceFirstChar { it.uppercase() }, id.take(1).uppercase(), 0xFF475569, Kind.CHAT, emptyList())
    fun forPackage(pkg: String): AppInfo? = byPackage[pkg]
    val packages: Set<String> get() = byPackage.keys
}
