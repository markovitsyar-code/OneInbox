# Setting up One Inbox

This guide takes you from nothing to the app running on your phone with your accounts connected.

You need:

- An Android phone (Android 10 or newer)
- Nothing else for email (any provider) and for chat apps.
- Optional: a Google Cloud and/or Microsoft Entra registration, only if you prefer "Sign in with Google/Microsoft" or want Teams chats.

---

## 1. Install the app

1. On your phone, open the repository's **Releases** page — `https://github.com/markovitsyar-code/OneInbox/releases/latest`.
2. Under **Assets**, tap **OneInbox-N.apk** to download it, then open the downloaded file.
3. The first time, Android asks to allow installs from your browser: **Settings › Allow from this source**, then go back and tap **Install**.
4. Open One Inbox. Tap **Turn on** in the yellow banner and switch on **One Inbox message reader** — this lets it read your
   messaging apps (WhatsApp, Viber, Slack…).

Every new build installs over the previous one and keeps your data, because all builds are signed with the same key
(`keystore/oneinbox-debug.jks`).

> **About that key:** it is in the public repository, so anyone could build an app that Android treats as an update of yours.
> That's fine for personal testing. Before sharing the app with others, create your own key and add it as repository
> secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (the build uses them automatically);
> you'll need to uninstall the old build once.

**Building it yourself (optional):** open the folder in Android Studio and press **Run ▶**, or run `./gradlew assembleDebug`.

---

## 2. Connect an email account with your password (no registration)

**Settings › Add an app or account** › tap your provider (Gmail, Outlook.com, Yahoo, iCloud, GMX, AOL, Zoho Mail, Fastmail,
Yandex) or **Other email (IMAP)** › enter your email address and password › **Connect**.

- One Inbox fills in the server settings for known providers and looks them up for others. If it can't, switch on
  **Server settings** and type them in (your provider's help pages list them).
- Most big providers don't accept your normal password from other apps. They need an **app password** — a separate
  password just for One Inbox. The screen shows a **Create an app password** link for your provider:
  - **Gmail:** turn on 2-Step Verification, then <https://myaccount.google.com/apppasswords>.
  - **Yahoo / AOL:** Account security › Generate app password.
  - **iCloud:** <https://appleid.apple.com> › Sign-In and Security › App-Specific Passwords.
  - **Outlook.com / Microsoft 365:** Microsoft has turned off password sign-in for most accounts — use
    **Sign in with Microsoft** (part 4) instead.
- The password is saved **encrypted on your phone only** (Android Keystore). Remove the account and it's deleted.
- If the password changes later, the account shows **Fix** in Settings; tap it and enter the new one.

## 3. Add any other app

**Settings › Add an app or account** › type the app's name. One Inbox suggests matches from the apps installed on your
phone and from its built-in list. Pick one, choose what kind of app it is (chat, email, team, issues…), and its messages
start appearing — they're read from its notifications, so nothing else is needed.

---

## 4. Optional: Sign in with Google (Gmail)

Use this instead of an app password if you prefer Google's own sign-in. Google needs to know your copy of the app exists,
so you create an "OAuth client" for it once.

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
   - SHA-1 certificate fingerprint of the shared signing key:
     `8E:C3:DF:F8:98:BC:06:42:D8:3C:65:34:9C:A4:25:43:BF:5C:35:13`
     (if you switched to your own key, use its SHA-1 instead).
   - **Create**, then copy the **Client ID** (ends with `.apps.googleusercontent.com`).
6. On GitHub: repository **Settings › Secrets and variables › Actions › New repository secret** ›
   name `GOOGLE_CLIENT_ID`, value the client ID › **Add secret**.
   (Building yourself instead? Put `GOOGLE_CLIENT_ID=…` in a `secrets.properties` file in the project folder.)
7. Wait for the next build (push anything, or **Actions › Build APK › Run workflow**), install it, then
   **Settings › Sign in with Google** › pick your account › allow.

**Why "test users"?** Reading and sending Gmail is a *restricted* permission. While the app is in "Testing" mode only the
test users you list can sign in, and Google asks them to re-approve every 7 days. That's fine for personal use.
Publishing the app to other people would need Google's security review.

---

## 5. Optional: Sign in with Microsoft (Outlook + Teams)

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
6. Add it as a repository secret named `MICROSOFT_CLIENT_ID` (same place as in part 4).
7. Install the next build, then **Settings › Sign in with Microsoft** › sign in › accept.

**Work accounts:** many companies only allow apps their IT department approved. If sign-in says
"Need admin approval", send your IT admin the client ID and the permission list above and ask them to grant consent.

**Teams channels:** reading channel posts needs a permission only admins can grant, so this version reads
Teams **chats** (1:1, group and meeting chats) through the connection, and channel posts through the Teams app's notifications.

---

## 6. Everyday notes

- **Reading other apps** uses Android's notification access, the same thing smartwatches use. It sees messages that arrive
  while access is on — no older history — and can reply only while the original notification is still showing.
  If it's gone, the reply screen offers **Reply in WhatsApp** (or whichever app) instead.
- **Battery:** Android may pause background sync. If Gmail/Outlook updates seem slow: **Settings › Apps › One Inbox › Battery › Unrestricted**.
- **Widget:** long-press your home screen › Widgets › One Inbox.
- **Privacy:** messages, passwords and sign-in tokens (encrypted) and everything the app learns stay on the phone and are excluded from backups.

## 7. Troubleshooting

| What you see | What to do |
|---|---|
| "Add your Google/Microsoft client ID first" | The repository secret is missing or wrong; fix it and install the next build. Or use an email password instead (part 2). |
| "The email server refused the address or password" | Most providers need an **app password**, not your normal one — use the link on the screen. |
| "Couldn't reach the mail server" | Check the connection; for company mail, switch on **Server settings** and enter the IMAP/SMTP details from IT. |
| "App not installed" when updating | The old copy was signed with a different key. Uninstall it once, then install. |
| Google: "Access blocked: app not verified" / error 403 | Add your address under **OAuth consent screen › Test users**. |
| Google: `DEVELOPER_ERROR` or redirect fails | The SHA-1 or package name in the Android OAuth client doesn't match. Re-run `signingReport`. |
| Microsoft: "Need admin approval" | See *Work accounts* above. |
| Yellow "sign-in expired" banner | Tap **Fix** and sign in again or enter the new password (Google sign-in test users: normal every 7 days). |
| Nothing from WhatsApp/Viber | Check the notification-access switch, and that those apps' own notifications are turned on. |
