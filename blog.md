# Engineering Voxtally: Building a Voice-Driven MTG Life Tracker with On-Device Gemini Nano

An architectural retro and technical outline on building a zero-latency, voice-driven Magic: The Gathering Commander life tracker using Android AICore, on-device Gemini Nano, streaming DSL compilation, and deterministic state reducers.

---

## 1. Why `@Generable` Structured JSON was Too Slow
- **The Initial Approach:** Started with Google ML Kit's structured schema compiler (`@Generable` annotated data classes with KSP generating guided decoding schemas).
- **The Bottleneck:**
  - JSON schema constraints on on-device 3B/4B models add substantial decoding overhead.
  - Generating redundant JSON keys (`{"action": "modify_life", "target": "Chris", "amount": -3}`) consumes dozens of precious output tokens.
  - On an on-device NPU/EdgeTPU, token generation speed directly dictates perceived UI latency. A 40-token JSON response created noticeable lag at the game table.
- **The Solution:** Ditch JSON entirely in favor of an ultra-compact pipe-delimited domain-specific language (DSL).

---

## 2. Ultra-Compact DSL Design (`ACT|TGT|VAL`)
- **Token-Minimal Syntax:**
  - Format: `ACT|TGT|VAL` (e.g. `DMG|S|3`, `GN|P2|5`, `CMD|P4>S|10`, `PSN|P3|2`).
  - Actions: 3-letter codes (`DMG`, `GN`, `SET`, `HLV`, `DBL`, `PSN`, `CMD`).
  - Targets: 1-2 character codes (`S` = speaker, `OPP` = opponents, `ALL` = everyone, `P1..Pn` = indexed players).
- **Extreme Prompt Optimization:**
  - Cut the system prompt down to the bare minimum schema definition and 10 compact examples.
  - Set `temperature = 0.0` to force greedy, deterministic decoding.
  - Appended a completion trigger `\nDSL:` to the input prompt so Nano begins emitting DSL syntax on token #1 rather than generating conversational preambles (e.g. *"Sure, I'll update the life totals..."*).
  - Reduced total output token count from ~40 tokens to ~3–5 tokens per utterance (~10x faster generation).

---

## 3. Streaming for Instant Perceived Performance
- **Streaming Execution (`generateContentStream`):**
  - Instead of waiting for full generation to complete, process output tokens incrementally as they stream from the NPU.
  - Built an incremental buffer parser (`DslStreamParser`) that scans for complete `ACT|TGT|VAL` expressions while chunks are arriving.
- **Immediate UI Feedback:** Life totals and commander damage decrement in real-time as the model finishes generating the target and number, dropping time-to-first-action below 200ms.

---

## 4. Separation of Concerns: AI for Extraction, Kotlin for Arithmetic
- **Never Trust an LLM with Math:**
  - Language models are notorious for subtle arithmetic mistakes (especially halving life, negative sign flips, or compound Commander damage).
  - The AI is treated strictly as an **entity and intent extractor**:
    - Spoken: *"Sarah's commander hits me for 7"*
    - AI Output: `CMD|P2>S|7` (Source: Player 2, Target: Speaker, Amount: 7)
- **Pure Kotlin Reducer Math:**
  - A deterministic Kotlin reducer handles all state mutations:
    - Decrementing player life total: `life - 7`
    - Accumulating commander damage: `player.commanderDamage[P2] + 7`
    - Halving life: `floor(life / 2.0)`
    - Poison counters: `poison + amount`
  - Zero hallucinations or math errors in the game state.

---

## 5. MVI Architecture & The Power of Instant Undo
- **Why Undo Was Built on Day 1:**
  - Voice recognition in loud board game rooms is inherently imperfect (background chatter, misheard card names, slurred numbers).
  - Players will never trust a voice life tracker if a single misheard sentence corrupts the 2-hour game state without an immediate fix.
