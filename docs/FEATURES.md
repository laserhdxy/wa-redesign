# Features

Names follow the app's English UI where known; they may differ slightly from the final alpha2.3 build. **(local)** = only works inside this app and is **not** synced to WhatsApp.

## Login
- Pairing by 8-digit code (phone number → code → enter in WhatsApp → connected).
- Code shown large with *Copy* and *Open WhatsApp* buttons; no repeated pairing after updates or restarts.
- Error text and "request new code" on timeouts.
- Log out (deletes local data).

## Chat list
- Squircle avatars, names only; unread = glowing, pulsing dot.
- Tabs: Chats (1:1 only), Groups, Calls, Status, Me. Floating glass navigation pill.
- Pinned chats in a shared outlined group (pin/archive **local**).
- Archived list, hidden WhatsApp system chat.

## Chat
- Gradient background from the contact's avatar color.
- Message blocks: header only on sender/day/minute change; group sender colors and mini avatars.
- Optimistic sending, pending clock, error + *Resend*.
- Tap a message for details (exact time, delivered/read).
- Long-press menu: Reply, Copy, Read later.
- Replies with quotes (sent and received); optional time inside the bubble.
- Smooth keyboard animation (switchable).
- Plus menu: quick replies and more; emoji and sticker panel.

## Voice notes
- Hold to record (Opus/OGG with real waveform); play/pause, duration.
- Playback speed 1× / 1.5× / 2×, remembered.
- New voice notes download automatically.

## Reactions
- Double tap = ❤️ (again = remove); long-press for 30 emojis; shown as a pill under the bubble; received live and from history.

## Stickers
- Receive static and animated WebP stickers; send from the recent-stickers panel.

## Read status
- No ticks: an **underline under the time** fills up – ⅓ sent, ⅔ delivered, full accent color = read; groups fill by share of readers; red wave = failed.
- "Read by" details for your own group messages.

## Search
- Full-text search over all local messages (prefix search, highlighted hits, jump to message).

## Folders **(local)**
- Create custom folders as chips; assign chats by long-press; delete by long-pressing the chip.

## Filters
- All · Unread · Unanswered · Media · Unknown senders (chats only).

## Gestures
- Chat list: swipe right = pin/unpin, swipe left = archive **(local)**.

## Read later **(local)**
- Bookmark any message; list under Me → Read later.

## Quick replies **(local)**
- Reusable text snippets in the + menu; edit under Me → Quick replies.

## Statistics
- Per chat: sent vs. received, voice notes, talk time, media, since, hour-of-day chart, top writers (groups).
- Global: totals and top-10 chats.

## Chat info
- Large avatar, name, number, group description, members (admin badges), media strip, search/sound/pin actions, tabs Members · Media · Statistics · Settings. Mute/pin/archive are **local**.

## Customize
- Accent color (6 presets), glass opacity (default 15 %), glass blur, chat color from avatar; app icon, name and color options (alpha2.3).

## Updater
- Checks GitHub Releases, downloads and installs new versions in-app.

## Demo mode
- Explore the app with fake data, no WhatsApp account needed.

## Notifications & connection
- Foreground-service notification with live status (Connected / Connecting / Disconnected).
- Message notifications with sender and text (not while the app is open); tap opens the chat.
- Auto-reconnect with backoff, network-change detection, wake lock, crash brake with *Restart* button.
- Battery-optimization hint with one-tap exemption.
