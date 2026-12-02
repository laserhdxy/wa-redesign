# Log: alpha-apk (alpha, successor of app-beta)

DB v2 → v3 → v4 (new tables/columns only; chat and message counts verified unchanged; automatic backup before each migration).

| # | Item | State |
|---|---|---|
| 1 | Avatar flicker | ✅ image decoded synchronously / from memory cache |
| 2 | Placeholder black + accent letter | ✅ |
| 3 | Smaller names | ✅ everywhere |
| 4 | Hide WhatsApp system chat | ✅ |
| 5 | Stickers (WebP, animated) | ✅; old history stickers lack download data → placeholder |
| 6 | Reactions | ✅ received live + history; double tap = ❤️; long-press = 30 emojis |
| 7 | Keyboard | ✅ list gets IME inset, spring animation, toggle in Me → Chats |
| 8 | Chat info | ✅ mute/pin/archive **local only**; avatar only 96 px |
| 9 | Voice speed 1×/1.5×/2× | ✅ remembered |
| 10 | Filter chips | ✅ All / Unread / Unanswered / Media / Unknown |
| 11 | Own folders | ✅ chip "+ Folder", long-press to assign/delete |
| 12 | Full-text search | ✅ FTS4 over messages, prefix search, highlight, jump to message |
| 13 | Swipe gestures | ✅ list: right = pin, left = archive (local); replies via long-press only |
| 14 | Read later | ✅ |
| 15 | Quick replies | ✅ in the "+" menu |
| 16 | App icon | ✅ adaptive icon (dark base, amethyst sheen, glass bubble) + themed icon |

## Notes
- Long-press menu: Reply / Copy / Read later. Reactions via Baileys `react`. All UI writes go through one `uiWrite {}` that bumps a DB version.
- Typography: DM Sans for text/names/labels (15 sp messages), Plus Jakarta Sans 800 for headings, Inter (tnum) for times/numbers.
- Message layout: blocks, tick states incl. pending clock and failure + "Resend", optimistic sending (service inserts the message with its own ID, Node sends with that `messageId`), group name colors (10 tones) and 24 dp mini avatars, tap for details, "time in bubble" option. DB v4 `receipts` table.

## Feedback round 2
- Emoji sending: no reproducible bug; added emoji/sticker panel (~200 emojis; stickers = recent `.webp`).
- Old read receipts: thousands of own messages lacked status → a few from raw data, most derived (a later reply means read); rest unknown.
- Chat info redesigned (header, actions, tabs Members · Media · Statistics · Settings). Statistics per chat and global.
- **Performance:** jank 6.9–8.8 % → 0.12 % (p90 frame 73–81 ms → 10 ms). Main cause: the APK was `debuggable` (no AOT). Also: fewer reloads on presence events, avatars pre-decoded, baseline profile.
- **Read status without ticks, variant A:** an underline under the time fills (⅓ sent, ⅔ delivered, full accent = read, groups proportional, red wave = failed).
- Export for debugging: a broadcast copies the events log and DB to the app's external files dir (shell only).
