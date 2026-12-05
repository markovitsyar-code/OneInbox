package com.oneinbox.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.db.AccountEntity
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/*
 * Renders One Inbox for Windows with sample messages into PNG files for the user guide.
 * Run on the build server: ./gradlew -p desktop screenshots  (writes desktop/build/shots).
 */

private fun msg(
    n: Int, appId: String, source: Source, from: String, subject: String, body: String, minutesAgo: Long,
    group: String = "", rating: Rating? = null, category: String = "", labels: List<String> = emptyList(),
    status: Status = Status.WAITING, attachment: String = "", mention: Boolean = false, invite: String = "", address: String = "",
) = Message(
    id = "demo$n", appId = appId, account = if (source == Source.NOTIFICATION) "" else "you@company.com", source = source, from = from,
    subject = subject, body = body, ts = System.currentTimeMillis() - minutesAgo * 60_000, fromAddress = address, group = group, rating = rating,
    categories = listOfNotNull(category.ifBlank { null }), labels = labels, status = status, attachment = attachment, mention = mention, invite = invite,
)

private val samples = listOf(
    msg(1, "outlook", Source.OUTLOOK, "Dana Levi", "Contract renewal – need your sign-off today", "Hi,\n\nLegal has finished reviewing the renewal. The only open point is the payment schedule in section 7 — we moved it to 45 days as you asked.\n\nCan you sign off today so we can send it on Monday?\n\nThanks,\nDana", 18, rating = Rating.IMPORTANT, category = "Work", labels = listOf("Contracts"), attachment = "Renewal_v4.pdf", address = "dana.levi@partner.com"),
    msg(2, "teams", Source.TEAMS, "Avi Cohen", "Can you review the release notes before tomorrow's build?", "The notes for 3.2 are in the thread — mainly the battery fix and the new sync interval. Need your OK by 9:00.", 65, group = "Product team", rating = Rating.IMPORTANT, category = "Projects", mention = true),
    msg(3, "zoho", Source.ZOHO, "Lena Berg", "Quote approval requested before Monday", "Lena requested your approval on quote Q-2291 (1,200 units). The discount is 8%, above the standard band.", 120, group = "Deal: Nordic rollout"),
    msg(4, "jira", Source.JIRA, "Noa Mizrahi", "Mentioned you: blocker on release 3.2", "The update package fails validation on older devices. Can you confirm which key we keep for this release?", 180, group = "DEV-1284", mention = true),
    msg(5, "outlook", Source.OUTLOOK, "Markus Weber", "Partner sync — Monday 10:00", "Our side has a conflict on Friday. Could we move the partner sync to Monday 10:00?", 210, rating = Rating.REGULAR, category = "Work", labels = listOf("Partners"), invite = "Mon 10:00–10:45 · Teams meeting", address = "m.weber@partner.de"),
    msg(6, "whatsapp", Source.NOTIFICATION, "Mom", "", "Dinner Friday at 8? Bring the kids, I'm making the soup they like.", 270, group = "Family", rating = Rating.REGULAR, category = "Personal", labels = listOf("Family")),
    msg(7, "gmail", Source.GMAIL, "Travel desk", "Your Berlin trip – please confirm seat", "Your flights for 14–16 January are on hold. Please confirm your seat preference by Sunday.", 360, category = "Personal", labels = listOf("Travel"), address = "travel@agency.com"),
    msg(8, "whatsapp", Source.NOTIFICATION, "Yossi", "", "Did you get the photos? Pick two for the brochure by tomorrow.", 420),
    msg(9, "slack", Source.SLACK, "Rina Katz", "Who's joining the Friday lunch?", "Booking a table for Friday lunch — who's in?", 1_500, group = "#general", rating = Rating.NOT),
    msg(10, "confluence", Source.CONFLUENCE, "Ilan Shapiro", "Replied to your comment on section 4.2", "Agree on the 30-day retention, but the off-site copy needs encryption at rest.", 1_560, group = "Backup concept"),
    msg(11, "gmail", Source.GMAIL, "MegaDeals", "Last chance: 70% off everything", "Only today!", 1_600, rating = Rating.SPAM),
    msg(12, "outlook", Source.OUTLOOK, "Finance team", "November expense report – 2 items missing", "Two receipts are missing from your November report.", 1_700, rating = Rating.REGULAR, category = "Admin", status = Status.READ),
    msg(13, "teams", Source.TEAMS, "Sarah Klein", "Can you share the failover concept draft?", "Could you share the latest draft before Wednesday's review?", 3_000, status = Status.REPLIED, rating = Rating.REGULAR),
    msg(14, "whatsapp", Source.NOTIFICATION, "Anders Nilsson", "", "Photos from the Stockholm site are in the shared folder.", 3_100, group = "Site team", status = Status.READ),
    msg(15, "gmail", Source.GMAIL, "School office", "Parents' evening next Thursday", "Parents' evening is next Thursday from 17:00. Please book a slot.", 5_200, category = "Personal", status = Status.READ),
    msg(16, "outlook", Source.OUTLOOK, "IT Helpdesk", "Your laptop is ready for pickup", "Your new laptop is ready at the 3rd floor desk.", 7_400, category = "Admin", status = Status.READ),
)

