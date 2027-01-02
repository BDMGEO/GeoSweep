# Android Location and GNSS Diagnostics

Use this guide when the map dot drifts, the heading arrow points the wrong way, or the receiver sees satellites without using them. Check the phone while stationary.

The v1.1.2 Android dashboard introduced in [commit 6ef750e](https://github.com/BDMGEO/GeoSweep/commit/6ef750e3108acd92dc9ab1e331799e4b9d6b91cb) includes **Overview**, **Skyplot**, **Spectrum**, and **Lab**. If you see only a list of satellite counts, your build has the earlier summary. The [browser app](../components/browser-app.md) uses browser geolocation. The native instrument panel is available on the Android phone, outside the widget and Android Auto displays.

## Get a Reading

1. Enable device location and grant GeoSweep location access while using the app. On Android versions that offer a choice, select **Precise** for satellite telemetry. Approximate access can still supply a map position. You can pan, zoom, and browse radar without granting location.
2. Open the phone map and use **Locate Me** to return to your position. Give the receiver a clear view of the sky. Opening Diagnostics alone does not start a new satellite acquisition.
3. Open the map’s quick settings menu, choose **Diagnostics**, and scroll past radar time-slice health to **GNSS & location engine**. You can also open Diagnostics from **Settings & About**.
4. Read the provider, accuracy, and fix age together. For a second reading, compare the same phone in an open area and behind glass. Allow several updates in each place.

**FUSED (Platform)** identifies Android’s combined provider. **GPS (GNSS)** identifies the satellite provider. **Network (Platform)** identifies a network position. A platform position can remain available with no satellite lock. The badge describes the accepted map fix. The charts describe signals reported by the receiver, which can update at a different time.

## Understand the Map Position

GeoSweep can start with a saved position while it waits for a fresh fix. The shared session normally requests updates every 2 seconds while moving and every 10 seconds when stationary. Actual delivery depends on Android and the device. **Lab → Fix age** shows the age of the live sample. **Fix rate** uses the interval between accepted fixes when available.

The app marks a live location stale after 30 seconds without a fresh sample. With precise access and an existing fix, a new reading with more than 250 m of horizontal uncertainty can also leave the previous position marked stale. Radar has a separate 10-minute freshness threshold. A current radar frame says nothing about the age of your position.

The heading arrow can use the compass while stationary and course over ground while moving. **Heading** in Lab identifies the active source. **Course** shows the direction of travel reported by the location provider when present. Rotating a stationary phone changes its orientation without changing its course. Range rings show distances from the position used by the map. An uncertain centre shifts every ring.

## Read the Lock Summary

| Reading | What it means | What to check |
| --- | --- | --- |
| Lock score | A 0–100 summary of precision (35%), signal (30%), geometry (20%), and diversity (15%). | A score needs at least four distinct satellites in use and a positive accuracy estimate. A simulated or external fix marked as mock is capped at 50. The score is a heuristic, not a probability. |
| Accuracy (68%) | Android’s estimated horizontal radius around the reported position. | The 95% value assumes symmetric Gaussian errors. For example, a 10 m radius becomes about 16.2 m. Reflections can produce larger errors. |
| Mean C/N₀ | Carrier strength relative to noise density, averaged over usable measurements from channels in the fix. | Below 25 dB-Hz is weak, 25 to below 35 is intermediate, and 35 or higher is strong. A low reading alone cannot identify the obstruction. |
| Active Channels | Signals used / visible, with a separate count of unique space vehicles (SVs). | A GPS satellite tracked on L1 and L5 contributes two channels and one SV. A strong fix can leave many visible channels unused. |
| Time to First Fix (TTFF) | Time Android measured from the start of acquisition to the first fix. | Under 5 s is hot, 5–25 s warm, and over 25 s cold. **Warm Lock** without a time means a lock is present but the timing event was unavailable. **Acquiring** means there is no qualifying lock yet. |
| HDOP and UERE | Horizontal dilution of precision describes how satellite geometry amplifies error. The displayed range-error estimate divides reported accuracy by HDOP. | A high HDOP suggests poor sky distribution. Low HDOP with weak C/N₀ points toward reception as a possible constraint. The geometry estimate and Android’s fused accuracy can describe different inputs. |

Tap an explanation chip for additional context. Tap it again to collapse the answer. A missing value means the inputs were unavailable or insufficient. A blank geometry value can occur even with four satellites if their directions do not support an independent solution.

## Explore the Four Views

On a narrow screen, scroll the selector horizontally if needed. At a window width of 600 dp or more, all four views appear together in two columns.

### Overview

Expand a constellation to see satellite IDs, observed bands, signal levels, and whether each satellite contributed to the fix. The bar represents the fraction of **channels** in use. A satellite counts as used if any of its channels contributed. A row showing several bands does not mean every satellite uses all of them.

- **BeiDou visible, zero used.** The receiver selected other signals. Reception, firmware, and regional settings can influence that selection. Android does not identify the cause.
- **SBAS visible, zero used.** A regional label such as WAAS identifies an augmentation satellite by its reported ID. Android’s ranging flag cannot establish whether the receiver applied corrections.

### Skyplot

The outer ring is the horizon. Move inward through 30° and 60° to the point overhead at 90°. North is at the top by default. **Heading Up** rotates the display with the current heading when a live position is available.

Tap or drag to inspect the nearest satellite. Filled markers indicate use, hollow markers indicate visibility only, a ring marks multiple bands in use, and a tick marks a reported reflection indicator. A satellite without usable angular data may appear only in Overview. The inspector lists the channels for the selected satellite, including frequency and orbit data availability.

TalkBack actions include **Inspect strongest satellite**, **Read constellation summary**, and **Read DOP geometry**. The snapshot menu’s **Calmer Motion** preference reduces motion and flattens the gauge waves.

### Spectrum

Read channels from strongest to weakest. Dashed guides mark 40, 30, and 25 dB-Hz. Outlined bars distinguish lower-frequency channels, dim bars indicate tracking only, and a tick shows the baseband reading where available. Tap a bar or use **Inspect strongest signal** and **Inspect next channel** to read the details. Compare the same band and device over time.

### Lab

- **Geometry.** HDOP, VDOP, PDOP, TDOP, and GDOP describe horizontal, vertical, three-dimensional position, time, and combined geometry respectively. Lower values generally indicate better geometry. The receiver’s NMEA estimates can differ because the app uses its own unweighted satellite geometry.
- **Height and motion.** WGS84 height is measured above the ellipsoid. Mean sea level (MSL) height uses a different reference. Geoid separation is WGS84 height minus MSL height. Android 14 and later can supply or convert MSL height. Receiver-reported NMEA height has its own entry. Compare heights only after checking the reference and uncertainty.
- **Receiver and signal health.** Raw measurements may include clock bias and drift, automatic gain control (AGC), accumulated delta range (ADR), resets, cycle slips, and multipath indicators. Interruptions can accompany normal receiver power management. A capability flag does not guarantee live measurements.
- **Integrity.** The panel can flag sudden changes in gain and signal, clock offsets, or disagreement between recent GPS and network positions. A mock flag can also come from an external receiver. GeoSweep suppresses integrity alerts for mock fixes. These checks cannot establish interference or spoofing.

## Copy or Save a Snapshot

Choose **Copy Redacted Snapshot** for a JSON summary on the clipboard, or open **GNSS snapshot options** and choose **Export Redacted JSON** to select a file destination. The summary includes score, counts by constellation, and available accuracy, timing, signal, and horizontal geometry values. It omits raw receiver sentences and exact coordinates by default.

With a live fix, **Include Coordinates Once** changes the next copy or export to include latitude and longitude. Check the button label before proceeding. The selection resets when the snapshot is prepared, even if you cancel the file picker. Review any file before sharing it. This control is separate from the sheet’s redacted diagnostics log and optional drive-track recording. See the [privacy policy](../../PRIVACY.md).

The same menu offers **View NMEA** for a local view with position fields withheld. On supported Android 12+ devices, **Continuous Phase** requests full tracking, which may increase power use. Close Diagnostics when finished to release its raw measurement and NMEA listeners. The map can continue receiving location updates.

## Troubleshooting

| Symptom | Next step |
| --- | --- |
| Precise permission required | Choose **Enable Precise Location**, review the app’s Android permission settings, then return to the map. |
| Location disabled, standby, or no provider | Enable device location, return to active map tracking, and wait for a fresh fix. Reopen Diagnostics if callback registration failed. |
| No GNSS receiver or missing raw data | Check the device capabilities in Lab if available. Standard status can work without AGC, raw measurements, or NMEA. |
| Position drifts indoors or after a tunnel | Check fix age, accuracy, satellite distribution, and provider again in open sky. A network position may continue while the receiver reacquires satellites. |
| Unexpected mock or external fix | Check whether a test provider or external receiver is supplying the Android position. |
| Persistent acquisition problems | Record a redacted snapshot first. **Clear Aiding Data…** requests a device-wide satellite assistance reset after confirmation. It can delay subsequent fixes for other apps too. Receiver support varies. A request acknowledgement does not confirm a reset. |

For implementation details, see [location, heading, and range rings](../components/location-heading-range-rings.md). See [implementation status](../implementation-status.md#android-gnss-dashboard) for the limits of the test evidence.
