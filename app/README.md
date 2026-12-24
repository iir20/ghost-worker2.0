# GHOST//WORKER (v3.0)

> **A local-first Android AI agent (Kotlin / Jetpack Compose M3) built for Nothing Phone 3a (8GB/256GB, Snapdragon 7s Gen 3).**
> Turns a local **Qwen2.5-1.5B-Instruct Q4_K_M GGUF** file into an honest, inspectable, approval-gated companion (**Jarvis**) with memory, curiosity, structured thinking, voice, sandbox tools, file intelligence, opt-in web search, and owner-controlled **v3 App Automation**.

---

## Vision & IdentityCore
- **Name:** Jarvis inside **GHOST//WORKER** (single source of truth: `IdentityCore`).
- **Owner & Device:** Built by Ratul for Nothing Phone 3a (local-first; not created by Anthropic, OpenAI, Microsoft, or Google).
- **Brain:** `Qwen2.5-1.5B-Instruct-Q4_K_M.gguf` running locally on CPU/RAM via ARM64 `llama.cpp` JNI (`fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`).
- **Honesty Principle:** Never claims consciousness, feelings, a soul, smart-home control, fake `"(Music starts playing)"` playback, silent rewrites, or live internet data when Online Search is OFF. Every tool/automation action requires a real receipt.

---

## Architecture (v3.0)

```text
User Input (Text / Bangla / Banglish / Typo-tolerant / Voice STT Preview)
          │
          ▼
   ┌──────────────┐
   │  ChatRouter  │  (deterministic-first, follow-up state machine, confidence-ordered)
   └──────┬───────┘
          ├── APP_AUTOMATION (v3)                   ──▶ AppAutomationEngine + GhostAccessibilityService
          │   • Proven specific flows FIRST:            Facebook Draft/Post, YouTube Search+Play, YouTube Shorts Watcher,
          │                                             WhatsApp/Messenger Recipient+Draft, Chrome Search, CapCut Slideshow,
          │                                             Free Fire Menu-Only (no botting/aiming!)
          │   • Generic any-app fallback SECOND:        Fuzzy app matching + scroll retry (max 2) + live node choices
          │   • Teach-a-Flow Recipes:                   Record non-sensitive steps, replay with STOP guard (Room v6)
          ├── IDENTITY / CAPABILITY / GAP_ANALYSIS  ──▶ IdentityCore + CapabilityUpdatesEngine (v3)
          ├── THINK / DEEP_THINK                    ──▶ ThinkingSystem (Self-Questions + Critic Pass + Thermal/Battery Guard)
          ├── INTROSPECTION                         ──▶ ThoughtLog + SelfStateSnapshot (NOT feelings) + Night Consolidation
          ├── CURIOSITY / MEMORY                    ──▶ CuriosityEngine (12 topics, EN/Banglish auto-save, Room DB)
          ├── DETERMINISTIC / TERMINAL / SKILLS     ──▶ JarvisCoordinator + SandboxTerminalRunner + SkillEngine (Lane A/B)
          ├── ONLINE_SEARCH (opt-in, OFF default)   ──▶ WebSearchEngine (Keystore-encrypted keys + DDG Lite + Wikipedia, cited URLs)
          └── CHAT (local GGUF inference)           ──▶ LocalLlamaProvider + ActionGrounding Post-Guard (blocks fake playback/actions)

Persistence: Room DB v6 (safe migrations 1→2→3→4→5→6, zero data loss) + DataStore prefs + Android Keystore AES-GCM-256
Security:    Guardian L0–L4 approval gates, real-field sensitive-screen stop, platform BiometricPrompt, local voiceprint heuristic
```

---

## Capabilities & Verification Status (24 Dec 2026 — v3.0)

> Verification states are strictly separate: `PROVEN ON DEVICE` (Nothing Phone 3a), `UNIT TESTED` (JVM/Robolectric), `BUILT` (compiles, UI pending device check), `PLANNED`.

