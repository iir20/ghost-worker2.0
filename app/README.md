# GHOST//WORKER (v2.0)

> **A local-first Android AI agent (Kotlin / Jetpack Compose M3) built for Nothing Phone 3a (8GB/256GB, Snapdragon 7s Gen 3).**
> Turns a local **Qwen2.5-1.5B-Instruct Q4_K_M GGUF** file into an honest, inspectable, approval-gated companion (**Jarvis**) with memory, curiosity, structured thinking, voice, sandbox tools, file intelligence, opt-in web search, and owner-controlled app automation.

---

## Vision & IdentityCore
- **Name:** Jarvis inside **GHOST//WORKER** (single source of truth: `IdentityCore`).
- **Owner & Device:** Built by Ratul for Nothing Phone 3a (local-first; not created by Anthropic, OpenAI, Microsoft, or Google).
- **Brain:** `Qwen2.5-1.5B-Instruct-Q4_K_M.gguf` running locally on CPU/RAM via ARM64 `llama.cpp` JNI (`fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`).
- **Honesty Principle:** Never claims consciousness, feelings, a soul, smart-home control, silent rewrites, or live internet data when Online Search is OFF. Every tool action requires a real receipt.

---

## Architecture (v2.0)

```text
User Input (Text / Bangla / Banglish / Voice STT Preview)
          │
          ▼
   ┌──────────────┐
   │  ChatRouter  │  (deterministic-first, confidence-ordered)
   └──────┬───────┘
          ├── IDENTITY / CAPABILITY / GAP_ANALYSIS  ──▶ IdentityCore + CapabilityUpdatesEngine (v3)
          ├── THINK / DEEP_THINK                    ──▶ ThinkingSystem (Self-Questions + Critic Pass + Thermal/Battery Guard)
          ├── INTROSPECTION                         ──▶ ThoughtLog + SelfStateSnapshot (NOT feelings) + Night Consolidation
          ├── APP_AUTOMATION                        ──▶ AppAutomationEngine + GhostAccessibilityService (Owner-Enabled, Sensitive-Screen Stop)
          ├── CURIOSITY / MEMORY                    ──▶ CuriosityEngine (12 topics, EN/Banglish auto-save, Room DB)
          ├── DETERMINISTIC / TERMINAL / SKILLS     ──▶ JarvisCoordinator + SandboxTerminalRunner + SkillEngine (Lane A/B)
          ├── ONLINE_SEARCH (opt-in, OFF default)   ──▶ WebSearchEngine (Keystore-encrypted keys + DDG Lite + Wikipedia, cited URLs)
          └── CHAT (local GGUF inference)           ──▶ LocalLlamaProvider + ActionGrounding Post-Guard (no hallucinated actions/claims)

Persistence: Room DB v5 (safe migrations 1→2→3→4→5, zero data loss) + DataStore prefs + Android Keystore AES-GCM-256
Security:    Guardian L0–L4 approval gates, sensitive-screen auto-stop, per-app allow/deny policy, SHA-256 pack verification
```

---

## Capabilities & Verification Status (24 Dec 2026 — v2.0)

> Verification states are kept strictly separate: `PROVEN ON DEVICE` (Nothing Phone 3a baseline), `UNIT TESTED` (JVM/Robolectric), `BUILT` (compiles, UI pending device check), `PLANNED` (not bundled yet).

| Capability | Category | Status | On-Device (Nothing Phone 3a) |
| :--- | :--- | :--- | :--- |
| **Local GGUF Chat & Memory** | CAN | `PROVEN ON DEVICE` *(baseline)* | Baseline verified (RAW `10.5 tok/s`, TTFT `180ms`) |
| **Organise Music by Language** | CAN | `PROVEN ON DEVICE` *(baseline)* | Verified on `Download/snaptube/snaptube audio` |
| **SAF & Overlap Handling** | CAN | `PROVEN ON DEVICE` *(baseline)* | Canonical dedupe across mirror roots |
| **Voice Jarvis (Male TTS & STT)** | CAN | `PROVEN ON DEVICE` *(baseline)* | Male prosody + script sanitizer; editable STT preview `NOT VERIFIED` |
| **Sandbox Terminal (`open terminal`, `terminal ls`)** | CAN | `UNIT TESTED` | Baseline screen proven; new `terminal ls` & `open terminal` routing `NOT VERIFIED` |
| **IdentityCore & Gap Analysis (EN/BN/Banglish)** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Thinking Engine v2 (`FAST`/`THINK`/`DEEP_THINK` + Critic Pass)** | CAN | `UNIT TESTED` | Collapsible card + thermal/battery guard `NOT VERIFIED` |
| **Consciousness-Honest Thoughts & Standing Goals** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Curiosity (12 topics, EN/Banglish auto-save, restart recall)** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Lane A/B Skills Builder, Enable/Disable, Delete, Stats** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Capability Updates v3 (Health Check + SHA-256 Pack)** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Opt-In Online Search (OFF by default)** | CAN (opt-in) | `UNIT TESTED` | Live Bangladesh network reachability `NOT VERIFIED` |
| **App Automation (FB/WA/Messenger/YT, approval + STOP)** | CAN (needs toggle) | `UNIT TESTED` | Accessibility + Overlay live taps `NOT VERIFIED` |
| **File Intelligence (Storage X-ray, Smart Rename, APK Finder)** | CAN | `UNIT TESTED` | `NOT VERIFIED` |
| **Room Safe Migrations (1→2→3→4→5)** | CORE | `UNIT TESTED` | Live upgrade on device `NOT VERIFIED` |
| **Consciousness / Feelings / Soul** | CANNOT | Honest refusal | Offers Reflection skill instead |
| **Smart-Home Control / Silent Calls or SMS** | CANNOT | Gap card / L4 block | No integration; Dialer/SMS open confirmation UI only |
| **Video Editing / Local Image Gen / Vision OCR** | CANNOT (yet) | `PLANNED` | Needs Lane B native runtime (Media3/FFmpeg / ML Kit / mmproj) |
| **Silent Core Self-Rewrite** | CANNOT | Lane B only | Requires patch proposal + CI build + owner install |

