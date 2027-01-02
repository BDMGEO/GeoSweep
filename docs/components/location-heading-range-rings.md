# Location, Heading, and Range Rings

## Runtime Shape

`LocationSessionManager` in `:app` is the shared owner of the current location,
fused heading, diagnostics telemetry, and GNSS receiver-session clock. Phone and
car map surfaces acquire identity-based leases; the first lease starts the
session and the last release tears it down. This prevents overlapping phone/car
surfaces from registering duplicate location and heading callbacks. The widget
uses its own persisted viewport and overlay renderer rather than joining this
live session.

The location implementation uses Android `LocationManager` through AndroidX
Core (`PlatformLocationSource`), not a Google Play Services location client.
On Android 12 and newer it considers the framework `fused` provider, then GPS,
network, and passive providers; it listens to each enabled provider available
on the device. GPS is excluded without precise permission. Coarse-only access
uses low-power quality and permitted non-GPS providers. A provider's presence
and quality remain device and OS dependent.

## Location Session and Persistence

The session starts with the 2-second `DRIVING` profile. `GnssProfileTracker`
uses accepted fix speed and elapsed time to change to the 10-second
`STATIONARY` profile after 30 seconds at low speed; moving again restores the
driving cadence. Requests set minimum update interval to half the profile
interval and zero minimum distance. A change of profile cancels and recreates
the provider flow. Provider callbacks retain the better sample using elapsed
time and accuracy, and the session rejects out-of-order samples.

Cached startup data and active fixes have distinct states. The persisted
app-private last valid coordinate and a fresh platform last-known fix can seed
`Cached` state, but neither counts as a live GPS fix or invokes the valid-fix
callback. Session fixes must have valid coordinates and a fresh monotonic
sample time (30-second maximum age, 2-second future tolerance). With precise
permission, a fix whose reported horizontal uncertainty exceeds 250 m does not
replace the last coordinates and causes stale state; coarse fixes remain
usable. An active-consumer watchdog checks fix freshness every second and marks
the live position stale when it expires. Releasing the last lease changes live
or stale coordinates to cached state and clears current telemetry.

The store keeps coordinates rounded to three decimal places and writes only
after at least 250 m of movement. It is app-private and excluded from backup.
The user-facing clear action removes the persisted point. Mock fixes, including
external Bluetooth/USB receiver fixes surfaced by Android as mock locations,
are accepted by the location session; diagnostics labels mock state and
suppresses integrity alerts that would be misleading for simulated fixes.

`LocationForegroundService` takes a normal session lease while its ongoing
notification is active. Its start path accepts foreground coarse or precise
permission and promotes itself as a location foreground service. The manifest
does not request background location; a service start is still subject to
Android's foreground-service start restrictions. Phone/car lifecycle owners
release their own leases, and service stop/destruction releases its lease.
Identify is separate: location updates do not trigger EDR or other Identify
network requests.

## Heading Fusion

`HeadingSensorFusion` prefers Android's rotation-vector sensor, falling back to
the geomagnetic rotation vector. It remaps axes for display rotation, applies
an upright-tilt adjustment, and adds `GeomagneticField` declination to produce
a true-north heading. Declination is refreshed on location changes after its
60-second cache lifetime. Sensor and display listeners start and stop with the
location session.

`AUTO` uses compass while stationary and GPS course while moving. The fusion
state enters driving at 2.2 m/s and exits at 1.2 m/s; GPS course remains fresh
for 3 seconds. GPS course uses an Android bearing when available, with a
displacement-derived great-circle bearing fallback when fixes provide at least
4 m displacement. The fallback also estimates speed. Circular smoothing uses
an alpha of 0.78 for the automatic GPS transition and 0.25 otherwise, and
suppresses same-source emissions smaller than one degree. `GPS_ONLY` and
`COMPASS_ONLY` are supported modes. Compass reliability is exposed from the
sensor accuracy callback. These are implemented behaviors, not evidence of
physical compass or receiver performance.

## GNSS Dashboard and Signal Geometry

The diagnostics card's `GnssStatusMonitor` requires precise location and an
enabled GPS provider. It reports permission required, hardware unavailable,
location disabled, standby, callback failure, or active status. Active status
includes visible and used-in-fix channel counts, per-constellation totals,
mean C/N₀ of used channels, time to first fix (TTFF), receiver-session start,
and signal records. Multiple frequency channels can belong to one satellite;
the UI shows both channel counts and unique satellite counts (constellation +
SVID).

The Overview, Skyplot, Spectrum, and Lab lenses consume these records. Signal
records can include constellation, SVID, C/N₀, elevation, azimuth, used-in-fix
flag, carrier frequency, baseband C/N₀, ephemeris/almanac flags, and code
type where Android exposes it. The skyplot is a receiver-reported azimuth and
elevation view; the spectrum lens ranks channel C/N₀ and distinguishes used
from tracking-only channels. Availability and meaning vary by Android release
and receiver. Raw measurements, NMEA, code type, carrier, and baseband fields
are capability-dependent, not guaranteed.

