# GeoSweep HUD Layout & Branding Completion Package

This package contains:
1. `01_CODING_AGENT_UI_UPDATE_PROMPT.md` — Copy-pasteable prompt for your coding agent to apply the updated Portrait, Landscape (16:9), and Android Auto HUD layout while leaving your underlying map/radar canvas untouched.
2. `02_BRANDING_COMPLETION_PROMPT.md` — Copy-pasteable prompt to complete and unify your GeoSweep branding package with real product assets and verified claims.
3. `03_DEEP_UI_ANALYSIS.md` — Architectural, accessibility, and automotive safety analysis of the updated HUD layout.
4. `app/src/main/res/values/dimens_hud.xml` — Shared HUD dimension tokens.
5. `app/src/main/java/app/geosweep/ui/map/HudLayoutSpec.kt` — State, callbacks, and surface mode models (`PORTRAIT`, `LANDSCAPE`, `ANDROID_AUTO`).
6. `app/src/main/java/app/geosweep/ui/map/MapHudScreen.kt` — Complete Jetpack Compose implementation of the updated HUD layout.
7. `app/src/main/java/app/geosweep/ui/map/auto/GeoSweepAutoHudTemplate.kt` — Android Auto Car App Library integration notes and park-gated playback wrapper.
