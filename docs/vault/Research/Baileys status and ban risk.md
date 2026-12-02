# Baileys: status and ban risk (research, 2026-11-30)

Method: web search; many sources are community/vendor blogs, evidence varies.

## 1. Library status
- Package `baileys` (v7) = `@whiskeysockets/baileys`; `latest` = `7.0.0-rc14` (2026-07-29), `legacy` = `6.7.24`. Avoid the many unofficial forks (supply-chain risk).
- rc12 fixed a message-spoofing vulnerability → use ≥ 6.7.22 or ≥ rc12. rc11 pinned libsignal and fixed a WASM issue for CPUs without SIMD. rc10 was the biggest release since the fork (ESM, new WAProto).
- Maintenance is active but with gaps; no stable 7.0.0 yet.
- v7 breaking changes: Node ≥ 20, ESM, new types, LID identity system (new auth key types – expect re-pairing when migrating from v6).
- Recommendation: pin 7.0.0-rc14, plan an ESM build, always persist the full auth state.

## 2. Ban risk (personal use)
No documented ban wave for purely personal, non-bulk use found; no official trigger list. Detection is heuristic. **Main risk:** your main account. Guides advise a second number; we accept the risk.
Commonly cited triggers: bulk/identical messages, messaging strangers, new/VoIP numbers, many group actions, reconnect loops/frequent re-pairing, datacenter IPs, robotic timing, error signals (403, 401, 463, bad-MAC).
Tips: persist auth atomically · only write to existing contacts, no broadcast features · small random delays + rate limit · backoff on reconnect, never auto re-pair on 401 · keep the connection long-lived (foreground service) · run on home/mobile IP · no exotic fork features · fixed browser identity · `markOnlineOnConnect: false` · keep a backup of your data.

## 3. Pairing-code login
- 2026: a passkey ("Shortcake") linking flow may cause error 428/timeouts when linking (Baileys issue #2672); workarounds are anecdotal. Plan a fallback and test with a second account first.
- **515** after pairing is normal: persist creds, reconnect once, don't request a new code.
- Code only when `creds.registered` is false, digits only with country code, request only after the socket is ready, don't retry quickly.
- Race condition when writing `creds.json` → serialize and write atomically.

## 4. Baileys on Android
A nodejs-mobile approach is technically natural (embedded Node in a foreground service, IPC via socket). Risks: old Node version, native deps (`sharp`), Doze/battery. Alternative: run Baileys on a home server and use the app as a client.
