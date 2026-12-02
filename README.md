# WA Redesign

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE) ![Status: alpha](https://img.shields.io/badge/status-alpha-orange) [![Latest release](https://img.shields.io/github/v/release/laserhdxy/whatsapp-redesign?include_prereleases)](https://github.com/laserhdxy/whatsapp-redesign/releases/latest)

A native Android app with a glass-style design that uses your own WhatsApp account as a linked device. Everything runs on your phone, with no server in between.

> ## ⚠️ This app is in alpha.
> Expect bugs, missing features and breaking changes. Current version: **alpha2.3**.

> **Unofficial.** WA Redesign is not affiliated with, endorsed by or connected to WhatsApp or Meta. It uses an **unofficial protocol** ([Baileys](https://github.com/WhiskeySockets/Baileys)). Using it may violate WhatsApp's Terms of Service and **can get your account restricted or banned**. Use it at your own risk, ideally not with your only or most important account. See [DISCLAIMER.md](DISCLAIMER.md).

## Download

**➡️ [Download the latest APK](https://github.com/laserhdxy/whatsapp-redesign/releases/latest)** (asset `wa-redesign-<version>.apk`). Alpha software, see the warnings above.

## Preview

<p align="center">
  <img src="docs/screenshots/01-chats.png" width="200" alt="Chat list">
  <img src="docs/screenshots/02-chat.png" width="200" alt="Chat">
  <img src="docs/screenshots/03-groups.png" width="200" alt="Groups">
  <img src="docs/screenshots/05-group-chat.png" width="200" alt="Group chat">
</p>
<p align="center">
  <img src="docs/screenshots/04-statistics.png" width="200" alt="Statistics">
  <img src="docs/screenshots/06-me.png" width="200" alt="Me">
  <img src="docs/screenshots/07-customize.png" width="200" alt="Customize">
</p>

<sub>All chats shown are fake demo data (built-in demo mode).</sub>

## Features

Glass UI (inspired by the music app Melo), accent colors, voice notes with playback speed, reactions, stickers, full-text search, local folders and filters, swipe gestures, read-later, quick replies, chat and global statistics, an in-app updater, a demo mode and more.

→ Full list: [docs/FEATURES.md](docs/FEATURES.md)

## Installation

1. Download the latest APK from the [Releases](https://github.com/laserhdxy/whatsapp-redesign/releases) page and install it (allow "install unknown apps" for your browser/file manager).
2. Open the app, enter your phone number (country code, digits only, no `+`, no leading 0).
3. The app shows an **8-digit pairing code**. Tap *Open WhatsApp*.
4. In WhatsApp: **⋮ → Linked devices → Link a device → Link with phone number instead** and type the code.
5. Wait a few seconds. The app connects, syncs your chat list (once) and is ready.
6. **Exempt the app from battery optimization** when asked (Android settings → Apps → WA Redesign → Battery → Unrestricted). Without it Android puts the connection to sleep and messages arrive late.

Linked devices are limited to 4 by WhatsApp. Chat history is only delivered **once**, right after pairing; the app stores it in a local database.

## In-app updates

The app checks the [GitHub Releases](https://github.com/laserhdxy/whatsapp-redesign/releases) of this repository and can download and install new versions (Android asks for confirmation). Your pairing and data are kept, so you never need to pair again.

## Build from source

Requirements: JDK 21, Android SDK (platform 35, build-tools 35, NDK 26.3), Python 3, Node 18+ for the backend packaging.

```bash
git clone https://github.com/laserhdxy/whatsapp-redesign.git
cd whatsapp-redesign/app
# 1. get nodejs-mobile v18.20.4 (Android, arm64-v8a) and place libnode.so in
#    app/android/src/main/jniLibs/arm64-v8a/   (not included in the repo, ~50 MB)
# 2. install backend dependencies
cd nodejs-project && npm install && cd ..
# 3. pack the Node project into the APK assets
python -I tools/pack.py
# 4. build
./gradlew assembleRelease
```

Create a `local.properties` with your `sdk.dir`, and your own signing config via `keystore.properties` (both are git-ignored).

## Architecture

```
┌──────────────── Android phone ────────────────┐
│ UI process: Kotlin + Jetpack Compose (Haze)   │
│        ⇅  private Unix socket (JSON lines)    │
│ Foreground service (own process `:node`)      │
│   └ nodejs-mobile (Node 18) + Baileys 7       │
│ Room database (chats, contacts, messages)     │
└───────────────────────┬───────────────────────┘
                        ⇅ direct to WhatsApp servers
```

- The foreground service owns the connection, writes to the Room DB and posts notifications; the UI reads the DB and sends commands.
- Reconnect with backoff, wake lock while paired, crash brake instead of restart loops.
- More: [docs/vault/](docs/vault/) (design notes, decisions, research logs).

## Privacy

Everything stays on your device. There is no backend, no analytics and no tracking. The app talks only to WhatsApp's servers (via Baileys) and, for updates, to GitHub. Your session keys and messages live in the app's private storage.

## Known limitations

- No voice/video calls (only call log entries).
- Old media (weeks old) often cannot be downloaded again; only new media is cached.
- nodejs-mobile ships **Node 18**, while Baileys officially asks for Node 20; it works with two polyfills but may break with future Baileys versions.
- `libnode.so` is not 16 KB page-aligned (fine on 4 KB devices; may not load on 16 KB-page devices, and not Play Store compliant).
- Pin / archive / mute / folders are **local only** and not synced to WhatsApp.
- "Read by" for other people's group messages is not possible (WhatsApp only sends receipts to the sender).

## Credits

- [Baileys](https://github.com/WhiskeySockets/Baileys) (MIT) – WhatsApp Web protocol, with [libsignal](https://github.com/WhiskeySockets/libsignal-node) (GPL-3.0)
- [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) – Node.js on Android
- [Haze](https://github.com/chrisbanes/haze) – glass/blur effects for Compose
- Fonts: DM Sans, Inter, Plus Jakarta Sans (SIL OFL 1.1, [license texts](docs/licenses/fonts/))
- Design inspired by the music app [Melo](https://github.com/aarush-io/melo)

## License

[GNU GPL v3.0](LICENSE) © 2026 laserhdxy. The app bundles `libsignal` (GPL-3.0), so the app as a whole is GPL-3.0. Third-party components keep their own licenses, see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

"WhatsApp" is a trademark of WhatsApp LLC / Meta Platforms, Inc. This project is not affiliated with or endorsed by them; the name is used only to describe compatibility.

Issues and feature requests: [https://github.com/laserhdxy/whatsapp-redesign/issues](https://github.com/laserhdxy/whatsapp-redesign/issues). Releasing: [docs/RELEASING.md](docs/RELEASING.md).