- **MVI State Machine:**
  - Unidirectional Data Flow: `GameIntent` -> `processIntent()` -> immutable `GameState`.
  - Maintained a lightweight `stateHistory: ArrayDeque<GameState>` stack.
  - Tapping "Undo" pops the previous immutable state snapshot with zero side effects.

---

## 6. The "No AI" Deterministic Regex Fallback
- **Why a Dual-Engine Design Matters:**
  - On-device AI (Android AICore) is currently limited to flagship hardware (Pixel 8 Pro+, Pixel 9/10, Galaxy S24+).
  - If someone installs the app on a non-AICore phone, the app shouldn't be a broken brick.
- **Deterministic Regex Parser:**
  - Handcrafted named-regex capture groups for standard MTG phrasing (*"I take X damage"*, *"Sarah gains X"*, *"give Mike 2 poison"*).
  - Built-in spoken number-word parser ("one" through "twenty", "thirty", "forty").
  - 0ms execution latency with 0% battery drain.
- **User Choice ("With AI" vs. "No AI"):**
  - A simple toggle switch on screen:
    - **With AI:** Natural language understanding via Gemini Nano for complex or casual phrasing.
    - **No AI:** Instant, deterministic regex template parsing for guaranteed speed and offline universal compatibility.

---

## 7. Robust Test Suite for Determinism
- Comprehensive unit test coverage across:
  - Streaming token boundaries (`DslStreamParserTest`)
  - State machine transitions and undo operations (`GameViewModelTest`)
  - Regex command templates (`RegexCommandParserTest`)
  - Fallback cascades (`AdaptiveCommandParserTest`)

---

## 8. Critical Lessons & Engineering Insights (Our Feedback & Additions)

Here are key technical gotchas discovered during this journey that are invaluable for any engineer working with Android AICore and on-device GenAI:

### A. EdgeTPU Resource Contention (The 15-Second Timeout Mystery)
- **The Bug:** After switching ML Kit Speech Recognition to `MODE_ADVANCED` (which runs on the EdgeTPU), the subsequent Gemini Nano Prompt API requests started timing out after 15 seconds.
- **The Discovery:** The Pixel 10 EdgeTPU / NPU only supports **one active GenAI session at a time**. Because the speech recognition session had not been formally stopped before the Prompt API was invoked, AICore queued the prompt behind the still-listening speech session.
- **The Fix:** Explicitly invoke `recognizer.stopRecognition()` and cancel the recognition coroutine job before delivering final text to the LLM.

### B. Streaming Delimiter Boundary Bugs
- **The Bug:** Gemini Nano streams in chunks of 1 to 4 characters (e.g. `["CMD", "|S>", "P3|", "10"]`). When chunk 3 arrived as `"P3|"`, naive regex matching saw `CMD|S>P3|` and emitted commander damage with a default value of `1` instead of waiting for `"10"`.
- **The Fix:** Strict boundary guards in the stream buffer. If a command requires a value, the parser must refuse to consume if the buffer ends with a trailing pipe delimiter (`|`), waiting until the numeric token has fully arrived.

### C. The 1.5 GB On-Device Model Lifecycle
- **The Discovery:** Gemini Nano is not bundled in your APK; it lives in Android AICore. Google ML Kit reports 4 distinct states: `AVAILABLE`, `DOWNLOADABLE`, `DOWNLOADING`, `UNAVAILABLE`.
- **UX Best Practice:** Never force the user into a 1.5 GB download before they can use the app.
  - Start the app immediately in **"No AI" (Regex) mode** so they can start playing MTG instantly.
  - Offer a polite prompt to download Gemini Nano in the background.
  - Provide an instant in-app alert the moment the download finishes so they can seamlessly switch to **"With AI"** mode mid-game.

### D. 16 KB Page Size Alignment on Modern Android
- Pixel 10 and Android 15+ enforce 16 KB ELF memory page sizes.
- Legacy native C++ libraries (such as older offline speech engines like Vosk) compile with 4 KB page alignment and instantly crash on boot. Modern apps must use native Android platform APIs or ensure modern NDK 16 KB alignment.
