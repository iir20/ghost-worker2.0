# GHOST//WORKER

> **Offline-first, native Android (Kotlin / Jetpack Compose M3) AI file agent and local LLM companion for Nothing Phone 3a (8GB/256GB, Snapdragon 7s Gen 3).**

---

## What It Is
GHOST//WORKER is a local-first intelligence agent. All AI inference runs strictly on-device via the embedded ARM64-v8a `llama.cpp` JNI runtime (**Qwen2.5-1.5B-Instruct Q4_K_M**). Network permissions (`INTERNET`, `ACCESS_NETWORK_STATE`) are included **strictly for the owner-controlled, opt-in Online Search toggle (OFF by default)** — with zero cloud AI, zero telemetry, and zero background traffic when OFF. File management uses Storage Access Framework (SAF) multi-folder trees, MediaStore, and optional `MANAGE_EXTERNAL_STORAGE` for sideloaded personal power-user builds.

---

## Proven Engine Defaults & Architecture
- **Inference Engine:** `llama.cpp v1.2.0` (armv8.2-a + dotprod), proven active defaults `fa=AUTO (-1)`, `b/ub=16/16`, `thr=4`, `ctx=1024`. Prior Nothing Phone 3a baseline: RAW completion `10.5 tok/s`, TTFT `180ms`.
- **Core Modules:** Home, Files, Brain, Workflows, Memory, Activity/Log, Skills, Terminal, Self-Report, Config.
- **Security & Approval:** Guardian L0–L4 authorization gates, strict Action Grounding ("no receipt, no action claim"), Android Keystore AES-GCM-256 encrypted storage for optional search API keys (`SecureKeyStore`), and SAF path overlap deduplication (1000 double-counted mirror files collapsed to 575 unique).
- **Voice Jarvis:** Natural male voice preference (`en-GB` preferred, pitch `0.85`, rate `0.95`), script-aware text sanitizer (Bangla Unicode runs separated from English phonemes), push-to-talk on-device STT, and voice audition/verdict system.

---

## Features & Verification Status (Updated 23 Dec 2026)

| Feature | Status | Notes |
| :--- | :--- | :--- |
| **Local GGUF Chat & Memory** | `PROVEN ON DEVICE` *(baseline)* | Qwen2.5-1.5B-Instruct Q4_K_M, strict ChatML template, source/date memory recall. |
| **Organise Music by Language** | `PROVEN ON DEVICE` *(baseline)* | Scans `Download/snaptube/snaptube audio`, classifies into `Bangla / English / Hindi / Unknown`. |
| **SAF & Overlap Handling** | `PROVEN ON DEVICE` *(baseline)* | Subtree auth matching, canonical deduplication across overlapping mirrors, 0 false duplicates. |
| **Voice Jarvis (TTS & STT)** | `PROVEN ON DEVICE` *(baseline)* | Natural male prosody, script splitter, push-to-talk on-device speech recognition. |
| **Terminal Sandbox** | `PROVEN ON DEVICE` *(baseline)* | Allow-listed shell commands, approval queue, terminal log inspection. |
| **Capability Honesty & Identity (EN/BN/Banglish)** | `PENDING ON-DEVICE VERIFICATION` | Tool-derived `CapabilityRegistry`, deterministic identity/creator/origin/model (`Qwen2.5-1.5B-Instruct`), self-update/terminal/skills CTA buttons. Covered by JVM unit tests (`CapabilityHonestyTest`). |
| **Action Grounding & Offline Claim Guard** | `PENDING ON-DEVICE VERIFICATION` | Blocks placeholder leaks (`[insert ...]`), wrong origins (Microsoft/Anthropic/OpenAI/Google/Meta), human claims, false capability denials, fabricated URLs without receipt, and false web/smart-home/email claims; logs `ACTION_GUARD` events for reflection. |
| **Deterministic Device Facts & Follow-Up Context** | `PENDING ON-DEVICE VERIFICATION` | Real `Build.MODEL`, date/time (`Asia/Dhaka` / device TZ), battery/health, storage, RAM, Android/app version. Keeps last 2 messages verbatim for follow-ups (`why`, `kno`, `then?`). Memory injected only when relevant. |
| **Curiosity Flow (12 Deep Topics)** | `PENDING ON-DEVICE VERIFICATION` | One contextual question at a time, auto-saves chat personal facts (`source=curiosity`), deletable `MEMORY SAVED` card, truthful profile summary admitting unknowns. |
| **Opt-In Online Search (OFF by Default)** | `PENDING ON-DEVICE VERIFICATION` | Toggle in CONFIG with EN/BN confirmation dialog. Provider chain: optional Keystore-encrypted keys (Brave/Tavily/Serper) → DuckDuckGo Lite → Wikipedia API (`en`/`bn`). Top-3 page readable excerpt with paywall note, cache (`CACHED` + timestamp), deletable history, strict `[1][2]` URL verification, `ONLINE SOURCE` badge. **Live Bangladesh network reachability requires on-device testing.** |
| **Offline Skills Pack** | `PENDING ON-DEVICE VERIFICATION` | Timer, world clock, offline solar prayer times (owner-selectable location), Bongabdo Bangla date, notes, to-do, taka expense tracker, habits, clipboard vault, recursive-descent calculator, unit converter (refuses live currency offline), battery health, sensors, torch SOS, approval-gated dial/SMS/calendar/share intents. |
| **File Intelligence** | `PENDING ON-DEVICE VERIFICATION` | Storage X-ray, Smart Rename preview (cleans SnapTube/YouTube clutter), music playlists by language folder, APK finder, pure-Kotlin zip/unzip helpers (with zip-slip protection). |

