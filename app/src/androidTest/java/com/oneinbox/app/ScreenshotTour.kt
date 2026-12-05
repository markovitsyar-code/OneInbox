package com.oneinbox.app

import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.Sheet
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Not a correctness test: fills the inbox with sample messages and saves a picture of each main screen.
 * CI runs it on an emulator and publishes the pictures for the user guide.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = inst.targetContext.applicationContext as OneInboxApp
    private val dir by lazy { File(inst.targetContext.filesDir, "shots").apply { deleteRecursively(); mkdirs() } }

    private fun msg(
        n: Int, appId: String, from: String, subject: String, body: String, minutesAgo: Long,
        group: String = "", rating: Rating? = null, category: String = "", labels: List<String> = emptyList(),
        status: Status = Status.WAITING, attachment: String = "", mention: Boolean = false, invite: String = "",
    ) = Message(
        id = "demo$n", appId = appId, account = "demo", source = Source.NOTIFICATION, from = from, subject = subject,
        body = body, ts = System.currentTimeMillis() - minutesAgo * 60_000, group = group, rating = rating,
        categories = listOfNotNull(category.ifBlank { null }), labels = labels, status = status, attachment = attachment, mention = mention, invite = invite,
    )

    private val samples = listOf(
        msg(1, "outlook", "Dana Levi", "Contract renewal – need your sign-off today", "Hi,\n\nLegal has finished reviewing the renewal. The only open point is the payment schedule in section 7 — we moved it to 45 days as you asked.\n\nCan you sign off today so we can send it on Monday?\n\nThanks,\nDana", 18, rating = Rating.IMPORTANT, category = "Work", labels = listOf("Contracts"), attachment = "Renewal_v4.pdf"),
        msg(2, "teams", "Avi Cohen", "Can you review the release notes before tomorrow's build?", "The notes for 3.2 are in the thread — mainly the battery fix and the new sync interval. Need your OK by 9:00.", 65, group = "Product team", rating = Rating.IMPORTANT, category = "Projects", mention = true),
        msg(3, "zoho", "Lena Berg", "Quote approval requested before Monday", "Lena requested your approval on quote Q-2291 (1,200 units). The discount is 8%, above the standard band.", 120, group = "Deal: Nordic rollout"),
        msg(4, "jira", "Noa Mizrahi", "Mentioned you: blocker on release 3.2", "The update package fails validation on older devices. Can you confirm which key we keep for this release?", 180, group = "DEV-1284", mention = true),
        msg(5, "outlook", "Markus Weber", "Partner sync — Monday 10:00", "Our side has a conflict on Friday. Could we move the partner sync to Monday 10:00?", 210, rating = Rating.REGULAR, category = "Work", labels = listOf("Partners"), invite = "Mon 10:00–10:45 · Teams meeting"),
        msg(6, "whatsapp", "Mom", "Dinner Friday at 8? Bring the kids", "Dinner Friday at 8? Bring the kids, I'm making the soup they like.", 270, group = "Family", rating = Rating.REGULAR, category = "Personal", labels = listOf("Family")),
        msg(7, "gmail", "Travel desk", "Your Berlin trip – please confirm seat", "Your flights for 14–16 January are on hold. Please confirm your seat preference by Sunday.", 360, category = "Personal", labels = listOf("Travel")),
        msg(8, "viber", "Yossi", "Did you get the photos? Need two for the brochure", "Did you get the photos? Pick two for the brochure by tomorrow.", 420),
        msg(9, "slack", "Rina Katz", "Who's joining the Friday lunch?", "Booking a table for Friday lunch — who's in?", 1_500, group = "#general", rating = Rating.NOT),
        msg(10, "confluence", "Ilan Shapiro", "Replied to your comment on section 4.2", "Agree on the 30-day retention, but the off-site copy needs encryption at rest.", 1_560, group = "Backup concept"),
        msg(11, "gmail", "MegaDeals", "Last chance: 70% off everything", "Only today!", 1_600, rating = Rating.SPAM),
        msg(12, "outlook", "Finance team", "November expense report – 2 items missing", "Two receipts are missing from your November report.", 1_700, rating = Rating.REGULAR, category = "Admin", status = Status.READ),
        msg(13, "teams", "Sarah Klein", "Can you share the failover concept draft?", "Could you share the latest draft before Wednesday's review?", 3_000, status = Status.REPLIED, rating = Rating.REGULAR),
        msg(14, "whatsapp", "Anders Nilsson", "Site survey photos uploaded", "Photos from the Stockholm site are in the shared folder.", 3_100, group = "Site team", status = Status.READ),
    )

    private fun shot(name: String) {
        inst.waitForIdleSync()
        Thread.sleep(1_500)
        val bmp: Bitmap = inst.uiAutomation.takeScreenshot() ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun tour() {
        runBlocking { app.container.repo.ingest(samples) }
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            fun on(block: (MainActivity) -> Unit) { sc.onActivity(block); Thread.sleep(700) }
            fun theme(t: ThemeId, m: Mode) { on { it.vm.settings { s -> s.copy(theme = t, mode = m) } }; Thread.sleep(1_200) }

            Thread.sleep(3_000)
            theme(ThemeId.MIDNIGHT, Mode.DARK); shot("01-home-midnight")
            on { it.vm.sheet = Sheet.Rate(listOf("demo3"), false) }; shot("02-rate-and-label")
            on { it.vm.sheet = null; it.vm.go(Screen.Reply("demo1")) }; shot("03-reply-email")
            on { it.vm.back(); it.vm.go(Screen.Reply("demo6")) }; shot("04-reply-chat")
            on { it.vm.back(); it.vm.go(Screen.Search) }; shot("05-search")
            on { it.vm.back(); it.vm.sheet = Sheet.FilterFor(null) }; shot("06-filter")
            on { it.vm.sheet = Sheet.SnoozeFor(listOf("demo8")) }; shot("07-snooze")
            on { it.vm.sheet = null; it.vm.go(Screen.Settings) }; shot("08-settings")
            on { it.vm.go(Screen.SettingsPage("accounts")) }; shot("22-settings-accounts")
            on { it.vm.back(); it.vm.go(Screen.SettingsPage("inbox")) }; shot("23-settings-inbox")
            on { it.vm.back(); it.vm.settingsQuery = "snooze" }; shot("24-settings-search")
            on { it.vm.settingsQuery = ""; it.vm.go(Screen.SettingsPage("sync")) }; shot("25-settings-sync")
            on { it.vm.back(); it.vm.go(Screen.SettingsPage("look")) }; shot("26-settings-look")
            on { it.vm.back(); it.vm.go(Screen.AddApp) }; shot("09-add-app")
            on { it.vm.back(); it.vm.go(Screen.EmailAccount("yahoo")) }; shot("10-email-account")
            on { it.vm.back(); it.vm.go(Screen.Rules) }; shot("11-rules")
            on { it.vm.back(); it.vm.back(); it.vm.go(Screen.Contact("Dana Levi")) }; shot("12-contact")
            on { it.vm.back(); it.vm.sheet = Sheet.Digest }; shot("13-digest")
            on { it.vm.sheet = null; it.vm.go(Screen.ConnectService("microsoft")) }; shot("18-connect-microsoft")
            on { it.vm.back(); it.vm.go(Screen.ConnectService("atlassian")) }; shot("19-connect-atlassian")
            on { it.vm.back(); it.vm.go(Screen.ConnectService("slack")) }; shot("20-connect-slack")
            on { it.vm.back(); it.vm.go(Screen.ConnectService("zoho")) }; shot("21-connect-zoho")
            on { it.vm.back() }
            on { it.vm.sheet = null }
            theme(ThemeId.CLARITY, Mode.LIGHT); shot("14-home-clarity")
            theme(ThemeId.LANES, Mode.LIGHT); shot("15-home-lanes")
            theme(ThemeId.MONO, Mode.LIGHT); shot("16-home-mono")
            theme(ThemeId.CONVERSATIONS, Mode.LIGHT); shot("17-home-conversations")
            theme(ThemeId.MIDNIGHT, Mode.DARK)
        }
    }
}
