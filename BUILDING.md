# Building GlyphOverlay from source

## Requirements

| Tool | Version |
|---|---|
| Android Studio | Hedgehog (2023.1.1) or newer |
| Android SDK | install Platform **34** (compileSdk 34) |
| JDK | 17, 20 or 21 (Android Studio ships one; newer JDKs break this toolchain) |
| Android NDK | not required |

Build tooling: Gradle **8.4** (delivered by the wrapper, nothing to install), Android Gradle
Plugin 8.2.0, Kotlin 1.9.0. Every dependency comes from Maven Central or the Google Maven
repository — no private repository is needed.

## Getting the source

```bash
git clone https://github.com/resonatorresonate/glyphoverlay.git
cd glyphoverlay          # the folder is named after the repository
```

In Android Studio: **File → Open** and select the folder. Android Studio writes
`local.properties` itself with your SDK path; that file is deliberately not checked in,
because it contains a path from your machine.

### Building from the command line

Without `local.properties`, Gradle needs the SDK path as an environment variable, otherwise
it fails with "SDK location not found":

```bash
# Windows (PowerShell)
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA_HOME    = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug

# Linux / macOS
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME="/path/to/jdk-21"        # e.g. the jbr folder inside Android Studio
./gradlew assembleDebug
```

There is no hard-wired `org.gradle.java.home` any more — it broke the build on every machine
that kept its JDK somewhere else. Instead the root `build.gradle` checks the running JVM and
stops with a readable message if it is outside 17-21:

```
This project needs JDK 17, 20 or 21, but Gradle runs on Java 25.
Kotlin 1.9.0 cannot parse newer version strings and dies with "IllegalArgumentException: 25".
```

Without that check the failure shows up much later as a lint crash
(`lintVitalAnalyzeRelease … InvocationTargetException`), which looks like a code error but is
only the JDK. Fix: install a JDK 17 or 21 and point `JAVA_HOME` at it, or add
`org.gradle.java.home=/path/to/jdk-21` to your local `gradle.properties`.

## Debug build (no keystore needed)

```bash
./gradlew assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

To install straight onto a connected phone (USB debugging enabled):

```bash
./gradlew installDebug
```

## Release build (your own keystore)

Without `keystore.properties`, `assembleRelease` still runs but produces an **unsigned** APK
(`app-release-unsigned.apk`). The signing block in `app/build.gradle` is conditional and is
only applied when that file exists.

1. Create a keystore once:

   ```bash
   keytool -genkey -v -keystore app/keystore/keystore -alias key0 -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Copy `keystore.properties.example` to `keystore.properties` and fill it in:

   ```
   storeFile=keystore/keystore
   storePassword=<your password>
   keyAlias=key0
   keyPassword=<your password>
   ```

3. Build:

   ```bash
   ./gradlew assembleRelease
   ```

`keystore.properties`, `app/keystore/` and `local.properties` are listed in `.gitignore`, so
they never reach the repository. Do not publish a keystore you also use for Google Play or
for an existing installed app.

## Loading a device profile

The app contains no built-in device profile. On first start — or whenever no profile is
loaded — the **START** button opens a file picker instead; the alternative route is
*Settings → DEVICE PROFILE → IMPORT*.

Ready-made profiles for known devices are in `device_profiles/`. The format and every field
are documented in [device_profiles/README.md](device_profiles/README.md). To create a profile
for a device that is not listed, use the
[Device Profile Calibrator](https://resonatorresonate.github.io/deviceprofilecreator/) — it
runs entirely in the browser and downloads a file the app accepts.

During development, pushing the file is the fastest route:

```bash
adb push device_profiles/pixel9a.json /sdcard/Download/pixel9a.json
# then in the app: Settings -> DEVICE PROFILE -> IMPORT -> pick the file
```

## Changing the package name

### The published build insists on a first rename

A release APK that still runs under the stock id `com.aol.example` will not show an overlay.
The main screen reports *Package name must be changed first*, START is disabled, and
`OverlayService.onStartCommand` refuses the job as well — so an old notification action or a
leftover intent cannot get past it either. Settings stay reachable, because that is where the
rename lives.

The condition is `!BuildConfig.DEBUG && packageName == <stock id>`, and the stock id is stored
Base64 encoded. That encoding is not obscurity: the repacker rewrites plain occurrences of the
old name in the DEX when the new name has the same length, which would have turned the check
into "am I different from myself" and forced a second rename in every renamed copy forever.

What follows from it:

- Debug builds are never gated, so `./gradlew installDebug` keeps working.
- A build made with your own `-PappId=...` is not the stock id, so it runs unlocked.
- After a rename the new copy is a normal, separate app. The old, still gated copy offers to
  remove itself through the system dialog (`Intent.ACTION_DELETE`), which you have to confirm —
  Android does not allow a silent uninstall.

### Two ways to rename

**Inside the app** — *Settings → PACKAGE NAME → RENAME APP*, then **CREATE AND INSTALL**.
The app builds a copy under the name you choose, signs it with a key generated on the device
and opens the system install dialog. Any name is allowed. Afterwards the copy is a separate
app: overlay, accessibility and notification permissions have to be granted again, and the
device profile has to be imported again. The app you are using stays installed until you
remove it.

**At build time** — in `app/build.gradle`:

```groovy
applicationId project.findProperty('appId') ?: 'com.aol.example'
```

```bash
./gradlew assembleRelease -PappId=de.example.random
```

The code is package-neutral (`packageName` instead of `BuildConfig.APPLICATION_ID`, helpers
in `config/AppIdentity.kt`), so both routes work without further changes.

## Source layout

```
app/src/main/java/com/aol/calculator/   Kotlin sources, including the autodraw service
app/src/main/res/                       layouts, strings (en/de), drawables
app/src/main/AndroidManifest.xml        declaration of every component
device_profiles/                        ready-made profiles as JSON
```

Profiles for new devices are made with the
[Device Profile Calibrator](https://resonatorresonate.github.io/deviceprofilecreator/), a
separate page that runs in the browser and needs no install.

There is only one source set. The former `src/a11y` folder (accessibility) has been moved
completely into `src/main`, so there is no second variant and no `sourceSets` rearrangement
any more.

## Known build quirks

- Release builds contain no trace of the application id in the DEX (R8 removes
  `BuildConfig.APPLICATION_ID`), debug builds contain it once. That is expected.
- `resources.arsc` must stay **stored uncompressed and 4-byte aligned** for targetSdk 30+.
  `apksigner verify` does not check this; the installer does, and it reports
  "File not fully present due to incremental installation" when it is wrong.
- The app declares no `INTERNET` permission. Adding a dependency that needs the network
  therefore fails at runtime, not at build time — keep it that way.
