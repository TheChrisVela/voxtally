# MTG AI & Fast Life Tracker PoC

A high-performance Android application for tracking life totals in **Magic: The Gathering Commander (EDH)** games using voice commands. Tap your player card, speak an action, and the app updates the game state in real time — completely offline, with zero cloud dependency.

The repository includes **three distinct architectural approaches** configured as Android Product Flavors that can be installed and tested side-by-side on the same physical device:

1. **Deterministic (`fast`)**: 0ms instant execution using a compiled regex and number-word parser.
2. **On-Device LLM (`llm`)**: Gemini Nano using an ultra-compact streaming DSL (`ACT|TGT|VAL`) and ML Kit `generateContentStream()`.
3. **Hybrid (`hybrid`)**: Instant 0ms fast-path regex execution with seamless fallback to Gemini Nano for complex phrasing.

---

## The Three Approaches

```
                                  ┌──────────────────────────────┐
                                  │   Spoken Player Utterance    │
                                  └──────────────┬───────────────┘
                                                 │
                   ┌─────────────────────────────┼─────────────────────────────┐
                   │                             │                             │
                   ▼                             ▼                             ▼
        ┌──────────────────────┐      ┌──────────────────────┐      ┌──────────────────────┐
        │   MTG Fast (Regex)   │      │    MTG Hybrid        │      │    MTG LLM (Nano)    │
        └──────────┬───────────┘      └──────────┬───────────┘      └──────────┬───────────┘
                   │                             │                             │
                   │                             ▼                             │
                   │                  ┌──────────────────────┐                 │
                   │                  │   Regex Fast Path    │                 │
                   │                  └──────────┬───────────┘                 │
                   │                             │                             │
                   │                   Match? ───┴─── Miss?                    │
                   │                  /                \                       │
                   │             Yes /                  \ No                   │
                   │                ▼                    ▼                     │
                   │         [Instant Action]    [Fallback to LLM]             │
                   │                │                    │                     │
                   ▼                │                    ▼                     ▼
        ┌──────────────────────┐    │         ┌──────────────────────┐ ┌──────────────────────┐
        │ Pure Regex Execution │◄───┘         │ Streaming DSL Parser │◄┤ Gemini Nano Stream   │
        └──────────┬───────────┘              └──────────┬───────────┘ └──────────────────────┘
                   │                                     │
                   └──────────────────┬──────────────────┘
                                      ▼
                        ┌───────────────────────────┐
                        │ Pure Kotlin State Reducer │
                        │  (Life, Poison, Cmdr Dmg) │
                        └─────────────┬─────────────┘
                                      ▼
                        ┌───────────────────────────┐
                        │     Jetpack Compose UI    │
                        └───────────────────────────┘
```

### 1. Deterministic Fast Path (`deterministic` flavor)
* **Application ID:** `com.example.lifetrackerpoc.fast` | **App Name:** `MTG Fast`
* **Latency:** **0 ms** (instant execution)
* **Engine:** Pure Kotlin `RegexCommandParser` with named capture groups and spoken number-word conversion (*"three"* $\rightarrow$ `3`).
* **Strengths:** 
  * Zero latency, zero battery drain, zero RAM overhead.
  * 100% deterministic — no hallucinations or model drift.
  * Handles damage, life gain, direct life setting, halving (*"each opponent loses half their life"*), doubling, poison counters, and commander damage.
* **Limitations:** Rigid syntax matching; fails on colloquial, ambiguous, or highly conversational phrasing.

