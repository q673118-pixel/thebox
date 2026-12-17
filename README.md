# TheBox

Android falling-sand physics sandbox. Kotlin core + Jetpack Compose UI.

## Current repository state

This is an early, build-in-progress prototype. The Android application module, first interactive sandbox screen, core simulation module, adaptive launcher icon, and GitHub Actions workflow have been added.

### Implemented in the current prototype
- Portrait Android app (minSdk 29).
- Grid-based material state.
- Basic powder, liquid and gas movement.
- Basic heat exchange and two starter reactions.
- Touch painting, eraser, brush radius, pause, single-step, clear and simulation speed controls.
- Adaptive launcher icon.

### Not yet complete
- The agreed 120-material catalogue and full reaction/phase-change system.
- Advanced liquid mixing, dissolution, density stratification and pressure.
- Zoom/pan, selection, fill, undo/redo and visualization modes.
- Dedicated simulation thread and profiling on low-end devices.
- Save/import/export.
- Verified successful CI run and installable APK.

Do not treat the current prototype as a finished release. The next milestone is a green Android CI build, then the full material catalogue and simulation/rendering validation.
