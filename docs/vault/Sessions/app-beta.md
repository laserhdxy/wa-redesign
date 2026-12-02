# Log: app-beta (beta APK, everything on the phone)

Stack: Kotlin 2.0.21 + Compose (Material 3, dark) · Room 2.6.1 · nodejs-mobile 18.20.4 · Baileys 7.0.0-rc14 (pinned) · pino 9.14.0.

## Results
| Item | Result |
|---|---|
| Pairing on the phone (number → large code + Copy + Open WhatsApp → enter → 515 → connected) | ✅ code in < 1 s; automatic new socket after 515; service stays in foreground |
| Never pair again | ✅ updates/restarts reconnect with stored session (`creds.update` serialized) |
| Chat list | ✅ history sync of a few hundred chats, several thousand messages and ~1k contacts in a few seconds; all LID chats resolved; avatars cached as 96 px JPG |
| Chat: text, voice notes, placeholders for other media, live, de-duplicated by `key.id` | ✅ |
| Send text / voice note (Opus/OGG, ptt, waveform) | ✅ arrives as real voice note |
| Receive voice notes | ✅ new ones automatically; weeks-old = unavailable (known) |
| Notifications | ✅ with sender + text; none when app open or for own messages |
| Reconnect with backoff (2, 4, 8 … max 60 s) + 5-min alarm + network-change detection | ✅ |
| Crash brake (> 4 node starts / 10 min → stopped, "Restart" button) | ✅ |
| Status (Connected / Connecting / Disconnected) | ✅ list, chat and notification |
| Battery-optimization hint with exempt button | ✅ |
| `markOnlineOnConnect: false` | ✅ |

## Architecture
- **Process `:node`** (foreground service type `remoteMessaging`): starts Node (`boot.mjs` → `main.js`) and is the **only writer** of the Room DB; reads Node events over the Unix socket, writes DB, posts notifications.
- **UI process** (Compose): reads Room, sends commands via Messenger/bindService. Bound = app visible = no notifications.
- **Node backend:** connection, pairing, reconnect, LID mapping, message extraction, voice notes, avatars; writes an `events.log` (no message content).
- Build: `cd app && python -I tools/pack.py && ./gradlew assembleRelease`.

## Pitfalls found
1. **`os.tmpdir()` = `/tmp` on Android** → media sending fails with EACCES; env vars are ignored in app processes (AT_SECURE). Fix: override `os.tmpdir` in `boot.mjs`.
2. **Broken IPv6 → 408 handshake timeouts.** Fix: `net.setDefaultAutoSelectFamily(true)` + `dns.setDefaultResultOrder('ipv4first')`.
3. **Cross-process live updates:** Room multi-instance invalidation was unreliable → service sends an internal `DB_CHANGED` broadcast (batched 120 ms); UI bumps a version counter.
4. **LazyColumn `reverseLayout` + keys** kept the old position → auto-scroll when at bottom.
5. Crash brake also triggered by many reinstalls → reset on `MY_PACKAGE_REPLACED`.
6. Commands queued > 60 s without connection are dropped.
7. Android warns about debuggable/non-16KB app (known).
8. Old stored error text was shown as a toast on start → only show errors newer than app start.

## Overnight test (no USB, whole night)
| Period | Connected | Finding |
|---|---|---|
| 1st hour | 99 % | stable |
| 2nd hour | 85 % | after ~1.5 h WhatsApp closes every connection ~58 s after open (428) |
| 3rd hour | 43 % | after ~2 h only 405 "Connection Failure" |
| rest of the night | ~0 % | hundreds of attempts, all 405 (backoff worked) |
- **Cause 1, Doze:** CPU sleeps, keepalive (30 s) can't be sent → WhatsApp drops after ~60 s. Fix: partial wake lock while paired.
- **Cause 2, 405:** WhatsApp Web version was fetched only once at start and became stale. Fix: refresh on 405. A fresh start reconnected in 2 s and fetched the missed messages.
- Conclusion: stable while the phone is awake; needs wake lock + version refresh → new overnight test.

## Design phase
Chats tab 1:1 only, pinned in outlined group, list = avatar + name + glowing unread dot, squircle avatars, glass nav pill, time + ticks above message, settings (6 accents, glass opacity 15 %, blur, chat color from avatar), dark only. Pinned/archived state read from App State events (Baileys buffers these; grabbed as they occur + one-time resync). Calls and status are collected but only shown in their tabs. Migration v1→v2 verified (counts equal before/after).
Small deviations: accent change is an expanding color circle; icon crossfade without blur; no 170 % saturation (Haze 1.1).

## Ideas / open
Call entries are skipped · R8/minify (APK is large) · `libnode.so` not 16 KB aligned · read receipts are not sent back to WhatsApp · mirror pin/archive via `chatModify`.
