# GeoSweep Demo Capture Guide

This guide consolidates the Git Integration suite's proposed demo storyboard. It is a capture plan, not evidence that the scenes currently work. Before recording or publishing, compare each scene with [`docs/implementation-status.md`](../../docs/implementation-status.md) and the [protocol compatibility matrix](../05-launch-seo-and-legal/10_PROTOCOL_COMPATIBILITY_AND_ROADMAP.md).

## Capture readiness

Capture only features that have passed on the target device/host. The current implementation status records outstanding Android Auto host validation, successful EDR identify, offline download, and radar playback/rendering checks. Do not stage or edit a video to imply those outcomes before the checks pass.

For any Android Auto footage, use a DHU or real head unit with generic/non-OEM framing. Keep the driver-safe flow visible; do not record phone interaction while driving. Obtain consent before showing identifiable accounts, locations, or routes.

## Proposed 15-second Android Auto sequence

Use only after Android Auto coexistence and map behavior are verified on a compatible host:

1. **0–4 seconds:** Show an active route in a supported navigation app with GeoSweep available in the car UI.
2. **4–8 seconds:** Open GeoSweep and show the map surface with only overlays verified for that build.
3. **8–12 seconds:** Trigger Identify and show a successful, verified result; omit this scene if the configured endpoint is returning an error.
4. **12–15 seconds:** Return to the route app and show that its navigation remains active, if this behavior was tested.

## Proposed feature shots

- **Phone map:** Show the selected data source, time/valid-time context, location/rings only when permission is granted, and source attribution.
- **Temporal playback:** Record only a timeline/source combination verified on the target device. Label the feed and capture time.
- **Widget:** Show a placed, refreshed widget at a supported size; include its basemap attribution.
- **Offline maps:** Show a completed download and offline render, not the region-creation sheet alone.
- **GeoRecipe:** This remains a proposal. Do not show deep-link/QR import as an app feature until it is implemented and verified.

Store screenshots and videos must match the released build and accurately represent supported screens, data, and integrations.

