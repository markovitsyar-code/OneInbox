package com.oneinbox.app.domain

enum class RatingSource { MANUAL, RULE, AUTO, NONE }

/** One row in a list: the newest/most important message of a conversation plus all of its message IDs. */
data class Row(val message: Message, val ids: List<String>) {
    val count get() = ids.size
}

/**
 * Pure decision logic over a snapshot of the user's data:
 * effective rating (own rating > rule > learning), VIPs, linked contacts, sorting, conversation grouping
 * and which messages belong to which home-screen section.
 */
class Brain(
    val rules: List<Rule> = emptyList(),
    val vips: Set<String> = emptySet(),
    /** Sender name → contact it was linked to (e.g. "Dana L." → "Dana Levi"). */
    val aliases: Map<String, String> = emptyMap(),
    val learner: Learner = Learner(),
    val autoRate: Boolean = true,
    val confidence: Learner.Confidence = Learner.Confidence.BALANCED,
    val groupConversations: Boolean = true,
    val hideSpam: Boolean = true,
) {
    data class RuleResult(val rating: Rating?, val category: String, val labels: List<String>, val vip: Boolean, val rule: Rule?)

    private val ruleCache = HashMap<String, RuleResult>()
    private val predictCache = HashMap<String, Rating?>()

    fun canon(name: String): String = aliases[name] ?: name

    fun ruleMatches(r: Rule, m: Message): Boolean {
        val v = r.value.trim().lowercase()
        if (!r.enabled || v.isEmpty()) return false
        return when (r.field) {
            RuleField.FROM -> canon(m.from).lowercase().contains(v) || m.fromAddress.lowercase().contains(v)
            RuleField.APP -> m.appId == r.value || Apps.get(m.appId).name.lowercase() == v
            RuleField.GROUP -> m.group.lowercase().contains(v)
            RuleField.SUBJECT -> m.subject.lowercase().contains(v)
        }
    }

    fun ruleFor(m: Message): RuleResult = ruleCache.getOrPut(m.id) {
        var rating: Rating? = null; var rule: Rule? = null; var cat = ""; var vip = false
        val labels = mutableListOf<String>()
        for (r in rules) {
            if (!ruleMatches(r, m)) continue
            if (r.rating != null && rating == null) { rating = r.rating; rule = r }
            if (r.category.isNotBlank() && cat.isEmpty()) cat = r.category
            if (r.label.isNotBlank() && r.label !in labels) labels += r.label
            if (r.vip) vip = true
        }
        RuleResult(rating, cat, labels, vip, rule)
    }

    private fun predicted(m: Message): Rating? {
        if (m.rating != null || !autoRate) return null
        return predictCache.getOrPut(m.id) { learner.predictRating(m, confidence, canon(m.from)) }
    }

    fun rating(m: Message): Rating? = m.rating ?: ruleFor(m).rating ?: predicted(m)
    fun ratingSource(m: Message): RatingSource = when {
        m.rating != null -> RatingSource.MANUAL
        ruleFor(m).rating != null -> RatingSource.RULE
        predicted(m) != null -> RatingSource.AUTO
        else -> RatingSource.NONE
    }
    fun categories(m: Message): List<String> = (m.categories + listOfNotNull(ruleFor(m).category.ifBlank { null })).distinct()
    fun labels(m: Message): List<String> = (m.labels + ruleFor(m).labels).distinct()
    fun isVip(m: Message): Boolean = canon(m.from) in vips || ruleFor(m).vip
    fun ratingOrder(m: Message): Int = rating(m)?.order ?: Rating.UNRATED_ORDER

    fun conversationKey(m: Message): String {
        if (m.invite.isNotBlank()) return "invite|${m.id}"
        val kind = Apps.get(m.appId).kind
        if (m.threadId.isNotBlank()) return "${m.appId}|t|${m.threadId}"
        return if (kind == Kind.CHAT || kind == Kind.TEAM) "${m.appId}|${m.group.ifBlank { canon(m.from) }}"
        else "${m.appId}|${m.subject.replace(Regex("^((re|fwd?|aw|wg):\\s*)+", RegexOption.IGNORE_CASE), "").lowercase()}"
    }

    fun sort(list: List<Message>, sort: SortBy): List<Message> = when (sort) {
        SortBy.DATE -> list.sortedByDescending { it.ts }
        SortBy.APP -> list.sortedWith(compareBy<Message> { Apps.get(it.appId).name }.thenByDescending { it.ts })
        SortBy.IMPORTANCE -> list.sortedWith(
            compareByDescending<Message> { it.back }
                .thenByDescending { isVip(it) }
                .thenBy { ratingOrder(it) }
                .thenByDescending { it.ts }
        )
    }

    /** Collapses messages of the same chat/channel/thread into one row, keeping the first (best-sorted) as the face. */
    fun group(sorted: List<Message>): List<Row> {
        if (!groupConversations) return sorted.map { Row(it, listOf(it.id)) }
        val rows = LinkedHashMap<String, MutableList<Message>>()
        sorted.forEach { rows.getOrPut(conversationKey(it)) { mutableListOf() } += it }
        return rows.values.map { ms -> Row(ms.first(), ms.map { it.id }) }
    }

    fun visible(all: List<Message>, now: Long) = all.filter { !it.isSnoozed(now) }

    fun sectionRows(all: List<Message>, section: Section, global: Filter, recentDays: Int, now: Long): List<Row> {
        var list = when (section.type) {
            SectionType.SNOOZED -> all.filter { it.isSnoozed(now) }
            SectionType.UNREAD -> visible(all, now).filter { it.status == Status.WAITING }
            SectionType.RECENT -> visible(all, now).filter { it.ts >= now - recentDays * Filter.DAY }
            else -> visible(all, now)
        }
        val wantsSpam = Rating.SPAM.key in section.filter.ratings || Rating.SPAM.key in global.ratings
        if (hideSpam && !wantsSpam) list = list.filter { rating(it) != Rating.SPAM }
        list = list.filter { global.matches(it, this, now) && section.filter.matches(it, this, now) }
        val sorted = sort(list, section.sort)
        return if (section.type == SectionType.SNOOZED) sorted.map { Row(it, listOf(it.id)) } else group(sorted)
    }

    fun waiting(all: List<Message>, now: Long) =
        visible(all, now).filter { it.status == Status.WAITING && rating(it) != Rating.SPAM }

    fun conversationOf(m: Message, all: List<Message>, now: Long): List<Message> {
        val k = conversationKey(m)
        return visible(all, now).filter { conversationKey(it) == k }.sortedBy { it.ts }
    }

    /** IDs an action on this row should apply to: every unread message of its conversation. */
    fun actionIds(id: String, all: List<Message>, now: Long): List<String> {
        val m = all.firstOrNull { it.id == id } ?: return emptyList()
        if (!groupConversations || m.status != Status.WAITING) return listOf(id)
        val ids = conversationOf(m, all, now).filter { it.status == Status.WAITING }.map { it.id }
        return if (id in ids) ids else listOf(id) + ids
    }

    /** Unread, not-important or unrated messages from non-VIPs: bundled into the daily digest. */
    fun digest(all: List<Message>, now: Long) = waiting(all, now).filter {
        val r = rating(it); !isVip(it) && (r == null || r == Rating.NOT)
    }

    fun ruleText(r: Rule): String {
        val what = if (r.field == RuleField.APP) Apps.get(r.value).name else r.value
        val does = listOfNotNull(r.rating?.label, r.category.ifBlank { null }, r.label.ifBlank { null }?.let { "#$it" }, if (r.vip) "VIP" else null)
        return "${r.field.label} “$what” → ${does.joinToString(", ").ifBlank { "nothing" }}"
    }
}
