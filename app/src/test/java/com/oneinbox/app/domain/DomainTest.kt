package com.oneinbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTest {
    private val now = 1_765_000_000_000L
    private val hour = 3_600_000L

    private fun msg(
        id: String, app: String = "outlook", from: String = "Dana Levi", subject: String = "Contract renewal",
        group: String = "", rating: Rating? = null, status: Status = Status.WAITING, ago: Long = hour,
        labels: List<String> = emptyList(), category: String = "",
    ) = Message(id, app, "acct", Source.NOTIFICATION, from, subject, "body", now - ago, group = group,
        rating = rating, status = status, labels = labels, categories = listOfNotNull(category.ifBlank { null }))

    @Test fun learnsSenderRatingAndPredicts() {
        val l = Learner()
        repeat(2) { l.learn(msg("t$it", rating = Rating.IMPORTANT, subject = "Contract item $it")) }
        val fresh = msg("new", subject = "Totally different topic")
        assertEquals(Rating.IMPORTANT, l.predictRating(fresh, Learner.Confidence.BALANCED))
        val s = l.suggest(fresh, Learner.What.RATING).first()
        assertEquals("You chose this 2× for messages from Dana Levi", Learner.reason(s, fresh))
    }

    @Test fun cautiousNeedsMoreEvidence() {
        val l = Learner()
        l.learn(msg("a", app = "slack", from = "Someone", rating = Rating.REGULAR, subject = "x"))
        val other = msg("b", app = "slack", from = "Other person", subject = "y")
        assertNull(l.predictRating(other, Learner.Confidence.CAUTIOUS))
        assertEquals(Rating.REGULAR, l.predictRating(other, Learner.Confidence.EAGER))
    }

    @Test fun ownRatingBeatsRuleBeatsLearning() {
        val l = Learner().apply { learn(msg("x", rating = Rating.IMPORTANT)); learn(msg("y", rating = Rating.IMPORTANT)) }
        val rule = Rule("r", RuleField.FROM, "dana", rating = Rating.NOT)
        val b = Brain(rules = listOf(rule), learner = l)
        val m = msg("m")
        assertEquals(Rating.NOT, b.rating(m))
        assertEquals(RatingSource.RULE, b.ratingSource(m))
        assertEquals(Rating.REGULAR, b.rating(m.copy(rating = Rating.REGULAR)))
        val noRule = Brain(learner = l)
        assertEquals(RatingSource.AUTO, noRule.ratingSource(m))
        assertNull(Brain(learner = l, autoRate = false).rating(m))
    }

    @Test fun aliasesLinkContactsAndVips() {
        val b = Brain(vips = setOf("Dana Levi"), aliases = mapOf("Dana L." to "Dana Levi"))
        assertTrue(b.isVip(msg("a", app = "teams", from = "Dana L.")))
        assertFalse(b.isVip(msg("b", from = "Someone else")))
    }

    @Test fun importanceSortPutsBackAndVipFirst() {
        val b = Brain(vips = setOf("Boss"))
        val list = listOf(
            msg("imp", from = "A", rating = Rating.IMPORTANT, ago = 1),
            msg("vip", from = "Boss", rating = Rating.REGULAR, ago = 5 * hour),
            msg("back", from = "C", rating = Rating.NOT, ago = 9 * hour).copy(back = true),
        )
        assertEquals(listOf("back", "vip", "imp"), b.sort(list, SortBy.IMPORTANCE).map { it.id })
    }

    @Test fun groupsConversationsAndSnoozeHides() {
        val b = Brain()
        val all = listOf(
            msg("w1", app = "whatsapp", from = "Mom", group = "Family", ago = 1 * hour),
            msg("w2", app = "whatsapp", from = "Dad", group = "Family", ago = 2 * hour),
            msg("e1", subject = "Re: Contract renewal", ago = 3 * hour),
            msg("e2", subject = "Contract renewal", ago = 4 * hour),
            msg("z", from = "Zed", subject = "Later").copy(snoozeUntil = now + hour),
        )
        val unread = Section("u", SectionType.UNREAD, sort = SortBy.DATE)
        val rows = b.sectionRows(all, unread, Filter(), 7, now)
        assertEquals(listOf(listOf("w1", "w2"), listOf("e1", "e2")), rows.map { it.ids })
        val snoozed = b.sectionRows(all, Section("s", SectionType.SNOOZED), Filter(), 7, now)
        assertEquals(listOf("z"), snoozed.map { it.message.id })
        assertEquals(listOf("w1", "w2"), b.actionIds("w2", all, now).sorted())
    }

    @Test fun queryParserAndFilters() {
        val b = Brain(rules = listOf(Rule("r", RuleField.APP, "jira", label = "Projects")))
        val jira = msg("j", app = "jira", from = "Noa", subject = "Blocker on release", group = "DEV-1284")
        assertTrue(Filter(q = "label:projects blocker").matches(jira, b, now))
        assertTrue(Filter(q = "from:noa app:jira is:unread").matches(jira, b, now))
        assertFalse(Filter(q = "from:dana").matches(jira, b, now))
        assertTrue(Filter(labels = setOf("Projects"), apps = setOf("jira", "slack")).matches(jira, b, now))
        assertFalse(Filter(ratings = setOf("important")).matches(jira, b, now))
        assertTrue(Filter(ratings = setOf("none")).matches(jira, b, now))
        val f = Filter(q = "x", apps = setOf("jira"), mention = true)
        assertEquals(3, f.chips().size)
        assertTrue(f.without("q", "").without("apps", "jira").without("mention", "").isEmpty)
    }

    @Test fun digestSkipsVipsAndImportant() {
        val b = Brain(vips = setOf("Boss"))
        val all = listOf(
            msg("a", from = "News", rating = Rating.NOT),
            msg("b", from = "Unknown"),
            msg("c", from = "Boss"),
            msg("d", from = "X", rating = Rating.IMPORTANT),
        )
        assertEquals(setOf("a", "b"), b.digest(all, now).map { it.id }.toSet())
    }

    @Test fun snoozeOptionsAreInFuture() {
        val opts = Snooze.options(now)
        assertTrue(opts.size >= 4)
        assertTrue(opts.all { it.at > now })
    }

    @Test fun notificationMatchesTheFullMessage() {
        val n = msg("n", app = "gmail", from = "Dana Levi", subject = "Contract renewal")
        val api = n.copy(id = "api", source = Source.IMAP, fromAddress = "dana@partner.example", body = "Hi, the contract…", ts = n.ts + 60_000)
        assertTrue(sameMessage(api, n))
        assertFalse(sameMessage(api.copy(from = "Someone Else", fromAddress = "x@y.z"), n))
        assertFalse(sameMessage(api.copy(ts = n.ts + 3 * hour), n))
    }

    @Test fun filterCanIgnoreAutomaticRatingsAndLabels() {
        val rule = Rule("r", RuleField.FROM, "dana", rating = Rating.IMPORTANT, label = "Contracts")
        val b = Brain(rules = listOf(rule))
        val m = msg("a")
        assertTrue(Filter(ratings = setOf("important")).matches(m, b, now))
        assertFalse(Filter(ratings = setOf("important"), includeAuto = false).matches(m, b, now))
        assertTrue(Filter(ratings = setOf("none"), includeAuto = false).matches(m, b, now))
        assertFalse(Filter(labels = setOf("Contracts"), includeAuto = false).matches(m, b, now))
        assertTrue(Filter(labels = setOf("Contracts"), includeAuto = false).matches(m.copy(labels = listOf("Contracts")), b, now))
    }

    @Test fun messagesCanHaveSeveralCategories() {
        val b = Brain()
        val m = msg("c").copy(categories = listOf("Work", "Finance"))
        assertTrue(Filter(categories = setOf("Finance")).matches(m, b, now))
        assertTrue(Filter(q = "cat:work").matches(m, b, now))
        assertFalse(Filter(categories = setOf("Personal")).matches(m, b, now))
        val l = Learner().apply { learn(m); learn(m.copy(id = "d")) }
        assertEquals(setOf("Work", "Finance"), l.suggest(msg("e"), Learner.What.CATEGORY).map { it.value }.toSet())
    }
}
