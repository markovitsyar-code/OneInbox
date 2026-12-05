package com.oneinbox.app.domain

enum class DateRange(val key: String, val label: String) {
    TODAY("today", "Today"), DAYS_7("7", "Last 7 days"), DAYS_30("30", "Last 30 days");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

enum class StatusFilter(val key: String, val label: String) {
    UNREAD("waiting", "Unread"), READ("read", "Read"), REPLIED("replied", "Replied"), SNOOZED("snoozed", "Snoozed");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

enum class ConvFilter(val key: String, val label: String) {
    DIRECT("direct", "Direct only"), GROUP("group", "Groups only");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/**
 * Any combination of search fields. Different fields combine with AND; several values in one field mean OR.
 * [ratings] may contain "none" for unrated messages.
 */
data class Filter(
    val q: String = "",
    val apps: Set<String> = emptySet(),
    val ratings: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val labels: Set<String> = emptySet(),
    val groups: Set<String> = emptySet(),
    val senders: Set<String> = emptySet(),
    val subject: String = "",
    val date: DateRange? = null,
    val status: StatusFilter? = null,
    val conv: ConvFilter? = null,
    val attachment: Boolean = false,
    val mention: Boolean = false,
    val autoRated: Boolean = false,
    val vip: Boolean = false,
    /** False: rating, category and label filters look only at what the user set, not at automatic ones (rules, learning). */
    val includeAuto: Boolean = true,
) {
    val isEmpty get() = chips().isEmpty()

    /** Removable chips describing the filter: (field key, value, label). */
    fun chips(): List<Triple<String, String, String>> = buildList {
        if (q.isNotBlank()) add(Triple("q", "", "“$q”"))
        apps.forEach { add(Triple("apps", it, Apps.get(it).name)) }
        ratings.forEach { add(Triple("ratings", it, Rating.of(it)?.label ?: "Not rated")) }
        categories.forEach { add(Triple("categories", it, it)) }
        labels.forEach { add(Triple("labels", it, "#$it")) }
        groups.forEach { add(Triple("groups", it, it)) }
        senders.forEach { add(Triple("senders", it, it)) }
        if (subject.isNotBlank()) add(Triple("subject", "", "Subject: $subject"))
        date?.let { add(Triple("date", "", it.label)) }
        status?.let { add(Triple("status", "", it.label)) }
        conv?.let { add(Triple("conv", "", it.label)) }
        if (attachment) add(Triple("attachment", "", "Has attachment"))
        if (mention) add(Triple("mention", "", "Mentions me"))
        if (autoRated) add(Triple("autoRated", "", "Auto-rated"))
        if (vip) add(Triple("vip", "", "VIP senders"))
        if (!includeAuto) add(Triple("includeAuto", "", "Only my own ratings & labels"))
    }

    fun without(field: String, value: String): Filter = when (field) {
        "q" -> copy(q = "")
        "apps" -> copy(apps = apps - value)
        "ratings" -> copy(ratings = ratings - value)
        "categories" -> copy(categories = categories - value)
        "labels" -> copy(labels = labels - value)
        "groups" -> copy(groups = groups - value)
        "senders" -> copy(senders = senders - value)
        "subject" -> copy(subject = "")
        "date" -> copy(date = null)
        "status" -> copy(status = null)
        "conv" -> copy(conv = null)
        "attachment" -> copy(attachment = false)
        "mention" -> copy(mention = false)
        "autoRated" -> copy(autoRated = false)
        "vip" -> copy(vip = false)
        "includeAuto" -> copy(includeAuto = true)
        else -> this
    }

    fun matches(m: Message, brain: Brain, now: Long): Boolean {
        val r = if (includeAuto) brain.rating(m) else m.rating
        val cats = if (includeAuto) brain.categories(m) else m.categories
        val labs = if (includeAuto) brain.labels(m) else m.labels
        if (apps.isNotEmpty() && m.appId !in apps) return false
        if (ratings.isNotEmpty() && (r?.key ?: "none") !in ratings) return false
        if (categories.isNotEmpty() && cats.none { it in categories }) return false
        if (labels.isNotEmpty() && labs.none { it in labels }) return false
        if (groups.isNotEmpty() && m.group !in groups) return false
        if (senders.isNotEmpty() && brain.canon(m.from) !in senders) return false
        if (subject.isNotBlank() && !m.subject.contains(subject, ignoreCase = true)) return false
        date?.let {
            val limit = when (it) { DateRange.TODAY -> startOfDay(now); DateRange.DAYS_7 -> now - 7 * DAY; DateRange.DAYS_30 -> now - 30 * DAY }
            if (m.ts < limit) return false
        }
        when (status) {
            StatusFilter.UNREAD -> if (m.status != Status.WAITING) return false
            StatusFilter.READ -> if (m.status == Status.WAITING) return false
            StatusFilter.REPLIED -> if (m.status != Status.REPLIED) return false
            StatusFilter.SNOOZED -> if (!m.isSnoozed(now)) return false
            null -> {}
        }
        if (conv == ConvFilter.DIRECT && m.group.isNotBlank()) return false
        if (conv == ConvFilter.GROUP && m.group.isBlank()) return false
        if (attachment && m.attachment.isBlank()) return false
        if (mention && !m.mention) return false
        if (autoRated && brain.ratingSource(m) != RatingSource.AUTO) return false
        if (vip && !brain.isVip(m)) return false
        if (q.isNotBlank() && !QueryParser.parse(q).matches(m, brain)) return false
        return true
    }

    companion object {
        const val DAY = 86_400_000L
        fun startOfDay(now: Long): Long {
            val z = java.time.ZoneId.systemDefault()
            return java.time.Instant.ofEpochMilli(now).atZone(z).toLocalDate().atStartOfDay(z).toInstant().toEpochMilli()
        }
    }
}

/**
 * Free-text search with optional field prefixes, e.g. `from:dana label:contracts invoice`.
 * Supported keys: from, app, label, cat/category, rate/rating, group, subject, is (unread|read|replied), has (attachment).
 */
object QueryParser {
    data class Parsed(val words: List<String>, val keys: List<Pair<String, String>>) {
        fun matches(m: Message, brain: Brain): Boolean {
            val hay = listOf(
                m.from, brain.canon(m.from), m.fromAddress, m.group, m.subject, m.body,
                Apps.get(m.appId).name,
            ).plus(brain.categories(m)).plus(brain.labels(m)).joinToString(" ").lowercase()
            if (!words.all { hay.contains(it) }) return false
            val r = brain.rating(m)
            return keys.all { (k, v) ->
                when (k) {
                    "from" -> (brain.canon(m.from) + " " + m.from + " " + m.fromAddress).lowercase().contains(v)
                    "app" -> Apps.get(m.appId).name.lowercase().contains(v) || m.appId.contains(v)
                    "label" -> brain.labels(m).any { it.lowercase().contains(v) }
                    "cat", "category" -> brain.categories(m).any { it.lowercase().contains(v) }
                    "rate", "rating" -> (r?.label ?: "none").lowercase().startsWith(v)
                    "group" -> m.group.lowercase().contains(v)
                    "subject" -> m.subject.lowercase().contains(v)
                    "is" -> when (v) {
                        "unread", "waiting" -> m.status == Status.WAITING
                        "read" -> m.status != Status.WAITING
                        else -> m.status.key == v
                    }
                    "has" -> m.attachment.isNotBlank()
                    else -> true
                }
            }
        }
    }

    private val TOKEN = Regex("""\w+:"[^"]+"|\S+""")
    private val KEYED = Regex("""^(from|app|label|cat|category|rate|rating|group|subject|is|has):"?(.+?)"?$""", RegexOption.IGNORE_CASE)

    fun parse(q: String): Parsed {
        val words = mutableListOf<String>()
        val keys = mutableListOf<Pair<String, String>>()
        TOKEN.findAll(q).forEach { t ->
            val m = KEYED.matchEntire(t.value)
            if (m != null) keys += m.groupValues[1].lowercase() to m.groupValues[2].lowercase()
            else words += t.value.lowercase()
        }
        return Parsed(words, keys)
    }
}
