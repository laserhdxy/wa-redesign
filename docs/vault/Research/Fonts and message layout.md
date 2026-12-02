# Fonts and message layout (research, 2026-12-01)

## 1. Fonts
All free (OFL), bundleable as variable fonts, cover umlauts.
| Font | Use | Strengths | Weaknesses |
|---|---|---|---|
| Inter | body, times | very readable small, tabular figures | neutral |
| **DM Sans** | body | geometric, good on small displays/dark mode | fewer features (no tnum) |
| Figtree | body | friendly, rounded | small ecosystem |
| **Plus Jakarta Sans** | headings | large x-height, suits glass/gradient | weaker below 12 sp |
| Manrope | headings, numbers | modern, variable | less for long text |
| Roboto Flex | fallback | free of APK size | looks like stock Android |
**Chosen:** DM Sans for text, Plus Jakarta Sans for headings, Inter (tnum) for times/numbers.
Tips: one variable file per family · messages ≥ 15 sp, times 11–12 sp weight 500 · time contrast ≥ 4.5:1 (white @ 60–70 %) · system emoji, line height ~1.35 · test large system fonts.

## 2. Layout of time, read state and author
| Pattern | Example | Pros | Cons |
|---|---|---|---|
| A. Above the message (header) | Discord, our spec | calm bubbles, name + time together | more height |
| B. Inside bubble, bottom right | Telegram, WhatsApp | familiar | uneven short bubbles |
| C. Below / on tap | iMessage, Google Messages | very calm | time not visible at a glance |
| D. Hybrid | Telegram groups | good for groups | complex |

- Consecutive messages of one sender form a **block** (new block on sender change, day change, or a pause); only the first shows name/avatar; fixed per-member name color (8–10 tones with minimum contrast).
- Time: 24 h, tabular digits, day separators as pills; don't repeat the time within one minute; tap shows exact time + details.
- Read state: sent → delivered → read (accent); instant first state, no waiting text; groups "read" when everyone read, details on tap. Depends on the other person's privacy settings.
- Proposal: keep header above; ticks next to time, animated only in the newest own block; group avatars 24 dp at block start; tap = detail row; optional "time in bubble" switch; test readability on real glass.
