# GeoSweep — Master ADR & Policy Reconciliation Addendum

- **ADR-001 (S-01, S-22):** Canonical `app.geosweep`, API 36, Android Auto API 30+ floor (Pixel XL = Phone/Widget only).
- **ADR-002 (S-17, S-19, S-20, S-24):** `androidx.car.app.category.WEATHER` + `MapWithContentTemplate`; 6h animation paused while driving (Park-only); <= 5 annotations; >= 24 dp text; stateless `ActionStrip`; <= 3-step task depth.
- **ADR-003 (S-01, S-03, S-18, S-25):** MapLibre 11.7.0+ (16 KB ELF aligned), Tier-1 `files/basemaps/` vs Tier-2 LRU `cache/ogc_tiles/`, standard Room (no SQLCipher), RFC 8142 `.geojsonl` 10 MB rotating drive logs.
- **ADR-004 (S-02, S-09, S-10, S-11, S-28):** Tink + DataStore, `data_extraction_rules.xml` + `backup_rules.xml` exclusions, URI allowlist & host-scoped auth, `network_security_config.xml`.
- **ADR-005 (S-04, S-16, S-21):** Guarded FGS promotion, no FGS from `WidgetSnapshotWorker`, no FGS for geofencing (Jan 27, 2027 Play policy), denied-GPS zero-state fallback.
- **ADR-006 (S-05–S-08, S-12–S-15, S-26, S-27):** `Locale.US` WKT, per-`appWidgetId` isolation, `SavedStateHandle`, `SurfacePriorityArbiter`, 3-strike Safe Mode, ±180° antimeridian split, HTTP `Date` skew tracking, OkHttp pool eviction on network handoff, dynamic on-map attribution.
- **ADR-007 (S-18, S-23):** Developer Identity Verification + AboutLibraries automated OSS notices.
