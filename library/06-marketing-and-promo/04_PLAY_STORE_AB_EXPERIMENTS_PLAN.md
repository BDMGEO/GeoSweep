# GeoSweep — Google Play Store Listing Experiments (A/B Test) Plan

Run **one variable per experiment** for at least **7–14 days** (or until Play Console reaches statistical confidence). Always optimize for **Retained First-Time Installers**, not raw tap-through rate.

---

## Experiment Backlog & Tracking Log

| Exp ID | Asset Tested | Control (A) | Variant (B) | Hypothesis | Primary Metric | Min Run | Status |
| :---: | :--- | :--- | :--- | :--- | :--- | :---: | :---: |
| **AB-01** | **App Icon** | Supercell v2 stepped icon (`geosweep-supercell-v2-icon-512x512.png`) | Clean cyan radar icon (`geosweep-play-icon-512x512.png`) | The Supercell v2 radar return communicates "weather radar" faster in search results, lifting install conversion. | Retained first-time installers | 14 days | Planned |
| **AB-02** | **Opening Screenshot** | Phone Dark Mode Map first | Android Auto DHU Dashboard first | Leading with Android Auto differentiates GeoSweep immediately from generic phone radar apps. | Retained first-time installers | 14 days | Planned |
| **AB-03** | **Short Description** | `Live radar, cloud, & Earth observation maps for phone, widget, & Android Auto` | `Live OGC radar, satellite, & cloud maps on your phone, widget, & car display` | Plain-English "car display" + "satellite" phrasing may convert broader weather users better than "Earth observation". | Store listing conversion rate | 14 days | Planned |
| **AB-04** | **Promo Video** | 30-second in-app demo video enabled | Static Feature Graphic only (no video) | Showing smooth 6-hour playback and Android Auto coexistence increases installer retention. | Retained first-time installers | 14 days | Planned |

---

## Experiment Rules
1. Never run two overlapping experiments that touch the same locale (`en-US`) at the same time.
2. Keep a 50/50 traffic split until Play Console declares a clear winner (90%+ confidence interval).
3. Log every result (winner, lift %, and date applied) directly in this table before starting the next test.
