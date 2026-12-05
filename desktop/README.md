# One Inbox for Windows

Compose Desktop app that shares its logic, connectors, sync and designs with the Android app (`../app`, copied in at build time — see `build.gradle.kts`).

- `src/main/kotlin` — Windows-only parts: window and screens, storage (`%LOCALAPPDATA%\OneInbox`), DPAPI-encrypted secrets, browser sign-in.
- `notify-helper` — small .NET program that reads the Windows notification center (WhatsApp Desktop…).
- `packaging` — MSIX manifest, icons, signing certificate (password in the `MSIX_CERT_PASSWORD` secret), installer script.

Built by `.github/workflows/desktop.yml`; each run publishes a `windows-N` release.
