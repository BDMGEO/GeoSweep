# Local Development & Dual Emulation Guide (Conda + VS Code + Mobile + Android Auto DHU)

This guide sets up a self-contained Android build and emulation environment using **Conda** and **VS Code**, allowing you to preview both the **Phone UI** (emulating regular Pixel, Pixel XL, and S22 Ultra profiles) and the **Android Auto Desktop Head Unit (DHU)** side by side on your workstation.

---

## 1. Create the Conda Environment (JDK 17 + Android Command-Line Tools)

Android Gradle Plugin 8.x requires **JDK 17** (or JDK 21). Installing it inside Conda avoids polluting your system Java installation.

```bash
# 1. Create and activate the Conda environment
conda create -n geoauto-android -c conda-forge openjdk=17 wget unzip -y
conda activate geoauto-android

# 2. Create an Android SDK directory inside your home or conda prefix
export ANDROID_HOME="$HOME/Android/Sdk"
mkdir -p "$ANDROID_HOME/cmdline-tools"

# 3. Download Android Command-Line Tools (Linux x64 example; use mac/win zip if on macOS/Windows)
cd /tmp
wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -O cmdline-tools.zip
unzip -q cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"

# 4. Persist environment variables in the Conda activation script
mkdir -p "$CONDA_PREFIX/etc/conda/activate.d"
cat << 'EOF' > "$CONDA_PREFIX/etc/conda/activate.d/android_env.sh"
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/extras/google/auto:$PATH"
EOF

# Reload environment
conda deactivate && conda activate geoauto-android
```

---

## 2. Install SDK Packages, Emulator & Android Auto DHU

Use `sdkmanager` to install the build tools, system images, emulator, and the **Android Auto Desktop Head Unit**:

```bash
yes | sdkmanager --licenses

sdkmanager \
  "platform-tools" \
  "platforms;android-35" \
  "build-tools;35.0.0" \
  "emulator" \
  "system-images;android-35;google_apis_playstore;x86_64" \
  "extras;google;auto"
```

---

## 3. Create Virtual Devices for Regular Pixel, Pixel XL & S22 Ultra Testing

Create two AVDs so you can test both compact standard Pixel screens and large XL/Ultra screens:

```bash
# Regular Pixel profile (compact 1080x2400 screen)
avdmanager create avd \
  -n "Pixel_Standard_API35" \
  -k "system-images;android-35;google_apis_playstore;x86_64" \
  -d "pixel_8"

# Pixel XL / S22 Ultra large-screen profile
avdmanager create avd \
  -n "Pixel_XL_Ultra_API35" \
  -k "system-images;android-35;google_apis_playstore;x86_64" \
  -d "pixel_8_pro"
```

---

## 4. Configure VS Code

1. Open your project folder (`GeoAutoMap`) in **VS Code**.
2. Install recommended extensions:
   - **Kotlin** (`fwcd.kotlin`) or **Kotlin Language** (`mathiasfrohlich.Kotlin`)
   - **Gradle for Java** (`vscjava.vscode-gradle`)
3. Point VS Code's Java/Gradle runtime to your Conda JDK (`$CONDA_PREFIX`) in `.vscode/settings.json`:
   ```json
   {
     "java.jdt.ls.java.home": "${env:CONDA_PREFIX}",
     "gradle.javaDebug.cleanOutput": true
   }
   ```

---

## 5. Run Both Mobile View and Android Auto Side by Side

### Step A: Launch the Phone Emulator & Install the APK
```bash
conda activate geoauto-android

# Start the phone emulator in the background
emulator -avd Pixel_Standard_API35 -gpu host &
adb wait-for-device

# Build and sideload the debug APK
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Step B: Enable Android Auto "Unknown Sources" on the Emulator (One-Time Setup)
1. On the emulated phone, open **Settings -> Connected devices -> Connection preferences -> Android Auto**.
2. Scroll to the bottom and tap **Version** 10 times until Developer Mode is enabled.
3. Tap the **three-dot menu** in the top right -> **Developer settings** -> enable **Unknown sources**.

### Step C: Forward ADB Port & Launch Desktop Head Unit (DHU)
```bash
# Forward Android Auto head unit socket over ADB
adb forward tcp:5277 tcp:5277

# Launch the Android Auto Desktop Head Unit window
desktop-head-unit
```

---

## 6. Deploying to Your Physical S22 Ultra / Pixel XL
1. Enable **Developer options** and **USB debugging** (or **Wireless debugging**) on the phone.
2. Enable **Unknown sources** in the phone's **Android Auto** Developer settings.
3. Run:
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