---

## Recent Fixes — 23 Dec 2026 (Owner Evidence Remediation)

| Issue Observed (Nothing Phone 3a, 23 Dec 2026) | Root Cause | Fix Applied | Verification |
| :--- | :--- | :--- | :--- |
| "what can you do for me" / "can you search in web" invented web search & smart-home | Capability questions fell through to free chat | Deterministic `CapabilityRegistry` derived from `JarvisToolRegistry` + `ActionGrounding` false-claim blocker | Unit tested · Needs on-device check |
| "device model" / "today's date" returned web claim or `[insert today's date]` | Missing `JarvisCoordinator` branches for `device_model`, `current_date`, etc. | Real `Build`, timezone-aware clock, `BatteryManager`, `StatFs` handlers + bracket-placeholder guard | Unit tested · Needs on-device check |
| "why" after date forgot previous answer | Context trimmer dropped prior `DETERMINISTIC` answer | Last 2 history messages anchored verbatim including `DETERMINISTIC`/`CAPABILITY`/`IDENTITY` roles | Unit tested · Needs on-device check |
| Bangla "তুমি কে" / creator / origin hallucinated | Identity phrases fell through to smalltalk/chat | Deterministic EN/BN/Banglish identity, creator (dynamic `owner_name`), model (`Qwen2.5-1.5B-Instruct`), and limitations handlers + guard | Unit tested · Needs on-device check |
| Irrelevant `MEMORY USED` pill & slow chat prefix | Loose memory selection & verbose system prompt | Strict relevance gating; compact `< 60`-token system prompt | Unit tested · Needs on-device check |

---

## Multi-Phase Upgrade Status (v1.2.0 — 23 Dec 2026)

| Phase | Scope | Status | On-Device |
| :--- | :--- | :--- | :--- |
| **Phase 0 — Identity Core** | Single-source `IdentityCore`, EN/BN/Banglish self/runtime/CPU/APK answers, Gap Analysis cards | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 1 — Chat Interface** | Context/memory/online/lang/`A+` bar, TTFT/tok/s readout, Copy/Retry/Regenerate/Edit/Wrong-Route chips, editable STT transcript preview | `BUILT` | `NOT VERIFIED` |
| **Phase 2 — Hallucination Reduction** | `false_learning`, `smart_speaker_boilerplate`, `cpu_denial`, `consciousness_claim` guards; `review_history`, `scan_photo`, `write about myself`, `who is X` routing | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 3 — Curiosity Improvement** | 12 topics, skips known keys, EN + Banglish fact auto-save (`ami ... bhalobashi`), profile summary, daily brief preference | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 4 — Self-Improvement / Skills** | Lane A/B builder dialog, `"tool lagbe"` missing-tool honesty, consciousness skill refusal, enable/disable/delete/stats UI | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 5 — Capability Updates System** | Versioned registry, health check removing broken caps, once-only new-build card, optional toggles, SHA-256 JSON pack export/import | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 6 — Consciousness + Thoughts** | Honest non-sentience, inspectable/deletable `ThoughtLogEntity`, `SelfStateSnapshot` (NOT feelings), `StandingGoalEntity`, night consolidation (off by default) | `UNIT TESTED` | `NOT VERIFIED` |
| **Phase 6B — Thinking System** | `FAST` vs `DEEP THINK` 8-step planner, options + trade-offs, confidence scoring, thermal (`>=42°C`) & battery (`<=15%`) guard using live battery telemetry | `UNIT TESTED` | `NOT VERIFIED` |

---

## Model Setup
1. Download official GGUF: **Qwen2.5-1.5B-Instruct-Q4_K_M.gguf** from Hugging Face.
2. In app, tap **Install / Verify**, pick the `.gguf` file (or copy to app-private storage).
3. Proven default inference config: `fa=AUTO (-1)`, batch/ubatch `16/16`, threads `4`, context `1024`.

---

## Permissions Table

| Permission | Type | Why It Is Requested |
| :--- | :--- | :--- |
| `INTERNET` | Normal (Install-time) | **Opt-in Online Search only (OFF by default).** Zero requests leave the device while the Online Search toggle in CONFIG is OFF. |
| `ACCESS_NETWORK_STATE` | Normal (Install-time) | Checks connectivity / airplane mode before attempting an opt-in web search. |
| `POST_NOTIFICATIONS` | Runtime (API 33+) | Optional notifications when background or pending workflow execution completes. |
| `RECORD_AUDIO` | Dangerous (Runtime) | Requested *only* when you tap the push-to-talk mic button. |
| `MANAGE_EXTERNAL_STORAGE` | Special (Optional) | ZArchiver-style All Files Access for power-user shared storage scans (SAF multi-folder always active as fallback). |

---

## Safety & Honesty Rules
1. **No Action Claim Without Receipt:** Free-chat generation cannot promise or claim device changes, web searches, or URLs without a verified tool/online receipt.
2. **Explicit Approval:** No file moves, renames, deletes, skill edits, or dial/SMS/calendar intents occur without owner approval.
3. **Duplicate Protection:** Overlapping root mirrors are excluded from duplicate deletion proposals.
4. **Local Privacy by Default:** All AI inference, memory, Room v4 database, logs, and file scans stay 100% on-device. When Online Search is explicitly turned ON, only the sanitized search query is sent (never owner memories), and optional provider API keys are stored encrypted via Android Keystore AES-GCM-256.

---
*Date: 23 December 2026 · Version 1.2.0 · License: MIT / Apache 2.0*
