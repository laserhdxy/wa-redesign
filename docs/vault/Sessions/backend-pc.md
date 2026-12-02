# Log: backend-pc (Phase 1 part A – Baileys on PC)

`spikes/backend-pc/` · `baileys@7.0.0-rc14` (package is now called `baileys`) · Node 24. A small daemon keeps one connection open and takes test commands over local HTTP. Its auth folder holds session keys and is never shared.

## Results
| # | Test | Result |
|---|---|---|
| 1 | Login by 8-digit code | ✅ Code requested at the first `connection.update` with `qr`. ~35 s later `isNewLogin`, then disconnect **515**, new socket, connected after 3 s. Reconnect with stored session works. |
| 2 | Chat list (history sync) | ✅ right after pairing: several hundred chats, ~1k contacts and several thousand messages in a few seconds. ⚠️ Some chats use `@lid` IDs; most of them map to phone numbers via `lidMapping.getPNForLID()`. Older messages per chat via `fetchMessageHistory()` ✅. |
| 3 | Message to self | ✅ |
| 4 | Profile pictures | ✅ (URLs are short-lived: download and cache immediately; `item-not-found` = no picture) |
| 5 | Receive voice note | ✅ fresh (OGG/Opus decodes fine); ❌ old media (CDN returns 403 after some weeks) |
| 6 | Send voice note | ✅ Opus/OGG mono 48 kHz, `ptt: true`, own `seconds` + 64-value waveform |

## Old media (open)
1. Baileys rc14 triggers re-upload only on 404/410 but the CDN returns 403 → workaround: catch, call `sock.updateMediaMessage(msg)`, retry.
2. On-demand history delivers byte fields as base64 → normalize with `proto.WebMessageInfo.fromObject`.
3. Unsolved: the phone answers the re-upload with SUCCESS and a new path, but the file cannot be decrypted with the old media key (`bad decrypt`). → show "no longer available" until Baileys fixes it.

## If pairing fails
- Request the code only after the first `connection.update` with `qr`.
- Handle **515** by creating a new socket with the same auth state (don't request a new code).
- Keep the app alive in a **foreground service** *before* showing the code (switching to WhatsApp freezes background apps).
- Always persist `creds.update`; serialize writes.
- Number format: digits only, country code, no `+`, no leading 0. The code is valid ~1–2 min.
- On 428/timeouts do not auto-retry; show the error.

## What the app must do
Foreground service · store history sync immediately in a local DB (comes once) · de-duplicate by `key.id` · map LIDs to phone numbers · cache fresh media · send voice notes as Opus/OGG with own metadata (MediaRecorder can record OGG natively) · cache avatars · `markOnlineOnConnect: false` · pin the Baileys version.

Anti-ban checks: version ≥ rc12, code only when `creds.registered == false`, reconnect with backoff, `printQRInTerminal: false`, only messages to self during tests. No passkey problem (428) was seen.