### 2. On-Device LLM with Streaming DSL (`llm` flavor)
* **Application ID:** `com.example.lifetrackerpoc` | **App Name:** `MTG LLM`
* **Latency:** Incremental token streaming via coroutines (~1–3 seconds time-to-first-action).
* **Engine:** Google ML Kit GenAI Prompt API (`generateContentStream`) + Gemini Nano.
* **Architecture Evolution:**
  * **Previous Pipeline:** Used `@Generable` structured output generating verbose JSON. Latency was 15–20 seconds per interaction due to JSON schema overhead and blocking generation.
  * **Refactored Pipeline:** Replaced `@Generable` with an ultra-compact pipe-delimited DSL (`ACT|TGT|VAL`). Gemini Nano outputs only 2–4 tokens per command.
  * **Streaming Execution:** `DslStreamParser` evaluates chunks incrementally as tokens arrive over the inference stream.
  * **Greedy Decoding:** Configured with `temperature = 0.0f` and `maxOutputTokens = 64` with a completion cue (`\nDSL:`) to eliminate conversational chatter.
* **Strengths:** Highly flexible; understands complex, conversational, or compound actions.
* **Limitations:** Requires device with Gemini Nano support (e.g. Pixel); higher compute and memory requirements.

### 3. Hybrid Fallback Engine (`hybrid` flavor)
* **Application ID:** `com.example.lifetrackerpoc.hybrid` | **App Name:** `MTG Hybrid`
* **Latency:** **0 ms** for common phrases; streaming fallback for complex utterances.
* **Engine:** `HybridCommandParser`.
* **How It Works:**
  1. Spoken input is immediately evaluated by `RegexCommandParser`.
  2. If a pattern matches, the action is emitted immediately (0ms). The LLM is never invoked.
  3. If the regex produces no actions or encounters an unrecognized phrasing, execution falls back seamlessly to `LlmCommandParser` (Gemini Nano) using lazy client initialization.
* **Strengths:** Delivers instantaneous responsiveness for 95% of standard table banter (*"I take 3"*, *"Sarah gains 5"*), while retaining the intelligence of Gemini Nano for edge cases and conversational phrasing.

---

## Comparison Matrix

| Metric | Deterministic (`fast`) | On-Device LLM (`llm`) | Hybrid (`hybrid`) |
| :--- | :--- | :--- | :--- |
| **Typical Latency** | **0 ms** | 1.5 – 3.0 s | **0 ms** (Fast Path) / 1.5–3.0 s (Fallback) |
| **Execution Engine** | Regex & Rule Matcher | Gemini Nano Stream | Regex $\rightarrow$ Gemini Nano Fallback |
| **Token Cost** | 0 tokens | 2–6 tokens (DSL) | 0 tokens (Regex) / 2–6 tokens (Fallback) |
| **Hardware Requirement** | Any Android 9+ device | Gemini Nano compatible (Pixel 8+) | Any Android (Regex) / Nano for fallback |
| **Handling of Slang / Loose Phrasing** | Low | High | **High** |
| **Deterministic Reliability** | 100% | High (Greedy $T=0$) | **100% on Fast Path** |
| **Memory Footprint** | Negligible | ~1.5 GB model weights | Negligible (Lazy Nano initialization) |

---

## The Minimal DSL (`ACT|TGT|VAL`)

To achieve low-latency streaming without JSON bloat, commands are represented in a concise pipe-delimited DSL:

```
ACTION|TARGET|VALUE
```

### Supported Actions
| Code | Action | Example Utterance | DSL Output |
| :--- | :--- | :--- | :--- |
| `DMG` | Life Loss / Damage | *"I take 4 damage"* | `DMG\|P1\|4` |
| `GN` | Life Gain | *"Sarah gains 5 life"* | `GN\|P2\|5` |
| `SET` | Set Life Total | *"Set my life to 20"* | `SET\|P1\|20` |
| `HLV` | Halve Life | *"Each opponent loses half their life"* | `HLV\|OPP` |
| `DBL` | Double Life | *"Double Sarah's life"* | `DBL\|P2` |
| `PSN` | Poison Counters | *"Chris has 3 poison counters"* | `PSN\|P1\|3` |
| `CMD` | Commander Combat Damage | *"Sarah deals 6 commander damage to Chris"* | `CMD\|P2>P1:6` |

