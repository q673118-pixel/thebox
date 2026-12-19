# TheBox

Android falling-sand sandbox built with Kotlin, Jetpack Compose and a compact grid simulation core.

## Build
- Android minSdk 29, Java 17.
- `gradle :core:test`
- `gradle :app:assembleDebug`
- `gradle :app:assembleRelease` (R8 + resource shrinking enabled).

## Current implementation
- 177 catalog entries with phase, density, thermal and flammability parameters.
- Grid-based powder/liquid/gas movement with density-aware phase displacement, heat exchange, phase changes and starter combustion.
- Solid-on-solid painting replacement rules and an industrial construction material group.
- Touch painting, eraser, brush radius, pause, single-step, clear and speed controls.
- Versioned `.fsbox` binary scene codec with Deflate compression and CRC32 integrity check.
- GitHub Actions verifies core tests and builds Debug and minified Release APK artifacts.

## Known limitations
- Material entries do not all have unique chemical reaction networks; reaction coverage is incremental.
- The simulation is a game model, not a real chemistry simulator.
- Chunk-based simulation skips empty regions; incremental chunk rendering, advanced selection/undo, visualization overlays and on-device profiling remain future work.
- CI Release APK is debug-signed for install testing. It is not a Play Store production-signed release.
