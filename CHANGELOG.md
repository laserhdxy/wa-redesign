# Changelog

## alpha2.3 (first public release)
- GPL-3.0 license (because of the bundled `libsignal`), third-party notices, release guide (`docs/RELEASING.md`).
- App fully translated to English.
- In-app updater (GitHub Releases).
- "Customize" options (app icon, name, color, …).
- Demo mode (fake data, no WhatsApp account needed).
- Public repository with README, docs and an English copy of the project notes.

## Alpha (internal, 2026-12-01)
- Fixes: avatar flicker, placeholder look, small names, WhatsApp system chat hidden, keyboard covering newest message (+ smooth animation option).
- Stickers (incl. animated), reactions (double tap ❤️), emoji and sticker panel.
- Chat info screen with members, media and statistics; global statistics.
- Voice note speed 1×/1.5×/2×, filter chips, local folders, full-text search, swipe gestures, read later, quick replies.
- Read status without ticks: a filling underline (sent → delivered → read).
- Message blocks, group name colors, send-failure + retry, optimistic sending.
- New adaptive app icon, DM Sans typography, performance work (jank 7–9 % → 0.1 %).

## Beta (2026-11-30)
- Backend fully on the phone (nodejs-mobile + Baileys), pairing by 8-digit code.
- Chat list, chat view, text and voice notes, notifications, reconnect with backoff, crash brake, battery-optimization hint.
- Glass design (Compose + Haze), accent colors, 5-tab navigation.
- Overnight test found Doze disconnects and 405 errors → wake lock and web-version refresh.

## Phase 1 (2026-11-30, spikes)
- Proved pairing, chat sync, sending, avatars and voice notes with Baileys on PC; proved Baileys runs on Android in nodejs-mobile (19.6 MB test APK).
