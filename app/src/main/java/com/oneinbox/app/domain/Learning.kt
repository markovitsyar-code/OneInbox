package com.oneinbox.app.domain

/**
 * Learns how the user rates, categorizes and labels messages.
 *
 * Every time the user sets a rating, category or labels, four kinds of signal from that message are counted:
 *  - the sender (weight 3, strongest)
 *  - the group or channel (weight 2)
 *  - the app (weight 1)
 *  - words of 4+ letters in the subject (weight 0.6 each, up to 8 words)
 *
 * For a new message, the counts of every matching signal are added up (count × weight) per rating.
 * The winning rating is used for auto-rating only when it holds enough of the total weight
 * (see [Confidence]); otherwise the message stays unrated and the suggestion is only shown in the rating sheet.
 */
class Learner(initial: Map<String, Signal> = emptyMap()) {

    class Signal(
        val ratings: MutableMap<String, Int> = mutableMapOf(),
        val categories: MutableMap<String, Int> = mutableMapOf(),
        val labels: MutableMap<String, Int> = mutableMapOf(),
    ) {
        val total get() = ratings.values.sum() + categories.values.sum() + labels.values.sum()
    }

    enum class What { RATING, CATEGORY, LABEL }

    data class Suggestion(val value: String, val score: Double, val share: Double, val reasonKey: String, val reasonCount: Int)

    enum class Confidence(val key: String, val label: String, val minShare: Double, val minScore: Double) {
        CAUTIOUS("cautious", "Very sure", 0.75, 2.5),
        BALANCED("balanced", "Fairly sure", 0.55, 1.5),
        EAGER("eager", "Somewhat sure", 0.40, 1.0);
        companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BALANCED }
    }

    private val signals: MutableMap<String, Signal> = initial.toMutableMap()

    val snapshot: Map<String, Signal> get() = signals

    fun learn(m: Message, canonicalFrom: String = m.from) {
        for ((key, _) in features(m, canonicalFrom)) {
            val s = signals.getOrPut(key) { Signal() }
            m.rating?.let { s.ratings.merge(it.key, 1, Int::plus) }
            if (m.category.isNotBlank()) s.categories.merge(m.category, 1, Int::plus)
            m.labels.forEach { s.labels.merge(it, 1, Int::plus) }
        }
    }

    fun forget(key: String) { signals.remove(key) }
    fun clear() { signals.clear() }

    fun suggest(m: Message, what: What, canonicalFrom: String = m.from): List<Suggestion> {
        val score = HashMap<String, Double>()
        val best = HashMap<String, Pair<String, Double>>()
        val counts = HashMap<String, Int>()
        for ((key, weight) in features(m, canonicalFrom)) {
            val s = signals[key] ?: continue
            val map = when (what) { What.RATING -> s.ratings; What.CATEGORY -> s.categories; What.LABEL -> s.labels }
            for ((value, n) in map) {
                val add = n * weight
                score.merge(value, add, Double::plus)
                val cur = best[value]
                if (cur == null || cur.second < add) { best[value] = key to add; counts[value] = n }
            }
        }
        val total = score.values.sum()
        if (total <= 0.0) return emptyList()
        return score.entries.sortedByDescending { it.value }.map { (v, sc) ->
            Suggestion(v, sc, sc / total, best[v]!!.first, counts[v] ?: 0)
        }
    }

    /** The rating to apply automatically, or null when the evidence isn't strong enough. */
    fun predictRating(m: Message, confidence: Confidence, canonicalFrom: String = m.from): Rating? {
        val top = suggest(m, What.RATING, canonicalFrom).firstOrNull() ?: return null
        return if (top.share >= confidence.minShare && top.score >= confidence.minScore) Rating.of(top.value) else null
    }

    companion object {
        private val STOP = setOf(
            "the", "and", "for", "you", "your", "with", "this", "that", "from", "have", "need", "can", "are", "was",
            "will", "about", "please", "what", "when", "does", "into", "before", "after", "there", "their", "them",
            "they", "been", "these", "those", "which", "while",
        )
        private val WORD = Regex("[\\p{L}\\d]{4,}")

        fun features(m: Message, canonicalFrom: String = m.from): List<Pair<String, Double>> {
            val f = mutableListOf("s:${canonicalFrom.lowercase()}" to 3.0, "a:${m.appId}" to 1.0)
            if (m.group.isNotBlank()) f += "g:${m.group.lowercase()}" to 2.0
            WORD.findAll(m.subject.lowercase()).map { it.value }.filter { it !in STOP }.distinct().take(8)
                .forEach { f += "w:$it" to 0.6 }
            return f
        }

        /** Plain-language reason for a suggestion, e.g. "You chose this 3× for messages from Dana Levi". */
        fun reason(s: Suggestion, m: Message, canonicalFrom: String = m.from): String {
            val kind = s.reasonKey.substringBefore(':')
            val text = s.reasonKey.substringAfter(':')
            val what = when (kind) {
                "s" -> "from $canonicalFrom"
                "g" -> "in ${m.group}"
                "a" -> "on ${Apps.get(m.appId).name}"
                else -> "mentioning “$text”"
            }
            return "You chose this ${s.reasonCount}× for messages $what"
        }
    }
}
