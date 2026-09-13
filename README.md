# CallVault Pro — Call Recording

A from-scratch Android call recorder built with Kotlin + Jetpack Compose + MVVM + Room + Hilt +
Coroutines + Media3, targeting **Xiaomi/Redmi/POCO (HyperOS/MIUI)** and **Realme/Oppo (ColorOS)**,
with a generic-Android fallback path for everything else.

## 1. Architecture

```
presentation/   Compose screens + ViewModels (MVVM "View" + "ViewModel")
domain/         Pure Kotlin models + repository interfaces — no Android imports
data/           Repository implementations, contacts, DataStore-backed settings
recording/      RecordingEngine abstraction, capability detector, OEM knowledge base,
                self-learning confidence, deep validation pipeline, concrete engines
services/       Foreground service + notification helper
receivers/      Telephony/boot broadcast receivers
database/       Room entities/DAOs/database (call recordings, capability probes, engine
                learning stats, deep validation reports)
di/             Hilt modules
ui/theme/       Material 3 theme
util/           Formatting + CallLog fuzzy-matching helpers
```

`domain/` never imports `android.*` on purpose — it's the layer that should still compile if you
swapped Room for SQLDelight or Compose for Views. Everything Android-specific is pushed out to
`data/`, `recording/`, `services/`, `receivers/`.

## 2. The core abstraction: `RecordingEngine`

```kotlin
interface RecordingEngine {
    val sourceId: RecordingSource
    val displayName: String
    val capturesBothLegs: Boolean
    fun isPotentiallyAvailable(): Boolean
    fun descriptor(): EngineDescriptor
    suspend fun start(outputFile: File): Boolean
    suspend fun stop(): Long?
    fun abort()
}
```

Nothing else in the app — not the foreground service, not the UI — ever asks "what brand of phone
is this." It asks `RecordingStrategyManager` for a ranked list of engines and tries them in order
until one actually starts. Adding support for a new OEM is "write one more engine + one OEM
knowledge profile," not "rewrite the call-handling code."

All concrete engines (`XiaomiRecordingEngine`, `RealmeRecordingEngine`,
`GenericAndroidRecordingEngine`, `MicOnlyFallbackEngine`) are thin wrappers around
`AudioRecordPipelineEngine`, which pulls raw PCM via `AudioRecord` on whichever `AudioSource`
constant it's given and hand-encodes to AAC with `MediaCodec` + `MediaMuxer`. `MicOnlyFallbackEngine`
always exists as the last link in the chain so the app records *something* rather than nothing on a
completely locked-down build, and is honestly flagged `capturesBothLegs = false` everywhere it
surfaces.

## 3. Four systems added in the production hardening pass

These were the gaps identified in review and addressed directly — not redesigned around, but
built on top of the existing engine/strategy architecture.

### a) OEM Knowledge Layer — `recording/capability/OemKnowledgeBase.kt`

A structured `Manufacturer → ROM → known issue → recommended source` lookup
(`domain/model/OemProfile.kt`), with profiles for Xiaomi/HyperOS, Realme/Oppo/ColorOS, and generic
Android. This is a **cold-start prior**, not a replacement for live probing — `DeviceCapabilityDetector`'s
live probe is always weighted first; the knowledge base only breaks ties and explains *why* an
engine is recommended in Diagnostics.

### b) Self-learning confidence — `recording/strategy/EngineConfidenceCalculator.kt` + `database/EngineStatsDao.kt`

The static `confidenceScore` values on each engine (e.g. `0.72f` for Xiaomi VOICE_COMMUNICATION)
are estimates, not ground truth. Every completed recording now updates a persistent per-engine
runtime stats row (`engine_stats` table) — success/partial/mic-only/failure counts, average RMS,
average silence fraction. `EngineConfidenceCalculator.adaptiveConfidence()` blends the static prior
with these real outcomes using Bayesian-style shrinkage: with zero samples it equals the prior; as
real evidence accumulates, the empirical success rate increasingly dominates. An engine with a high
static prior but consistent real failures gets penalized below untested alternatives
(`isEmpiricallyUnreliable`). Reset via Diagnostics → "Reset Learned Data" (e.g. after a ROM update).

### c) End-to-end Recording Validation Pipeline — `recording/validation/RecordingValidator.kt` + `database/RecordingValidationDao.kt`

Runs after every recording, independently of the lighter in-memory `RecordingHealthMonitor`. It
reopens the finished file with `MediaExtractor` and checks the actual container — catching a file
that "looks" fine by size but has a track with zero readable samples (now classified `CORRUPTED`,
distinct from `EMPTY_FILE` and generic `FAILED`). It also estimates duplex-vs-mic-only likelihood
from a blend of the engine's `capturesBothLegs` flag and ~1-second-windowed RMS variance (turn-taking
conversational pattern vs. a flat single source). **This is an honest heuristic, not proof** — see
the kdoc on `RecordingValidationReport` for exactly what is and isn't determinable on-device without
a reference signal from the far end of the call.

### d) Test Call Calibration Wizard — `presentation/calibration/`

