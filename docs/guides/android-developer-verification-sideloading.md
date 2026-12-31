# Android Developer Verification (2027) & Sideloading `app.geosweep`

Google's **Android Developer Verification** is a platform security requirement that links every Android app's package name (`app.geosweep`) and release signing key (`geosweep-upload.jks`) to a verified developer identity—even when the app is distributed completely outside the Google Play Store.

---

## 1. Rollout Timeline

- **September 30, 2026:** Enforcement began on Play-certified Android devices (Android 8 / API 26+) in Brazil, Indonesia, Singapore, and Thailand for major participating third-party app stores.
- **2027 and beyond** — Google describes [global expansion](https://developer.android.com/developer-verification) on certified devices. Check the current account, region, and installation source before publishing a release. GeoSweep registration requires owner confirmation.

---

## 2. How It Affects Sideloading

| Installation Method | Affected by 2027 Rules? | User Experience if `app.geosweep` Is Unregistered |
| :--- | :--- | :--- |
| **Direct APK Download** (GitHub Releases, browser, Obtainium) on Play-certified Android | **Where enforced** | Blocked by default (*"App from unverified developer not installed"*). Requires completing Android's one-time 24-hour **Advanced Flow**. |
| **USB / Wireless ADB** (`adb install`) | **No (Exempt)** | Installs immediately with no registration and no 24-hour waiting period. |
| **De-Googled / Uncertified Android** (e.g., GrapheneOS, LineageOS without Google services) | **No (Exempt)** | Installs normally; the verifier service only runs on Play-certified Android devices. |

---

## 3. What the 24-Hour "Advanced Flow" Looks Like

If a user on a certified Android device tries to sideload an APK from an unregistered developer once global enforcement is active, they can still install it—but they must complete a one-time **Advanced Flow** designed to prevent social-engineering scams:

1. Enable **Developer Options** in Android Settings.
2. Open **Apps from unverified developers**, unlock with PIN/biometrics, and confirm they are not being pressured to change the setting.
3. **Restart the device** to begin a mandatory **24-hour waiting period** (changing the system clock does not bypass it).
4. Return after 24 hours, re-authenticate, and allow unverified apps for either 7 days or indefinitely.
5. Tap **Install anyway** on the installation prompt.

> Check the instructions on the device. The advanced flow applies to installing unverified apps where enforcement is active.

---

## 4. Distribution Options for `app.geosweep`

Registering in the **Android Developer Console** is separate from publishing on Google Play. You do **not** have to publish on the Play Store, create store listings, or run the 14-day / 12-tester closed beta.

| Option | Requirements | Sideload User Experience (2027+) |
| :--- | :--- | :--- |
| **Register in Android Developer Console** *(Recommended for public GitHub Releases)* | $25 one-time fee + identity verification; register `app.geosweep` and your `geosweep-upload.jks` signing key | **Normal sideload install.** No Developer Options and no 24-hour wait. |
| **Limited Distribution Account** | Free, no government ID verification | Normal install, capped at small-scale distribution (**up to 50 devices**). |
| **Stay Unregistered** | Free, no setup | Blocked by default on certified devices unless the user installs via `adb install` or completes the one-time 24-hour Advanced Flow. |

---

## 5. Recommended Path for GeoSweep

- **Personal use or small test group (up to 50 devices):** Use the free **Limited Distribution Account** or install via `adb install`.
- **Public GitHub Releases (unlimited users):** Register `app.geosweep` and your `geosweep-upload.jks` signing certificate in Google's **Android Developer Console** before full global enforcement so users downloading from GitHub or `geosweep.app` get a frictionless install.
