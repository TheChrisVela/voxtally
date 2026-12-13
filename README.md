# VoxTally

An Android voice-driven **Magic: The Gathering** life counter powered by on-device **Gemini Nano**, constrained JSON schema generation, and a deterministic external arithmetic engine.

## Overview

VoxTally lets players update life totals and game state hands-free using natural spoken commands (e.g., *"I take 4 damage"* or *"Player 2 gains 3 life"*). All speech recognition and natural-language parsing run **locally on-device**—no cloud LLM calls, no API keys, and zero network latency during gameplay.

## Architecture & Edge AI Design

```
Voice Input
  │
  ▼
AdaptiveSpeechEngine (ML Kit GenAI Speech → Android SpeechRecognizer fallback)
  │
  ▼
LlmCommandParser (Gemini Nano via ML Kit GenAI Prompt, constrained JSON schema)
  │
  ▼
Deterministic State & Arithmetic Engine (GameViewModel)
```

### Why State & Math Are Decoupled from the SLM

Small Language Models (SLMs) excel at intent extraction and slot filling, but are unreliable at multi-turn arithmetic and state tracking. VoxTally strictly separates **language understanding** from **state mutation**:

1. **Constrained JSON Schema Output:** `LlmCommandParser` prompts Gemini Nano to emit only structured JSON representing the parsed command (target player, delta, operation), never the resulting life total.
2. **Deterministic External Arithmetic:** `GameViewModel` validates the parsed command and applies integer arithmetic deterministically outside the model, eliminating hallucinated life totals and ensuring undo/history consistency.
3. **Graceful Hardware Fallback:** On devices without AICore / Gemini Nano support, `AiCapabilityProvider` catches capability-check exceptions and maps the state to `AiModelStatus.UNAVAILABLE`, while `AdaptiveSpeechEngine` falls back to standard Android `SpeechRecognizer`.

## Supported Hardware & Runtime Matrix

| Component | Version / Value |
| :--- | :--- |
| **minSdk** | `26` (Android 8.0) |
| **targetSdk** | `36` |
| **compileSdk** | `36` |
| **JVM Toolchain** | `17` |
| **Kotlin** | `2.0.0` |
| **ML Kit GenAI Prompt** | `com.google.mlkit:genai-prompt:1.0.0-beta4` |
| **ML Kit GenAI Speech** | `com.google.mlkit:genai-speech-recognition:1.0.0-alpha1` |
| **Serialization** | `org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3` |

- **Supported On-Device AI Hardware:** Devices with Google AICore / Gemini Nano support.
- **Unsupported Devices:** Gracefully degrades to `AiModelStatus.UNAVAILABLE` with manual UI controls and standard Android speech recognition fallback—no startup crashes.

## Local Setup & Testing

1. **Clone the repository:**
   ```bash
   git clone https://github.com/TheChrisVela/voxtally.git
   cd voxtally/LifeTrackerPoC
   ```

2. **Configure your local Android SDK path:**
   ```bash
   cp local.properties.example local.properties
   # Edit local.properties and set sdk.dir=/path/to/your/Android/Sdk
   ```

3. **Run unit tests:**
   ```bash
   ./gradlew test --no-daemon
   ```

## Known Limitations & Roadmap

- **AICore Availability:** On-device Gemini Nano requires supported Pixel / Android hardware with AICore installed and the ~1.5 GB model downloaded.
- **Alpha/Beta ML Kit GenAI APIs:** `genai-prompt` (`1.0.0-beta4`) and `genai-speech-recognition` (`1.0.0-alpha1`) are pre-release artifacts and may evolve.
- **UI & Gameplay Polish:** Additional MTG formats (Commander damage tracking, poison/energy counters) and expanded voice grammar coverage.

## License

Licensed under the [Apache License 2.0](LICENSE).
