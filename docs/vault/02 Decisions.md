# Decisions

| Date | Decision | Why | Status |
|---|---|---|---|
| 2026-11-30 | No whatsapp-web.js (needs Puppeteer/PC) | Goal is "everything on the phone" | ✅ |
| 2026-11-30 | Backend: Baileys inside nodejs-mobile | light, code login, good media support | ✅ tested |
| 2026-11-30 | Frontend: Kotlin + Jetpack Compose | native, fast, Melo-style possible | ✅ |
| 2026-11-30 | Login by 8-digit code, QR on PC as fallback | solves the "one phone" problem | ✅ |
| 2026-11-30 | Ban risk is accepted | owner's decision | ✅ |
| 2026-11-30 | Runtime: nodejs-mobile 18.20.4 + 2 polyfills, Baileys 7.0.0-rc14 | QR event after 1.2 s, stable in background | ✅ |
| 2026-11-30 | Bridge app ↔ Baileys: Unix socket in private app dir, JSON lines | other apps cannot reach it | ✅ |
| 2026-11-30 | Fallback: own Node ≥ 20 as subprocess | Baileys officially wants Node 20 | plan B |
| 2026-11-30 | Local DB needed | Baileys 7 has no store; history sync comes once | ✅ |
| 2026-11-30 | Old media "unavailable" for now | re-upload decryption unsolved in rc14 | open |
| 2026-12-01 | Message layout per [[Research/Fonts and message layout]] | approved | ✅ |
| 2026-12-01 | Fonts: DM Sans (text), Plus Jakarta Sans (headings), Inter for numbers | preference | ✅ |
| 2026-12-01 | Read status without ticks: variant A (filling underline) | owner's choice | ✅ |

## Known pairing problems (from an earlier failed attempt)
1. The app was frozen by Android when switching to WhatsApp → keep the connection in a **foreground service**.
2. After successful pairing WhatsApp requires a connection restart (error 515) → reconnect automatically.
3. Code requested too early or wrong number format (digits only, country code, no `+`, no leading 0).
