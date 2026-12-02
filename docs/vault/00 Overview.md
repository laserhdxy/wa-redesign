# WA Redesign – Overview

> Start page: where we are, what runs, what is next. (English, condensed copy of the original German vault; private data removed.)

## Status (2026-12-01)
- **Phase:** 4 – public GitHub release **alpha2.3** (English UI, updater, Customize, docs).
- **Done:** Phase 1 feasibility, beta app, design, alpha features (16/16 + feedback round 2).
- **Open:** overnight test 2 (without USB) with wake lock + 405 fix; battery measurement.

## Phase 1 results
| Test | Result |
|---|---|
| 8-digit code login | ✅ worked on first try; cause of an earlier failed attempt found |
| Chat list | ✅ several hundred chats, names via LID mapping |
| Send message | ✅ |
| Profile pictures | ✅ (cache them, URLs expire) |
| Receive voice note | ✅ fresh / ⚠️ old (weeks) not yet |
| Send voice note | ✅ with waveform |
| Baileys on the phone | ✅ 19.6 MB APK, runs in background |
| Battery/Doze without USB | ⏳ see overnight test |

## Notes
[[01 Plan]] · [[02 Decisions]] · [[03 Open Questions]] · [[04 Design]] · `Sessions/` (one log per sub-session) · `Research/`

## Sessions
| Session | Task | Folder | Status |
|---|---|---|---|
| backend-pc | Baileys on PC: login, send, avatars, voice notes | `spikes/backend-pc/` | ✅ [[Sessions/backend-pc]] |
| android-runtime | Baileys in a test APK | `spikes/android-runtime/` | ✅ [[Sessions/android-runtime]] |
| app-beta | First real app, backend fully on the phone | `app/` | ✅ [[Sessions/app-beta]] |
| design | Interactive mock-ups + design spec | `design/` | ✅ [[Sessions/design]] |
| alpha-apk | Features + fixes | `app/` | ✅ [[Sessions/alpha-apk]] |
| alpha-2-3 | English UI, updater, Customize, demo mode | `app/` | 🔄 |
| repo-docs | README, docs, English vault, .gitignore | root, `docs/` | 🔄 |
| feature-research | Feature research | – | ✅ [[Research/Feature ideas]] |
| research agent | Baileys status + ban risk | – | ✅ [[Research/Baileys status and ban risk]] |

## Test device
Recent Android phone, connected via ADB. Dev PC: Node 24, JDK 21, Android SDK.