@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "shots").apply { deleteRecursively(); mkdirs() }
    val g = AppGraph()
    val repo = g.repo
    val now = System.currentTimeMillis()
    repo.putKv("win.firstRun", "1"); repo.putKv("win.setupDone", "1")
    listOf(
        AccountEntity("OUTLOOK:you@company.com", "OUTLOOK", "you@company.com", "You", "ok", now - 120_000, "{}"),
        AccountEntity("TEAMS:you@company.com", "TEAMS", "you@company.com", "You", "ok", now - 120_000, "{}"),
        AccountEntity("GMAIL:you@gmail.com", "GMAIL", "you@gmail.com", "You", "ok", now - 180_000, "{}"),
        AccountEntity("JIRA:company.atlassian.net", "JIRA", "company.atlassian.net", "Jira", "ok", now - 300_000, "{}"),
        AccountEntity("CONFLUENCE:company.atlassian.net", "CONFLUENCE", "company.atlassian.net", "Confluence", "ok", now - 300_000, "{}"),
        AccountEntity("SLACK:company", "SLACK", "company.slack.com", "Slack", "ok", now - 240_000, "{}"),
    ).forEach { repo.upsertAccount(it) }
    repo.ingest(samples)
    runBlocking {
        repo.applySent(listOf(
            SentItem("s1", "outlook", "you@company.com", "Markus Weber", "Pricing for Q1", now - 3 * 86_400_000L, now - 3_600_000L),
            SentItem("s2", "gmail", "you@gmail.com", "Travel desk", "Hotel booking", now - 86_400_000L, now + 2 * 86_400_000L),
        ))
    }
    repo.store.updateQuietly { it.copy(connectedApps = setOf("whatsapp", "telegram")) }
    g.windowsNotifications.demoAccess("Allowed")
    val vm = DesktopVm(g)
    Thread.sleep(1500)

    fun shot(name: String, w: Int = 1440, h: Int = 900, prepare: () -> Unit) {
        vm.dialog = null; vm.toast = null; vm.draft = null; vm.settingsQuery = ""
        prepare()
        Thread.sleep(400)
        val scene = ImageComposeScene(w * 5 / 4, h * 5 / 4, Density(1.25f)) { App(vm) }
        var t = 0L
        repeat(6) { scene.render(t); t += 300_000_000L; Thread.sleep(120) }
        val img = scene.render(t)
        File(out, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("wrote $name")
    }

    shot("w01-home") { vm.page = Page.HOME; vm.openId = "demo1" }
    shot("w02-reply") { vm.page = Page.HOME; vm.startReply("demo1", ReplyMode.REPLY) }
    shot("w03-rate") { vm.page = Page.HOME; vm.openId = "demo3"; vm.dialog = Dialog.Rate(listOf("demo3"), false) }
    shot("w04-snooze") { vm.page = Page.HOME; vm.openId = "demo8"; vm.dialog = Dialog.Snooze(listOf("demo8")) }
    shot("w05-filter") { vm.page = Page.HOME; vm.openId = null; vm.dialog = Dialog.EditFilter(null) }
    shot("w06-settings-accounts") { vm.page = Page.SETTINGS; vm.settingsTopic = "accounts" }
    shot("w07-add-app") { vm.page = Page.SETTINGS; vm.settingsTopic = "accounts"; vm.dialog = Dialog.AddApp }
    shot("w08-whatsapp-setup") { vm.page = Page.SETTINGS; vm.settingsTopic = "accounts"; vm.dialog = Dialog.WindowsSetup }
    shot("w09-settings-inbox") { vm.page = Page.SETTINGS; vm.settingsTopic = "inbox" }
    shot("w10-settings-search") { vm.page = Page.SETTINGS; vm.settingsQuery = "snooze" }
    shot("w11-settings-sync") { vm.page = Page.SETTINGS; vm.settingsTopic = "sync" }
    shot("w12-sync-setup") { vm.page = Page.SETTINGS; vm.settingsTopic = "sync"; vm.dialog = Dialog.CloudSetup }
    shot("w13-settings-look") { vm.page = Page.SETTINGS; vm.settingsTopic = "look" }
    shot("w14-connect-google") { vm.page = Page.SETTINGS; vm.settingsTopic = "accounts"; vm.dialog = Dialog.Connect("google") }
    shot("w15-connect-microsoft") { vm.page = Page.SETTINGS; vm.settingsTopic = "accounts"; vm.dialog = Dialog.Connect("microsoft") }
    shot("w16-rules") { vm.page = Page.RULES }
    // Other designs.
    listOf(ThemeId.LANES to "w17-home-lanes", ThemeId.CLARITY to "w18-home-clarity", ThemeId.MONO to "w19-home-mono", ThemeId.CONVERSATIONS to "w20-home-conversations").forEach { (t, n) ->
        repo.store.updateQuietly { it.copy(theme = t, mode = Mode.LIGHT) }
        Thread.sleep(600)
        shot(n) { vm.page = Page.HOME; vm.openId = "demo2" }
    }
    g.file.flush()
    kotlin.system.exitProcess(0)
}
