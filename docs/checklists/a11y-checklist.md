# Accessibility (A11y) Checklist

Verification checklist for **GeoSweep** (`app.geosweep`) across the Android app (phone, home-screen widget, Android Auto) and the static website (`https://geosweep.app/`).

Related governance: [ACCESSIBILITY.md](../../.github/ACCESSIBILITY.md) and automated theme/CSS checks in `GeoSweepThemeTest.kt` and `tools/checks/check_contrast.py`.

## 1. Automated Baseline Checks

Run these before manual testing:

```powershell
# Android theme tokens, tabular numerals (tnum), 48.dp touch target, and WCAG AA contrast
./gradlew :app:testSideloadDebugUnitTest

# Static site WCAG 2.x AA contrast check for Night HUD / Daylight tokens and CSS pairs
python tools/checks/check_contrast.py

# Static site markup, CSP, and link hygiene
python tools/checks/validate_site.py
```

- [ ] All automated contrast and policy checks pass with zero errors.

## 2. Color Contrast & Visual Modes

- [ ] Normal text meets **WCAG 2.1/2.2 AA `>= 4.5:1`** contrast on both **Night HUD** and **Daylight** surfaces (including error/warning states).
- [ ] Large text (`>= 18pt` / `24px`, or `>= 14pt` bold) and essential UI borders, icons, and focus indicators meet **`>= 3.0:1`**.
- [ ] Status is never conveyed by color alone (pair live/stale/offline/error colors with text labels or distinct icons).
- [ ] Windows High Contrast / **forced-colors** mode (`@media (forced-colors: active)`) keeps links, buttons, focus rings, and borders visibly intact on `https://geosweep.app/`.

## 3. Keyboard Navigation & Focus Management (Web & Android)

- [ ] Every interactive control on `https://geosweep.app/` is reachable and operable via keyboard only (`Tab`, `Shift+Tab`, `Enter`, `Space`, `Escape`).
- [ ] Skip-to-content link works on first `Tab` press and moves focus to main content.
- [ ] Visible focus indicator (`:focus-visible`) is never removed or obscured by sticky headers.
- [ ] Focus order follows logical reading order with zero keyboard traps in navigation menus, modals, or dialogs.
- [ ] Android hardware keyboard / D-pad / rotary focus (including Android Auto head-unit controls) traverses controls predictably without getting stuck.

## 4. Screen Readers

### Android (TalkBack)

- [ ] All icon-only buttons, layer toggles, and playback controls announce meaningful `contentDescription` labels and current state (`on`/`off`, `selected`, `loading`).
- [ ] Dynamic status updates (e.g. `STALE`, offline banner, `OGC API - EDR` fetch errors) announce clearly without flooding the user.
- [ ] Purely decorative icons and map divider lines are excluded from TalkBack focus.
- [ ] Jetpack Glance widget announces its configured station/layer summary and last-updated state clearly.

### Web (NVDA on Windows / VoiceOver on macOS & iOS)

- [ ] Single `<h1>` per page with sequential heading levels (`h1` -> `h2` -> `h3`, no skipped levels).
- [ ] Landmark regions (`header`, `nav`, `main`, `footer`) are properly labeled where duplicated.
- [ ] Informative images and SVGs carry accurate `alt` text or accessible titles; decorative graphics use `alt=""` or `aria-hidden="true"`.
- [ ] Links have descriptive text (avoid bare `"click here"` or `"read more"` without context).

## 5. Scaling, Zoom & Reflow

- [ ] **Android 2.0x font scale:** No truncated primary labels, overlapping controls, or unreachable bottom-sheet actions (`verify_hardware_and_dhu.ps1` auto-restores font scale after testing).
- [ ] **Browser zoom 200% and 400%:** `https://geosweep.app/` reflows cleanly at `320px` CSS equivalent width with zero horizontal scrolling for prose and no clipped controls.
- [ ] Tabular numerals (`tnum`) prevent layout jitter when live timestamps, coordinates, or numeric `OGC API - EDR` readings update.

## 6. Touch Targets & Motion

- [ ] **Android touch targets:** Interactive controls meet **`>= 48.dp x 48.dp`** (verify icon buttons and bottom-sheet toggles).
- [ ] **Web touch targets:** Interactive buttons, links in nav bars, and controls target **`>= 44px x 44px`** where applicable, with sufficient spacing to avoid mis-taps.
- [ ] **`prefers-reduced-motion: reduce`:** Web animations, smooth scrolling, and pulsing indicators stop or simplify to instant state transitions.
- [ ] Android respects system animator duration scale (`0x` / Reduce animations) with no essential information hidden behind animations.

## 7. Evidence Recording

- [ ] Record exact device/OS/browser/screen-reader versions used for manual checks.
- [ ] Log unverified checks as open rather than claiming pass; mark hardware-dependent items `[!] Blocked on External Asset` if the target device is unavailable.