The dashboard's DOP estimate uses distinct used satellites with valid
azimuth/elevation to form an ENU-plus-clock geometry matrix. Fewer than four
usable satellites, singular geometry, or invalid inputs produce no DOP. Its
accuracy display uses Android's reported horizontal accuracy as a 68% radius;
the 95% radius is a Rayleigh/Gaussian conversion and is an estimate, not a
measured confidence guarantee. The displayed UERE approximation divides the
reported radius by HDOP.

The 0–100 lock score is a UI heuristic, not a receiver integrity guarantee.
It is zero when fewer than four unique satellites are used or a positive
accuracy radius is unavailable. Otherwise it combines four normalized
components:

| Component | Weight | Input and normalization |
| --- | ---: | --- |
| Precision | 35% | Log-scaled reported 68% accuracy radius from 1.5 m (100) to 60 m (0), clamped to 0–100 |
| C/N₀ | 30% | Mean positive used-channel C/N₀ from 15 dB-Hz (0) to 42 dB-Hz (100), clamped |
| Geometry | 20% | HDOP mapped from 6 (0) to 0.8 (100), clamped; missing or HDOP >= 8 scores 0 |
| Diversity | 15% | 65% for up to three active constellations, 20% for up to 18 used satellites, and 15% for up to a 50% dual-band used-satellite ratio |

Each component is capped at its range, the weighted result is truncated to an
integer, and a mock fix caps the score at 50. `Precision Lock`, `Good Lock`,
`Fair Lock`, and `Degraded Lock` labels use score thresholds of 85, 70, and 50;
the separate acquisition condition still reports no lock until four unique
satellites are in use. Multipath, atmospheric effects, receiver calibration,
and actual position error are not fully represented by the score.

## RF and Integrity Signals

`DiagnosticsGnssMonitor` registers raw measurement and NMEA callbacks while its
flow is collected, moves callbacks to a dedicated handler thread, and removes
them when collection ends. It reads receiver capabilities first. On Android 12
and newer, the user can request full tracking; that mode can increase power
use. The monitor can derive measurement counts, C/N₀ and baseband means,
carrier frequencies, clock fields, AGC, cycle slips/resets, multipath flags,
and parsed NMEA fix/HDOP/PDOP/VDOP summaries. It may also expose altitude
telemetry and the navigation-time offset when receiver fields are available.

`GnssIntegrity` compares recent RF and clock samples and checks independent
fresh GPS and network fixes. Its alerts are diagnostic indicators:

- RF transient requires at least three usable samples, an AGC change of at
  least 3 dB, and a C/N₀ drop of at least 5 dB-Hz versus the prior-window
  median.
- Clock-offset alert requires a drift-compensated bias residual of at least
  1,000 ns. Navigation-time warning requires a GNSS-to-device UTC offset jump
  of at least 250 ms and receiver full-bias and leap-second data.
- Network/GPS disagreement compares distinct, valid, non-mock fixes no older
  than 30 seconds. The warning threshold is the larger of 100 m and three
  times the root-sum-square of reported fix accuracies.
- Multipath and carrier-phase alerts summarize raw measurement flags. They do
  not prove that multipath caused a position error or that carrier phase is
  suitable for RTK.

Integrity calculations retain only the current callback window and scalar
summaries; the `GnssIntegrity` model does not retain or export coordinates.
Mock-location inputs suppress integrity alerts. Receiver support, OS behavior,
environment effects, and physical accuracy remain external runtime questions.

## Snapshot Export

The dashboard offers clipboard copy and JSON document export. The default
redacted snapshot is built from a positive allowlist: lock score, used/visible
channel and unique satellite counts, mean C/N₀, TTFF, 68%/estimated 95%
accuracy, HDOP, and constellation counts. It excludes NMEA, device identifiers,
raw location objects, RF histories, and integrity sample coordinates. A
separate one-shot **Include Coordinates Once** option adds latitude and
longitude from the current live fix to the next copied or exported snapshot;
the toggle clears after snapshot creation. Exported JSON is passed through the
diagnostics text sanitizer. The NMEA viewer is a separate on-screen action and
labels coordinates withheld.

## Range Rings

`RangeRingGeometryBuilder` builds three spherical great-circle rings centered
on the current map coordinate: 1, 2.5, and 5 miles, or labels of 1.6, 4.0, and
8.0 km in metric mode. It samples 72 vertices and uses the project's mean
Earth radius; the result is not an ellipsoidal WGS84 geodesic and no error
bound is claimed. Coordinates are GeoJSON longitude/latitude order. Segments
are split at the antimeridian by `AntimeridianRingSplitter`. The phone and car
map overlays consume the shared builder; the widget draws its location and
rings independently through `WidgetLocationOverlayRenderer`. Ring visibility
is controlled per map surface.

## Verification Boundary

JVM tests cover provider selection/ordering and location-state rules, heading
math and transitions, GNSS diagnostics calculations, and ring geometry,
including polar and antimeridian cases. They do not establish provider
availability, physical GNSS or compass accuracy, battery use, tunnel recovery,
OEM receiver capabilities, or phone/car/widget rendering on hardware. The
physical GNSS, compass, and tunnel checks remain pending in the [QA matrix](../QA_TEST_MATRIX.csv).
See [implementation status](../implementation-status.md) for the current
verification record.