| Capability | Category | Status | On-Device (Nothing Phone 3a) |
| :--- | :--- | :--- | :--- |
| **Local GGUF Chat & Memory** | CAN | `PROVEN ON DEVICE` | Baseline verified (`fa=AUTO`, `b/ub=16/16`, `thr=4`, `ctx=1024`) |
| **Facebook Draft (stops before Post)** | CAN | `PROVEN ON DEVICE` | Draft typed & stopped awaiting approval on Nothing Phone 3a |
| **YouTube Search Submit** | CAN | `PROVEN ON DEVICE` | Search submitted `DONE` on Nothing Phone 3a |
| **YouTube Play-First (strips `"then play it"`)** | CAN | `UNIT TESTED` | Live video tap & player verification `NOT VERIFIED` |
| **YouTube Shorts Watcher (count/interval, no auto-likes)** | CAN | `UNIT TESTED` | Live swipe loop & end detection `NOT VERIFIED` |
| **WhatsApp/Messenger Recipient+Draft Split & Chat Preview Fix** | CAN | `UNIT TESTED` | Fixed `'verification code'` false-stop on chat previews; live recipient tap `NOT VERIFIED` |
| **Chrome Typo Search (`crome→Chrome`)** | CAN | `UNIT TESTED` | Live Chrome submit `NOT VERIFIED` |
| **CapCut Slideshow (owner photo pick + export approval)** | CAN | `UNIT TESTED` | Live CapCut UI node taps `NOT VERIFIED` |
| **Free Fire Menu-Only Honesty Limit** | LIMITED | `UNIT TESTED` | NO auto-aim/play/bot (ToS/anti-cheat safe); live canvas node check `NOT VERIFIED` |
| **Generic Any-App Fallback + Live Node Choices** | CAN | `UNIT TESTED` | Live third-party apps `NOT VERIFIED` |
| **Follow-Up State Machine & Fake Music-Claim Guard** | CAN | `UNIT TESTED` | Blocks `"(Music starts playing)"`; routes `approve`/`start`/`where music plays`/`first one` |
| **Teach-a-Flow Recipe Recorder (Room v5→v6)** | CAN | `UNIT TESTED` | Live event recording & replay `NOT VERIFIED` |
| **Animated Jarvis Orb + Outside-App Floating Orb** | CAN | `BUILT` | Overlay bubble & battery impact `NOT VERIFIED` |
| **Owner-Only `BiometricPrompt` + Local Voiceprint Heuristic** | CAN | `UNIT TESTED` | Platform API 28+ prompt (no cloud upload, no stored face data); hardware & mic accuracy `NOT VERIFIED` |
| **Consciousness / Feelings / Soul / Game Botting** | CANNOT | Honest refusal | Explicitly blocked |

---

## Permissions Table (Honest & Owner-Controlled)

| Permission / Service | Type | Purpose & Safety |
| :--- | :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Normal | **Strictly for opt-in Online Search (OFF by default).** Zero network traffic while OFF; personal memories never leave the device. |
| `BIND_ACCESSIBILITY_SERVICE` (`GhostAccessibilityService`) | Owner-enabled | **App Automation v3.** Reads screen nodes locally, ignores own package, hard-blocks banking/payment packages, auto-stops on real password/editable OTP fields (never passive WhatsApp chat previews), requires approval before Post/Send/Export. |
| `SYSTEM_ALERT_WINDOW` | Optional owner-enabled | Emergency STOP overlay + optional floating `'J'` Jarvis orb bubble. |
| `USE_BIOMETRIC` | Normal | Platform `BiometricPrompt` owner verification for sensitive actions (zero cloud upload, zero stored face data). |
| `RECORD_AUDIO` | Runtime (on tap) | Push-to-Talk mic with editable transcript preview before send. |
| `POST_NOTIFICATIONS` | Runtime (API 33+) | Background scan and workflow alerts. |
| `MANAGE_EXTERNAL_STORAGE` | Special (Optional) | ZArchiver-style storage scan (SAF multi-folder always works as fallback). |
| `SET_ALARM` | Normal | Opens system Clock alarm intent. |

---

## Model Setup & Build / CI
1. Download **Qwen2.5-1.5B-Instruct-Q4_K_M.gguf** from Hugging Face.
2. In app: **Install / Verify** → pick `.gguf`. Proven defaults: `fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`.
3. **CI / Native `.so`:** ARM64 `libghost_llama.so` builds in GitHub Actions (`.github/workflows/android.yml`).
4. **Unit Tests:** `./gradlew :app:testDebugUnitTest` (JVM + Robolectric; no emulator/ADB required).

---

## v3.0 Owner Acceptance Checklist (Nothing Phone 3a)
- [ ] `"sada by minar then play it"` → clean query, taps first non-ad video, player status verified
- [ ] `"where music plays"` / `"play music"` / `"approve"` / `"start"` / `"first one"` → real player/plan response, ZERO fake `"(Music starts playing)"`
- [ ] `"message to ammu text is hello"` → splits recipient `ammu` & draft `hello`, does NOT false-stop on chat previews containing `"verification code"`
- [ ] `"open crome search sada by miner song"` → routes to Chrome search plan & executes
- [ ] `"open YouTube select Shorts, watch 5 shorts"` → swipes cleanly, zero auto-likes, stops via STOP button
- [ ] `"open CapCut select photo make slideshow"` → zero silent gallery upload, holds before Export
- [ ] `"open Free Fire start matchmaking"` → menu-only honesty message (zero botting)
- [ ] Teach-a-Flow: record steps, save recipe, survive app restart (Room v6), replay & delete
- [ ] Floating Jarvis Orb toggle + `BiometricPrompt` test on Nothing Phone 3a

---
*Version: **v3.0.0** · Date: 24 December 2026 · License: MIT / Apache 2.0*

