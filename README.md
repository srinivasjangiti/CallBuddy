# CallBuddy | Android call-recording research application

A Kotlin Android project exploring permission-aware call recording, recording management and device compatibility. Its architecture separates UI, domain logic, persistence and platform interactions.

[Android source](app/) · [Build configuration](build.gradle.kts)

## Project highlights

- **Mobile engineering:** Kotlin, Jetpack Compose, MVVM, Hilt, Coroutines and Media3.
- **Persistence:** Room-backed recording metadata and settings.
- **Architecture:** Interfaces separate recording capabilities from UI and storage; diagnostics support device-specific validation.
- **Testing:** The original documentation identifies logic tests and Android instrumentation tests; hardware compatibility remains unverified.

> **Scope:** This is an experimental application, not a universally supported recorder. Use recording only with informed consent and applicable permissions; platform and device restrictions vary. The app does not provide a consent gate or recording announcement.

---

## Architecture

| Area | Responsibility |
| --- | --- |
| Presentation | Compose screens, ViewModels and playback UI |
| Domain | Kotlin models and interfaces |
| Data | Repository implementations and local settings |
| Recording | Platform-dependent recording interfaces and diagnostics |
| Database | Room entities and DAOs for recordings and validation metadata |
| Testing | Unit and instrumentation test source |

## Run and evaluate

Open this repository in Android Studio, synchronize Gradle dependencies, and build using an installed Android SDK. Use a suitable test device or emulator for UI and storage checks. Recording capabilities vary with Android version and device firmware; do not assume an emulator or one device validates all hardware. Obtain consent before any real-call test.

## Limitations and verification status

- The earlier development audit reported that its implementation had not been compiled or independently device-tested in that environment.
- Public Android recording capabilities differ across devices; recording diagnostics are heuristics rather than a guarantee that both voices are captured.
- The format setting is partially implemented; the encoder was documented as using AAC.
- Separate stereo capture of call participants is not implemented.
- No app-store distribution or independent privacy/security review is claimed.

[Portfolio](https://srinivasjangiti.in) · [LinkedIn](https://www.linkedin.com/in/srinivasajan/)
