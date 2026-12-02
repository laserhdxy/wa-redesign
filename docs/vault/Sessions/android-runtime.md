# Log: android-runtime (Phase 1 part B)

`spikes/android-runtime/` – test APK to prove Baileys runs on Android.

## Summary
| Item | Result |
|---|---|
| **nodejs-mobile v18.20.4** (libnode.so via JNI) | ✅ Baileys 7.0.0-rc14 reaches `connection.update` with `qr` after 1.2 s |
| Own Node binary as subprocess | ⏸ not needed (escape hatch) |
| Bridge app ↔ JS | ✅ **Unix domain socket** in the private app dir, JSON lines |
| Background / screen off | ✅ runs on (but USB was plugged in → real Doze test pending) |
| APK size | 19.6 MB (arm64 only): libnode 15.4 MB packed, JS zip 3.1 MB |
| RAM of Node process | ~87 MB PSS in QR state |

## Bridge recommendation
Unix socket + JSON lines: works across processes, independent of the runtime, private (other apps can't connect, unlike localhost TCP).

## Pitfalls
1. Baileys 7 officially needs Node ≥ 20; nodejs-mobile has 18.20.4 → works with 2 polyfills, may break with updates.
2. Polyfill 1: `globalThis.crypto` (set `webcrypto` before importing Baileys; hence `boot.mjs`).
3. Polyfill 2: nodejs-mobile has **no ICU** → `TextDecoder('utf-8', {fatal:true})` throws; replace with a `buffer.isUtf8` check. `Intl` is limited → format dates in Kotlin.
4. `libnode.so` is only 4 KB-aligned (16 KB pages fail; Play requires 16 KB).
5. Node can start **once per process** → service in its own process; START_STICKY can cause crash loops → add a crash brake.
6. Exclude `sharp`/`@img` (useless on Android) when packing → no thumbnail generation in Baileys.

## Alternatives if Node 18 is not enough
Own Node ≥ 20 arm64 binary in `jniLibs` as subprocess (favorite) · bundle/transpile Baileys (only helps syntax) · localhost HTTP bridge (weaker; needs a token).
