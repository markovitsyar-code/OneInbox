# One Inbox (Android)

All your messages that are waiting for a reply — email, chat and work apps — in one list, ranked by what matters to you.

**Version 0.1.0** · Kotlin · Jetpack Compose · Android 10+

## What it does

- **Unread · waiting for reply** list, sorted by importance (default), source app, or date & time
- **Last 7 days** section (read and unread), **Waiting on others**, **Snoozed**, a **Message** reading section and your own saved-filter sections — add, remove, rename, reorder, resize, collapse or maximize them
- **Five designs** — Midnight (default), Clarity, Priority Lanes, Mono, Conversations — each in light and dark
- **Swipe** right/left (configurable: done, snooze, important, rate, spam, unread) with Undo; **select several** for bulk actions
- **Long-press** any message to rate it (Important / Regular / Not important / Spam), categorize it, label it, make the sender a VIP, or turn the choice into a rule
- **Learns your preferences** and **auto-rates** new messages (on by default, adjustable confidence); shows why it suggests something; you can view and forget what it learned
- **Rules** that beat learning; **VIPs** always on top; **one contact across apps** (link "Dana L." on Teams to "Dana Levi" on Outlook)
- **Conversations grouped** into one row per chat / channel / email thread
- **Search** by free text or any field and combination (`from: app: label: cat: rate: group: subject: is: has:`), plus filters for date, status, direct/group, attachments, mentions, auto-rated and VIP — apply to the views or save as a section
- **Reply screens** that fit the source: email (reply all, forward, Cc/Bcc, attachments, priority, schedule, read receipt, signature), Teams (importance, schedule), and notification replies for everything else; meeting invitations (Accept / Maybe / Decline for Outlook)
- **Snooze**, **follow-up reminders**, **daily digest** of low-importance mail, **quiet hours**, **home-screen widget**, **app lock**, **right-to-left** layout

## Connections in this version

| Source | How | Reply |
|---|---|---|
| Gmail | Full connection (Gmail API) | Yes, with attachments, scheduling |
| Outlook / Microsoft 365 | Full connection (Microsoft Graph) | Yes, with attachments, scheduling, meeting answers |
| Teams chats | Full connection (Microsoft Graph, same sign-in as Outlook) | Yes |
| WhatsApp, Viber, Slack, Skype, Teams channels, Jira, Confluence, Zoho CRM, Telegram, Signal, Messenger, SMS, LinkedIn, Google Chat, Discord, GitHub, Asana, Trello, Notion, Salesforce, HubSpot, Zendesk | Read from Android notifications | Through the app's own notification, while it's showing |

Full Slack, Jira, Confluence and Zoho CRM connections are planned for a later version.

## Getting started

See **[docs/SETUP.md](docs/SETUP.md)** — building in Android Studio, and the one-time Google and Microsoft registrations
(your own client IDs go in `secrets.properties`, which is never committed).

## Project layout

```
app/src/main/java/com/oneinbox/app/
  domain/    Pure Kotlin: models, learning, rules & ranking (Brain), search/filters, snooze   ← unit-tested
  data/      Room database, settings (DataStore), Repository
  ingest/    NotificationListenerService + replying through notifications
  auth/      Google & Microsoft sign-in (AppAuth, PKCE), encrypted token storage
  sync/      Gmail and Microsoft Graph (Outlook, Teams) connectors, sync engine, background jobs
  notify/    The app's own notifications (reply / done / snooze buttons)
  widget/    Home-screen widget
  ui/        Compose screens: home, rows, sheets, reply, search, settings, contact, rules, learned
```

Run the unit tests with `./gradlew test`.

## Status

This is a first version written without access to a device or the Android build tools, so expect a short round of
build fixes in Android Studio on first open. The decision logic in `domain/` (learning, rules, ranking, grouping,
search) is compiled and covered by unit tests.