### Target Identifiers
* `P1` … `P6`: Player 1 through Player 6
* `OPP`: All opponents (all players except the active speaker)
* `ALL`: All players at the table

---

## Core Game Features (All Flavors)

All three flavors share 100% of the game logic and UI via shared source sets:

* **Dynamic Game Setup:** Configure 2 to 6 players with custom names and starting life totals (20, 30, 40).
* **Click-to-Speak Contextual Speaker:** Tap any player card to set them as the `activeSpeaker` and automatically trigger speech recognition.
* **Pure Kotlin Reducer Arithmetic:** The LLM and Regex parsers never perform arithmetic. The Kotlin reducer handles:
  * Damage subtraction & heal addition
  * Life halving: `floor(life / 2.0)`
  * Life doubling: `life * 2`
  * Poison tracking (`☠ N Poison` badge)
  * Commander combat damage matrix (`⚔ N Cmdr Dmg` badge) + simultaneous life total reduction
* **Full Undo Stack:** Every voice action pushes state snapshots onto an undo stack accessible via the **Undo** button.
* **16 KB Memory Page Compatibility:** Fully compatible with Android 15/17 16 KB page-size kernels (Pixel 10 / Tensor G5) using native Android offline `SpeechRecognizer` (`EXTRA_PREFER_OFFLINE = true`) without unaligned 4 KB C++ `.so` dependencies.

---

## Codebase Architecture

```
LifeTrackerPoC/app/src/
├── main/                               # Shared across ALL flavors
│   ├── java/com/example/lifetrackerpoc/
│   │   ├── poc/
│   │   │   ├── Models.kt               # State, Targets, MtgAction, GameIntent
│   │   │   ├── CommandParser.kt        # Common Parser interface & events
│   │   │   ├── RegexCommandParser.kt   # Fast-path regex & number-word engine
│   │   │   ├── DslStreamParser.kt      # Incremental DSL chunk parser
│   │   │   ├── GameViewModel.kt        # MVI reducer, speaker tracking, undo stack
│   │   │   └── LifeTrackerScreen.kt    # Jetpack Compose UI & debug log display
│   │   └── MainActivity.kt
│
├── deterministic/                      # "MTG Fast" Flavor
│   └── java/.../poc/
│       └── CommandParserProvider.kt    # Returns RegexCommandParser
│
├── llm/                                # "MTG LLM" Flavor
│   └── java/.../poc/
│       ├── LlmCommandParser.kt         # ML Kit Gemini Nano streaming pipeline
│       └── CommandParserProvider.kt    # Returns LlmCommandParser
│
└── hybrid/                             # "MTG Hybrid" Flavor
    └── java/.../poc/
        ├── HybridCommandParser.kt      # Fast-path regex + lazy LLM fallback
        ├── LlmCommandParser.kt         # Lazy Gemini Nano client
        └── CommandParserProvider.kt    # Returns HybridCommandParser
```

---

## Building, Testing & Installing

### Run Unit Tests
```bash
# Test deterministic regex parser (16 tests)
./gradlew testDeterministicDebugUnitTest

# Test LLM DSL streaming parser (15 tests)
./gradlew testLlmDebugUnitTest

# Test hybrid engine (fast path + fallback) (18 tests)
./gradlew testHybridDebugUnitTest
```

### Install All Flavors Side-by-Side
Because each flavor defines a unique `applicationIdSuffix` and app label, all three can be installed simultaneously on the same test device:

```bash
# 1. Install MTG Fast (Deterministic)
./gradlew installDeterministicDebug

# 2. Install MTG LLM (Gemini Nano Streaming)
./gradlew installLlmDebug

# 3. Install MTG Hybrid (Regex + LLM Fallback)
./gradlew installHybridDebug
```

Verify installed packages via ADB:
```bash
adb shell pm list packages | grep lifetrackerpoc
# Outputs:
# package:com.example.lifetrackerpoc
# package:com.example.lifetrackerpoc.fast
# package:com.example.lifetrackerpoc.hybrid
```
