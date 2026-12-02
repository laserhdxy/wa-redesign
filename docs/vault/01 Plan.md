# Plan

## Goal
A native Android app with a modern design. Log in with **your own** WhatsApp account as a linked device. Runs **entirely on the phone**, no server, no PC.

## Architecture (decided)
```
┌──────────── App on the phone ─────────────┐
│ UI: Kotlin + Jetpack Compose              │
│        ⇅ Unix socket (private, JSON)      │
│ Foreground service (own process)          │
│   └ nodejs-mobile (Node 18) + Baileys 7   │
│ Local database (chats, contacts, messages)│
└────────────────────┬──────────────────────┘
                     ⇅ direct to WhatsApp servers
```
- **Backend:** Baileys `7.0.0-rc14` (pinned), runs on Node 18 with 2 polyfills.
- **Escape hatch:** if Node 18 stops being enough, bundle a Node ≥ 20 binary as a subprocess.
- **Login:** 8-digit pairing code on the phone; QR on PC only as fallback.
- **Local DB:** required – chat history arrives only once after pairing.
- **Old media** (weeks old) don't matter; only new media counts.

## Phases
- ✅ **Phase 1 – Feasibility:** code login, chat list, send, avatars, receive/send voice notes, Baileys on the phone, ban-risk research. See [[Sessions/backend-pc]], [[Sessions/android-runtime]].
- ✅ **Phase 1.5 – Beta app:** pairing, chat list, chat, text + voice notes, notifications, reconnect, battery hint. Overnight test 1 held for about 1.5 h, then Doze disconnect + 405 loop → fixed (wake lock, web-version refresh). See [[Sessions/app-beta]].
- ✅ **Phase 2 – Design:** clickable mock-ups in Melo style → [[04 Design]], `design/SPEC.md`.
- ✅ **Phase 3 – Build the design into the app.**
- 🔄 **Phase 3.5 – Alpha:** fixes (avatar flicker, placeholders, small names, system chat hidden, stickers, keyboard) + features (reactions, chat info, voice speed, filter chips, folders, full-text search, swipe gestures, read later, quick replies, new icon). Feedback round 2: emoji/sticker sending, old read receipts, statistics, ticks-free read status (variant A), performance (jank 7–9 % → 0.1 %). ❌ "Read by" for others' group messages is impossible (receipts go to the sender only). See [[Sessions/alpha-apk]].
- **Phase 4 – Everyday use / release:** English UI, updater, Customize, demo mode, public repo; battery/Doze overnight; polish. Unlink the PC test device in WhatsApp and delete the PC test session data.

## Rules for sessions
- Each session has its own folder and writes only there, plus its own log under `Sessions/`.
- Only one session at a time controls the phone screen.
- Overview, plan and decisions are maintained by the organizer only.