The piece that closes the gap analysis-only approaches can't: it has the person place one real call
per untested candidate engine, in rotation, and locks in whichever one actually produced the best
real outcome. `CallRecordingForegroundService` checks `RecordingSettings.calibrationActive` +
`calibrationQueue` at the start of every call; if set, it forces exactly the next queued engine
(mic-only kept as a safety net so a calibration attempt never loses a call entirely), records the
real outcome, pops the queue, and — once empty — sets the winning engine as the permanent
`preferredEngineOverride`. Reachable from Diagnostics → "Run Test Call Calibration".

## 4. Feature → file map

| Feature | Where |
|---|---|
| Automatic call recording | `receivers/CallStateReceiver.kt`, `services/CallRecordingForegroundService.kt` |
| Recording engines + ranking | `recording/` (whole package) |
| OEM knowledge base | `recording/capability/OemKnowledgeBase.kt`, `domain/model/OemProfile.kt` |
| Self-learning confidence | `recording/strategy/EngineConfidenceCalculator.kt`, `database/EngineStats*.kt` |
| Deep validation pipeline | `recording/validation/RecordingValidator.kt`, `database/RecordingValidation*.kt` |
| Test Call Calibration wizard | `presentation/calibration/` |
| Storage / Room | `database/CallRecordingEntity.kt`, `CallRecordingDao.kt` |
| Contact integration | `data/repository/ContactRepositoryImpl.kt` |
| Recording list (search/sort/filter) | `presentation/recordings/` |
| Built-in audio player (Media3/ExoPlayer) | `presentation/player/` |
| Settings | `presentation/settings/`, `data/settings/SettingsDataStore.kt` |
| Diagnostics | `presentation/diagnostics/`, `recording/capability/` |

## 5. Call-detection edge cases this handles

- **API 29+ outgoing-number sandboxing**: `NEW_OUTGOING_CALL` no longer reaches third-party apps
  reliably, so outgoing numbers are resolved after call-end via `util/CallLogResolver.kt`, with
  fuzzy last-7-digit matching for inconsistent country-code/leading-zero formatting.
- **Reboot / process death mid-call**: in-progress sessions write a row immediately on start, so an
  interrupted recording is never silently lost from the list — it surfaces as `FAILED`/`EMPTY_FILE`.

## 6. Known limitations / honest caveats (read before treating this as "done")

- **No build verification was possible in the environment this hardening pass was done in.** There
  was no Android SDK, no Gradle distribution, and no network access to Google's Maven repository
  available, so every change here was written and manually cross-checked against the rest of the
  codebase (signatures, field names, enum usages, DI wiring) but **never actually compiled**. Run
  `./gradlew assembleDebug`, `./gradlew lint`, `./gradlew test`, and `./gradlew connectedAndroidTest`
  yourself before trusting this build. `app/src/test` covers the new pure-logic pieces
  (`EngineConfidenceCalculator`, `OemKnowledgeBase`); `app/src/androidTest` covers `RecordingValidator`
  and `AudioRecordPipelineEngine` against real recorded audio, both of which need a device/emulator
  to actually run.
- **Duplex-vs-mic-only detection is a heuristic, not a proof.** No on-device signal analysis can
  fully prove the *remote party's* audio specifically is present versus ambient/local mic pickup,
  without a reference signal from the other end of the call. The Calibration Wizard gets closer by
  testing against real calls, but that's empirical evidence accumulated over time, not a guarantee
  on any single recording.
- **Vendor-specific engines and the OEM knowledge base are evidence-based, not exhaustively
  device-verified.** They're built from well-documented OEM audio-policy behavior patterns, but ROM
  builds vary by region/carrier/patch level. Always run Diagnostics → probe, then the Calibration
  Wizard, on each physical device before relying on it.
- **Audio format setting is partially wired.** Settings exposes AAC/AMR-WB/PCM choices, but the
  encoder is currently hardcoded to AAC regardless of that setting.
- **Stereo/dual-channel separation isn't implemented.** "Both legs captured" means "both voices in
  one mono track," not separate near/far channels — not generally achievable on non-rooted devices
  through public APIs on either OEM covered here.
- **Call-recording consent laws vary by jurisdiction** and this app does not implement an in-call
  announcement or consent gate. That's a legal question for you (or a lawyer), not something this
  codebase decides.

## 7. Building it

1. Open the `CallVaultPro/` folder in Android Studio (Koala/Ladybug or newer).
2. Let Android Studio generate the Gradle wrapper if prompted.
3. Sync, then run on a physical device running the target ROMs — an emulator **cannot** validate
   the OEM-bypass logic, since emulators don't replicate ColorOS/MIUI audio HAL behavior.
4. First launch → grant permissions → open **Diagnostics** → run the capability probe → run **Test
   Call Calibration** → check the recording plays back with both voices audible before relying on it.

## 8. Extending to a new device/OEM

1. Add a new `OemProfile` to `OemKnowledgeBase.kt` (manufacturer/brand match, supported sources,
   recommended source, known firmware notes).
2. Write a new engine in `recording/engines/` — usually a thin wrapper around
   `AudioRecordPipelineEngine` with a chosen `AudioSource`, same pattern as
   `RealmeRecordingEngine`/`XiaomiRecordingEngine`.
3. Add one `manufacturer.contains(...)` branch in `RecordingStrategyManager` (chain-building,
   `engineConfidenceReport`, and `buildCalibrationQueue`).
4. Nothing else changes — services, UI, and database are all engine-agnostic.
