# Setting up One Inbox

This guide takes you from the source code to the app running on your phone, with Gmail, Outlook and Teams connected.
Allow about an hour the first time. Nothing here costs money.

You need:

- A computer (Windows, Mac or Linux) with **Android Studio** — free from <https://developer.android.com/studio>
- An Android phone (Android 10 or newer) and a USB cable
- A Google account (for Gmail) and/or a Microsoft work or personal account (for Outlook + Teams)

> WhatsApp, Viber, Slack, Skype, Jira, Confluence, Zoho CRM and the rest need **no setup** — they're read from your phone's notifications.
> You can skip parts 2 and 3 entirely and still use the app with those.

---

## 1. Build and install the app

1. Open Android Studio › **Open** › choose the `OneInbox` folder.
2. Wait for "Gradle sync" to finish (bottom bar). The first time it downloads a few hundred MB.
3. On your phone: **Settings › About phone** › tap **Build number** 7 times to turn on Developer options.
   Then **Settings › System › Developer options** › turn on **USB debugging**.
4. Connect the phone with the cable and allow the computer when the phone asks.
5. In Android Studio pick your phone in the device list at the top and press the green **Run ▶** button.

The app opens. Tap **Turn on** in the yellow banner and switch on **One Inbox message reader** — this lets it read
your messaging apps. From now on, new WhatsApp/Viber/Slack/… messages appear in One Inbox.

---

## 2. Connect Gmail (Google)

Google needs to know your copy of the app exists. You create an "OAuth client" for it once.

1. Go to <https://console.cloud.google.com/> and sign in.
2. Top bar › project picker › **New project** › name it `One Inbox` › **Create**.
3. Menu › **APIs & Services › Library** › search **Gmail API** › **Enable**.
4. Menu › **APIs & Services › OAuth consent screen**:
   - User type: **External** › Create.
   - App name `One Inbox`, your email as support and developer contact › Save and continue.
   - **Scopes** › Add or remove scopes › add `.../auth/gmail.modify`, `openid`, `email`, `profile` › Save and continue.
   - **Test users** › add the Gmail address(es) you'll use › Save.
5. Menu › **APIs & Services › Credentials › Create credentials › OAuth client ID**:
   - Application type: **Android**
   - Package name: `com.oneinbox.app`
   - SHA-1 certificate fingerprint: in Android Studio open the **Gradle** panel (right edge) ›
     `OneInbox › app › Tasks › android › signingReport` › double-click. Copy the **SHA1** line for `debug`.
   - **Create**, then copy the **Client ID** (ends with `.apps.googleusercontent.com`).
6. In the `OneInbox` folder, copy `secrets.properties.example` to `secrets.properties` and paste it:

   ```
   GOOGLE_CLIENT_ID=1234567890-abcdefg.apps.googleusercontent.com
   ```

7. Run the app again from Android Studio. **Settings › Connections › Add Gmail** › pick your account › allow.

**Why "test users"?** Reading and sending Gmail is a *restricted* permission. While the app is in "Testing" mode only the
test users you list can sign in, and Google asks them to re-approve every 7 days. That's fine for personal use.
Publishing the app to other people would need Google's security review.

---

## 3. Connect Outlook and Teams (Microsoft)

One Microsoft sign-in connects both Outlook mail and Teams chats.

1. Go to <https://entra.microsoft.com/> and sign in (any Microsoft account works; a work account may need your IT admin, see below).
2. **Identity › Applications › App registrations › New registration**:
   - Name: `One Inbox`
   - Supported account types: **Accounts in any organizational directory and personal Microsoft accounts**
   - Redirect URI: platform **Public client/native (mobile & desktop)**, value `com.oneinbox.app://auth`
   - **Register**.
3. Copy the **Application (client) ID** from the overview page.
4. **API permissions › Add a permission › Microsoft Graph › Delegated permissions**, add:
   `User.Read`, `Mail.ReadWrite`, `Mail.Send`, `Calendars.ReadWrite`, `Chat.ReadWrite`, `offline_access`, `openid`, `profile`, `email`.
5. **Authentication** › make sure **Allow public client flows** is **Yes** › Save.
6. Add the ID to `secrets.properties`:

   ```
   MICROSOFT_CLIENT_ID=00000000-0000-0000-0000-000000000000
   ```

7. Run the app again. **Settings › Connections › Add Outlook + Teams** › sign in › accept.

**Work accounts:** many companies only allow apps their IT department approved. If sign-in says
"Need admin approval", send your IT admin the client ID and the permission list above and ask them to grant consent.

**Teams channels:** reading channel posts needs a permission only admins can grant, so this version reads
Teams **chats** (1:1, group and meeting chats) through the connection, and channel posts through the Teams app's notifications.

---

## 4. Everyday notes

- **Reading other apps** uses Android's notification access, the same thing smartwatches use. It sees messages that arrive
  while access is on — no older history — and can reply only while the original notification is still showing.
  If it's gone, the reply screen offers **Reply in WhatsApp** (or whichever app) instead.
- **Battery:** Android may pause background sync. If Gmail/Outlook updates seem slow: **Settings › Apps › One Inbox › Battery › Unrestricted**.
- **Widget:** long-press your home screen › Widgets › One Inbox.
- **Privacy:** messages, sign-in tokens (encrypted) and everything the app learns stay on the phone and are excluded from backups.

## 5. Troubleshooting

| What you see | What to do |
|---|---|
| "Add your Google/Microsoft client ID first" | `secrets.properties` is missing or the ID is wrong; fix it and run again. |
| Google: "Access blocked: app not verified" / error 403 | Add your address under **OAuth consent screen › Test users**. |
| Google: `DEVELOPER_ERROR` or redirect fails | The SHA-1 or package name in the Android OAuth client doesn't match. Re-run `signingReport`. |
| Microsoft: "Need admin approval" | See *Work accounts* above. |
| Yellow "sign-in expired" banner | Tap **Fix** and sign in again (normal every 7 days for Gmail test users). |
| Nothing from WhatsApp/Viber | Check the notification-access switch, and that those apps' own notifications are turned on. |
