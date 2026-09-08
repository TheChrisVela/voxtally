# MTG AI Life Tracker PoC

A proof-of-concept Android app for tracking life totals in **Magic: The Gathering Commander** games using on-device AI. Tap your player card, speak a game action, and the app uses Gemini Nano to parse natural language and update life totals — no cloud, no internet required.

## Demo

Speak things like:
- *"I take 5 damage"*
- *"Each opponent loses 3 life"*
- *"I lose half my life, round down"*
- *"Each opponent loses 1 life and I gain 1 life for each life lost that way"* (Extort)

## How It Works

```
User speaks → Android Speech Recognizer → Text → ML Kit Gemini Nano → GameTurn JSON → State Reducer → UI
```

1. **Tap a player card** — sets that player as the active speaker and opens the microphone
2. **Speak your action** — Android's built-in speech recognizer transcribes it
3. **Gemini Nano parses it** — the on-device model extracts a structured `GameTurn` containing one or more `GameAction` objects
4. **Life totals update** — the Kotlin reducer applies each action sequentially to the game state

## Architecture

This app follows the **MVI (Model-View-Intent)** pattern.

```
LifeTrackerScreen (View)
    │  GameIntent
    ▼
GameViewModel (Model + Intent Handler)
    │  ML Kit Gemini Nano
    ▼
GameState (Immutable State)
    │
    ▼
LifeTrackerScreen (re-renders)
```

### Key Files

| File | Purpose |
|------|---------|
| `Models.kt` | Data classes: `Player`, `GameState`, `GameAction`, `GameTurn`, `GameIntent` |
| `GameViewModel.kt` | Processes intents, calls ML Kit, runs the state reducer |
| `LifeTrackerScreen.kt` | Jetpack Compose UI with player grid, mic button, and debug log panel |

### Data Model

```kotlin
@Generable
data class GameTurn(
    val actions: List<GameAction>
)

@Generable
data class GameAction(
    val targetPlayerNames: List<String>,  // e.g. ["Chris", "Mike", "John"]
    val type: String,                     // "damage" or "heal"
    val amount: Int
)
```

The `@Generable` annotation (from `genai-schema-compiler`) generates a KSP-based schema descriptor that ML Kit uses to enforce structured JSON output directly from the model — no regex or manual JSON parsing.

## Tech Stack

| Component | Library / Version |
|-----------|-------------------|
| Language | Kotlin 2.0 |
| UI | Jetpack Compose + Material 3 |
| Architecture | MVI with `StateFlow` |
| On-Device AI | ML Kit GenAI Prompt `1.0.0-beta4` |
| Structured Output | ML Kit GenAI Schema `1.0.0-alpha1` + KSP |
| Speech-to-Text | Android `RecognizerIntent` (system, no API key) |
| Navigation | AndroidX Navigation3 |
| Min SDK | Android 9 (API 28) |
| Target SDK | Android 17 (API 36) |

## Setup & Requirements

### Prerequisites

- **Android Studio** (latest stable)
- **Android device running Android 9+** with **Gemini Nano** support
  - Tested on Pixel 10 (Android 17)
  - The model is downloaded on-device automatically on first use; no API key is needed

### Build & Run

```bash
git clone <repo>
cd LifeTrackerPoC
./gradlew installDebug
```

Or open the project in Android Studio and hit **Run**.

> **Note:** The first time you trigger a voice command, the app will silently download the Gemini Nano model in the background (a few hundred MB). Subsequent commands are near-instant.

## Known Behaviors & Limitations

| Scenario | Behavior |
|----------|----------|
| *"I drain each opponent for 2"* | Produces two actions (damage opponents, heal speaker). Verify via the in-app log. |
| *"Half my life"* | Model reads the player's current life from the prompt context and computes `floor(life / 2)`. |
| *"Each opponent loses 1 life and I gain 1 for each"* | Model multiplies gain by number of opponents (3 in a 4-player game). |
| Poison counters | Not yet supported — life totals only in this PoC. |
| Commander damage | Not yet supported. |

## Debugging

After each voice command, a **"Last Action Extracted"** panel appears at the bottom of the screen showing:

```
User Said: "each opponent loses 1 life and I gain 1 life for each life lost"
Extracted: [GameAction(targetPlayerNames=[Sarah, Mike, John], type=damage, amount=1),
            GameAction(targetPlayerNames=[Chris], type=heal, amount=3)]
```

The same output is logged to **Logcat** under the tag `GameViewModel`.

## Notable Engineering Notes

### `@Generable` ServiceLoader Fix
KSP generates a `META-INF/services/` registration file for each `@Generable` class, but the Android Gradle Plugin doesn't bundle it automatically. The `app/build.gradle.kts` explicitly maps KSP's resource output directory into Android `sourceSets` to fix a runtime `"GameAction is neither a registered @Generable type"` crash:

```kotlin
sourceSets {
    getByName("main") {
        resources.srcDir("build/generated/ksp/debug/resources")
        resources.srcDir("build/generated/ksp/release/resources")
    }
}
```

### Beta4 Coroutines Crash Fix
`genai-prompt:1.0.0-beta4` has an internal bug where explicitly calling `generativeModel.download().collect {}` triggers a `NoSuchMethodError` on `Job.cancel$default`. The fix is to omit the explicit download call — the SDK lazily triggers the download on the first `generateContent()` invocation, bypassing the buggy cancellation path.