---

## Permissions Table (Honest & Owner-Controlled)

| Permission / Service | Type | Purpose & Safety |
| :--- | :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Normal | **Strictly for opt-in Online Search (OFF by default).** Zero network traffic while OFF; personal memories never leave the device. |
| `BIND_ACCESSIBILITY_SERVICE` (`GhostAccessibilityService`) | Owner-enabled | **Phase 3 App Automation only.** Reads screen nodes locally, hard-blocks banking/payment packages (bKash, Nagad, PayPal, etc.), auto-stops on password/OTP/PIN fields, requires owner approval before Post/Send. |
| `SYSTEM_ALERT_WINDOW` | Optional owner-enabled | Floating emergency STOP overlay during live app automation. |
| `RECORD_AUDIO` | Runtime (on tap) | Requested only when tapping Push-to-Talk mic; shows editable transcript before send. |
| `POST_NOTIFICATIONS` | Runtime (API 33+) | Background scan and workflow alerts. |
| `MANAGE_EXTERNAL_STORAGE` | Special (Optional) | ZArchiver-style storage scan for sideloaded personal builds (SAF multi-folder always works as fallback). |
| `SET_ALARM` | Normal | Opens system Clock alarm intent. |

---

## Privacy & Safety Rules
1. **No Receipt, No Claim:** Free-chat replies cannot claim device actions, live web results, learning new weights, cloud CPU denial, or sentience (`ActionGrounding` blocks & logs them).
2. **Owner Approval Everywhere:** File moves/renames/deletes, skill edits, online search, and external app posts/messages require explicit approval.
3. **Sensitive-Screen Hard Stop:** Password fields, OTP/PIN prompts, Settings, and banking apps automatically halt automation.
4. **Encrypted Optional Keys:** Search provider API keys (Brave/Tavily/Serper) stay encrypted via Android Keystore AES-GCM-256.
5. **Local Backups:** Full JSON backup/restore (`ghostworker_backup.json`) and SHA-256 verified capability packs (`ghostworker_cap_pack.json`).

---

## Model Setup & Build / CI
1. Download **Qwen2.5-1.5B-Instruct-Q4_K_M.gguf** from Hugging Face.
2. In app: **Install / Verify** → pick `.gguf` (or copy to app-private storage). Defaults: `fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`.
3. **CI / Native `.so`:** ARM64 `libghost_llama.so` builds in GitHub Actions (`.github/workflows/android.yml`), not in lightweight cloud containers without NDK.
4. **Unit Tests:** `./gradlew :app:testDebugUnitTest` (JVM + Robolectric SDK 36; no emulator/ADB required).

---

## Final Acceptance Checklist (Owner Device — Nothing Phone 3a)
- [ ] Identity & creator EN/Bangla/Banglish (`who are you`, `তুমি কে`, `ke baniyeche`)
- [ ] `think deeply: organize my downloads` → collapsible card + Critic Pass + saved in Thought Log
- [ ] `ki bhabo` / `chetona ache` → real thought log & honest non-sentience state
- [ ] Curiosity save/recall after full app restart
- [ ] Opt-in web search ON → real cited URLs + `ONLINE SOURCE` badge (BD network)
- [ ] `open terminal` opens screen; `terminal ls` prints real sandbox listing
- [ ] `post on facebook: ...` approval flow + Accessibility/Overlay toggle + STOP button
- [ ] Male voice audition & verdict
- [ ] Capability Updates v3 health check + SHA-256 pack export/import

---

## Roadmap
- On-device verification pass of v2.0 acceptance checklist on Nothing Phone 3a.
- Lane B optional vision/OCR module (ML Kit or mmproj via Android Photo Picker — zero broad media permissions).
- Optional foreground floating STOP bubble service tied to live `GhostAccessibilityService` execution loop.
- Exported Room JSON schema snapshots + automated CI migration checks.

---
*Version: **v2.0.0** · Date: 24 December 2026 · License: MIT / Apache 2.0*
