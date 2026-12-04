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
        AppInfo("slack", "Slack", "S", 0xFF611F69, Kind.TEAM, listOf("com.Slack"), Source.SLACK),
        AppInfo("whatsapp", "WhatsApp", "W", 0xFF128C7E, Kind.CHAT, listOf("com.whatsapp", "com.whatsapp.w4b")),
        AppInfo("viber", "Viber", "V", 0xFF7360F2, Kind.CHAT, listOf("com.viber.voip")),
        AppInfo("skype", "Skype", "K", 0xFF0078D4, Kind.CHAT, listOf("com.skype.raider", "com.skype.m2")),
        AppInfo("jira", "Jira", "J", 0xFF0052CC, Kind.ISSUE, listOf("com.atlassian.android.jira.core"), Source.JIRA),
        AppInfo("confluence", "Confluence", "C", 0xFF1868DB, Kind.WIKI, listOf("com.atlassian.android.confluence.core"), Source.CONFLUENCE),
        AppInfo("zoho", "Zoho CRM", "Z", 0xFFC8202F, Kind.CRM, listOf("com.zoho.crm"), Source.ZOHO),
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
        // Email providers that connect with address + password (IMAP), plus their own apps' notifications.
        AppInfo("yahoo", "Yahoo Mail", "Y", 0xFF6001D2, Kind.EMAIL, listOf("com.yahoo.mobile.client.android.mail"), Source.IMAP),
        AppInfo("icloud", "iCloud Mail", "iC", 0xFF3B82F6, Kind.EMAIL, emptyList(), Source.IMAP),
        AppInfo("gmx", "GMX Mail", "GX", 0xFF1C449B, Kind.EMAIL, listOf("de.gmx.mobile.android.mail"), Source.IMAP),
        AppInfo("aol", "AOL Mail", "Ao", 0xFF39394D, Kind.EMAIL, listOf("com.aol.mobile.aolapp"), Source.IMAP),
        AppInfo("zohomail", "Zoho Mail", "ZM", 0xFFE42527, Kind.EMAIL, listOf("com.zoho.mail"), Source.IMAP),
        AppInfo("fastmail", "Fastmail", "F", 0xFF0067B9, Kind.EMAIL, listOf("com.fastmail.app"), Source.IMAP),
        AppInfo("yandex", "Yandex Mail", "Ya", 0xFFFC3F1D, Kind.EMAIL, listOf("ru.yandex.mail"), Source.IMAP),
        AppInfo("imap", "Other email (IMAP)", "@", 0xFF475569, Kind.EMAIL, listOf("com.samsung.android.email.provider", "me.bluemail.mail", "com.readdle.spark"), Source.IMAP),
        // More apps read from notifications (also found by searching installed apps).
        AppInfo("instagram", "Instagram", "Ig", 0xFFC13584, Kind.CHAT, listOf("com.instagram.android")),
        AppInfo("facebook", "Facebook", "Fb", 0xFF1877F2, Kind.CHAT, listOf("com.facebook.katana")),
        AppInfo("x", "X (Twitter)", "X", 0xFF111111, Kind.CHAT, listOf("com.twitter.android")),
        AppInfo("wechat", "WeChat", "Wc", 0xFF07C160, Kind.CHAT, listOf("com.tencent.mm")),
        AppInfo("line", "LINE", "L", 0xFF06C755, Kind.CHAT, listOf("jp.naver.line.android")),
        AppInfo("threema", "Threema", "Th", 0xFF05A63F, Kind.CHAT, listOf("ch.threema.app")),
        AppInfo("element", "Element", "E", 0xFF0DBD8B, Kind.TEAM, listOf("im.vector.app")),
        AppInfo("mattermost", "Mattermost", "Mm", 0xFF1E325C, Kind.TEAM, listOf("com.mattermost.rn")),
        AppInfo("webex", "Webex", "Wx", 0xFF0B5CFF, Kind.TEAM, listOf("com.cisco.wx2.android")),
        AppInfo("zoom", "Zoom", "Zm", 0xFF0B5CFF, Kind.TEAM, listOf("us.zoom.videomeetings")),
        AppInfo("monday", "monday.com", "Mo", 0xFFFF3D57, Kind.ISSUE, listOf("com.monday.monday")),
        AppInfo("clickup", "ClickUp", "Cu", 0xFF7B68EE, Kind.ISSUE, listOf("co.clickup.app")),
        AppInfo("pipedrive", "Pipedrive", "Pd", 0xFF017737, Kind.CRM, listOf("com.pipedrive")),
    )

    /**
     * The full (non-notification) way to connect an app, if it has one:
     * "google", "microsoft", "imap" (address + password), "atlassian", "slack", "zoho".
     */
    fun fullConnection(appId: String): String? = when (get(appId).api) {
        Source.GMAIL -> "google"
        Source.OUTLOOK, Source.TEAMS -> "microsoft"
        Source.IMAP -> "imap"
        Source.JIRA, Source.CONFLUENCE -> "atlassian"
        Source.SLACK -> "slack"
        Source.ZOHO -> "zoho"
        else -> null
    }

    // Apps the user added by searching their phone (kept in UserData, registered at start-up).
    private val custom = java.util.concurrent.ConcurrentHashMap<String, AppInfo>()
    private val customByPackage = java.util.concurrent.ConcurrentHashMap<String, AppInfo>()

    fun setCustom(list: List<AppInfo>) {
        custom.clear(); customByPackage.clear()
        list.forEach { a -> custom[a.id] = a; a.packages.forEach { customByPackage[it] = a } }
    }

    /** Built-in apps plus the ones the user added. */
    val catalog: List<AppInfo> get() = all + custom.values

    /** A colour for an app the user added, stable for its name. */
    fun colorFor(name: String): Long {
        val palette = listOf(0xFF0F766E, 0xFF7C3AED, 0xFFC2410C, 0xFF2563EB, 0xFFBE185D, 0xFF15803D, 0xFF9333EA, 0xFF0369A1)
        return palette[Math.floorMod(name.hashCode(), palette.size)]
    }

    /**
     * Search score for typing an app's name: 100 exact, 80 name starts with it, 60 a word starts with it,
     * 40 contains it, 20 letters in order (e.g. "wapp" → WhatsApp); 0 = no match.
     */
    fun score(name: String, query: String, packageName: String = ""): Int {
        val n = name.lowercase().trim(); val q = query.lowercase().trim()
        if (q.isEmpty()) return 1
        return when {
            n == q -> 100
            n.startsWith(q) -> 80
            n.split(' ', '-', '.', '(').any { it.startsWith(q) } -> 60
            n.contains(q) -> 40
            packageName.lowercase().contains(q) -> 30
            q.length >= 3 && isSubsequence(q, n) -> 20
            else -> 0
        }
    }

    private fun isSubsequence(q: String, s: String): Boolean {
        var i = 0
        for (c in s) if (i < q.length && c == q[i]) i++
        return i == q.length
    }
    private val byId = all.associateBy { it.id }
    private val byPackage = all.flatMap { a -> a.packages.map { it to a } }.toMap()

    fun get(id: String): AppInfo = byId[id] ?: custom[id] ?: AppInfo(id, id.replaceFirstChar { it.uppercase() }, id.take(1).uppercase(), 0xFF475569, Kind.CHAT, emptyList())
    fun forPackage(pkg: String): AppInfo? = byPackage[pkg] ?: customByPackage[pkg]
    val packages: Set<String> get() = byPackage.keys + customByPackage.keys
}
