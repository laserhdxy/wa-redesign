# Feature ideas (research, 2026-12-01)

## Top annoyances with WhatsApp
Meta-AI button · ads in the Updates tab · no real folders (only filters) · no scheduled messages · drafts don't sync · weak search · phone-number requirement · fragile backup/restore · unexplained bans · linked devices can do less · bulk-deleting chats · chaos in large groups · feature bloat · awkward new chat with non-contacts · little customization.

## Feasibility for this app (✅ doable · 🟡 partly / via protocol · ❌ not possible)
| Feature | Source | Feasibility | Effort | Comment |
|---|---|---|---|---|
| Own folders | Telegram | ✅ | M | local DB only |
| Smart filters (unread, media, links, unanswered) | iMessage | ✅ | S | local queries |
| Full-text search | all | ✅ | M | only local history + live |
| Scheduled messages | Telegram | ✅ | M | app must be running at that time |
| Reminders / snooze / read later | Slack, Beeper | ✅ | S | local |
| Local drafts | iMessage | ✅ | S | no sync with phone's WhatsApp |
| Quick replies | business apps | ✅ | S | |
| Voice speed 1.5×/2× | Telegram, Signal | ✅ | S | |
| Voice transcript / on-device translation | Telegram | ✅ | L / M | on-device model needed |
| Custom labels/tags | business | ✅ | S–M | local |
| Mute until … / focus schedules | Slack | 🟡 / ✅ | S–M | local notification control |
| Double-tap reaction | Telegram | 🟡 | S | sent via Baileys |
| Swipe gestures | all | 🟡 | S–M | pin/archive via `chatModify` possible |
| Pin/archive/star chats | all | 🟡 | S | `chatModify` |
| Pin a message, ephemeral setting | WhatsApp/Signal | 🟡 ? | S | check Baileys 7 support |
| Edit, delete for everyone, reply, polls | WhatsApp | 🟡 | S–M | |
| View status/stories | WhatsApp | 🟡 | M | posting is riskier |
| Group management | WhatsApp | 🟡 | M | many group actions raise ban risk |
| Auto-reply | business | 🟡 | S | automated sending raises ban risk |
| Unknown senders separately | iMessage | ✅ | S | |
| Media gallery / link collection | WhatsApp | ✅ | M | old media often unavailable |
| Themes, font size, accent | Signal | ✅ | S | |
| No Meta AI / no ads | users | ✅ | – | simply not built in |
| Cross-device folders/draft sync | Telegram | ❌ | – | WhatsApp doesn't know them |
| Voice/video calls | WhatsApp | ❌ | – | Baileys only sees call events |
| Usernames instead of numbers | WhatsApp | ❌ ? | – | depends on WhatsApp |

Many items in the first half became alpha features (folders, filters, search, read later, quick replies, voice speed, reactions, gestures).
