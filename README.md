# GlyphOverlay

A screen overlay for Android that recognises the glyph menu in *Ingress* and shows you
which glyph sits in each slot — and, if you want, draws the sequence for you through the
accessibility service. No root, no network access, no account data touched.

> **Read the [disclaimer](#disclaimer) before using it.** Automating input in a game can
> violate the publisher's terms and cost you your account.

**Origin.** This began as a behaviour study of an existing overlay app; the implementation
is independent. The source here is a Kotlin project written for this repository; the
reverse-engineering notes and analysed APK it started from are not part of it.

---

## What it does

| | |
|---|---|
| **Recognises the glyph field** | Reads the screen through MediaProjection and matches the 11 nodes of the glyph grid. |
| **Labels every slot** | Draws the glyph name next to each node, so you see what you are about to draw. |
| **Completes partial sequences** | Recognised glyphs plus the slot count are matched against a built-in sequence database. |
| **Draws automatically (optional)** | Traces the strokes through an accessibility service, including detours around obstacles. |
| **Adapts to your device** | All geometry comes from an importable JSON profile — no rebuild per device. |
| **Runs fully offline** | The app declares no `INTERNET` permission, so Android blocks any network access. |

## Requirements

- Android **8.0 (API 26)** or newer. Tested on a Pixel 9a (Android 17).
- **No root required.**
- A screen-recording prompt has to be accepted each time the overlay starts — that is an
  Android requirement, not a limitation of this app.

## Quick start

1. Download the APK from the **Releases** page of this repository and install it.
2. On first start the app asks you to **choose your own package name**. The released build
   ships as `com.aol.example` and keeps the overlay locked until you create your own copy;
   the dialog opens the rename screen for you directly.
3. In the new copy: open the app and follow the built-in setup assistant. It lists exactly
   which permissions are still missing.
4. Load a **device profile** (see below). Without one the overlay refuses to start,
   because every coordinate depends on your screen.
5. Press **START** and accept the screen-share dialog.

### Building it yourself

See [BUILDING.md](BUILDING.md). Short version:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug        # -> app/build/outputs/apk/debug/app-debug.apk
```

## Device profiles

The app contains no built-in device profiles. Geometry is loaded from a small JSON file
once and stored inside the app.

**Create a profile from a screenshot** — open ([Profile Creator](https://resonatorresonate.github.io/deviceprofilecreator/))

1. Take a screenshot of the Ingress glyph menu at full resolution.
2. Drop it into the tool and press **Auto-calibrate**, or set the eight anchor points by hand.
3. Check the built-in detection test: the preview dots must land exactly on the game dots.
4. Press **Download .json**. The tool validates the file against the same rules the app
   uses, so what downloads should also import.

**Import it into the app** — copy it to the phone and use
*Settings → DEVICE PROFILE → IMPORT*, or press START while no profile is loaded:

```bash
adb push mydevice.json /sdcard/Download/
```

Every field of the file is listed in the calibrator: the eight anchors map one-to-one onto
`screenWidth`, `screenHeight`, `stateHalfWidth`, `stateActiveY`, `stateY`, `stateInputY`,
`glyphMinX_raw`, `glyphMinY_raw`, `glyphMaxY_raw` and `glyphRadius_raw`. Unknown keys are
ignored, so a profile stays readable for older versions of the app.

Profiles for other devices are welcome as issues or pull requests — attach the `.json` and
say which phone it is for.

## Permissions

| Permission | Needed for | Required? |
|---|---|---|
| Display over other apps | the overlay itself | **yes** |
| Screen recording | reading the glyph field | **yes** (asked on every start) |
| Notifications | keeps the foreground service alive, warns you when something fails | recommended |
| Accessibility → GlyphOverlay | automatic drawing | only if you use autodraw |
| Ignore battery optimisation | prevents the OEM from killing the service mid-sequence | recommended |
| Install unknown apps | only for the rename feature below | optional |
| Usage access | knowing whether Ingress is in the foreground, so the overlay hides itself otherwise | optional, off by default |

Nothing else is requested. There is no location, contacts, storage-management or network
permission.

## Automatic drawing

Turn it on in settings, then grant the accessibility permission. The service performs the
strokes as if you had drawn them, which means:

- the phone must be unlocked and Ingress in the foreground,
- Android may restart the service; the app shows a notification when it notices,
- some OEM skins (Xiaomi/OPPO/vivo) kill background services aggressively — disable battery
  optimisation for this app.

## Renaming the package

The published build ships as `com.aol.example` and **refuses to draw an overlay under that
name**. On first start a dialog explains this and offers *RENAME PACKAGE NOW*, which opens
the rename screen straight away.

*Settings → PACKAGE NAME* builds a copy of the app under a name you choose, signs it with a
throwaway key generated on the device, and asks Android to install it. The purpose is that
your installation is not identifiable by its package name. It is not an anti-cheat bypass
and it hides nothing from the game — the app never reads game memory either way.

The new copy is a **separate app**: permissions and the device profile have to be set up
again in it. Afterwards the old, still locked copy offers to remove itself, which you
confirm in the system dialog — Android allows no silent uninstall. If you decline, it just
stays installed until you remove it by hand.

Debug builds, and builds made with your own `-PappId`, are not locked; see
[BUILDING.md](BUILDING.md).

## Privacy

Worth stating plainly, because it is verifiable rather than a promise:

- The manifest declares **no `INTERNET` permission**, so the OS blocks any socket.
- No analytics, no ad SDK, no crash reporting, no account or token handling.
- Debug screenshots (only when you enable developer tools) are written to the app's private
  storage and are deleted when a new session starts.
- The app log lives in the app's private directory and leaves the phone only if you share it.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Nothing appears on screen | No device profile loaded, or the profile was calibrated for a different resolution. Import the right one. |
| Overlay shows, but names are wrong | The profile's node positions do not match your device. Re-calibrate; the left/right margins are the usual culprit. |
| Detection stops after unlocking the phone | Android ended the screen recording. Press START again — this is per-OS behaviour. |
| Autodraw does nothing | The accessibility service is not connected (check the notification), or the profile has autodraw switched off. |
| Service dies randomly | Battery optimisation. Allow the app to run in the background. |
| Import rejected | The error message names the offending field. Re-check it against the field names in section 3 of the calibrator. |

## Limitations

- Screen resolution changes (folding devices, some split-screen modes) are not tracked while
  the overlay runs; restart it after rotating a foldable.
- Recognition is colour-based, so an unusual game skin or a bright background can confuse it.
- Portraits are read from the screenshot, not from the game's internal state; the app never
  reads game memory.
- Only the glyphs known in the bundled database get named; unknown shapes are shown as
  positions only.

## Developer tools and the passcodes

Two dialogs are gated behind a passcode, and all three codes are in the source:

| Where | Code | Opens |
|---|---|---|
| Settings → tap the title five times | `imyoura11y` | the accessibility section, and switches on automatic drawing |
| Settings → tap the title five times | `debugme!` | developer tools: debug screenshots, node/radius/bitset tuning, screen-data dump, log export |
| Brain-check opt-out dialog | `icarusandthesun` | turning the occasional deliberate miss off |

These are **convenience gates, not security**: the source is published, so anyone can read
the codes. They exist because these switches change behaviour in ways that confuse people
who do not expect them, and because the developer tools store screenshots of your screen in
the app's private storage — you have to ask for that on purpose. Nothing here is meant to be
hidden from a user who reads the code.

## Disclaimer

This tool interacts with a third-party game on your own device. Automating input may breach
the game's terms of service and can lead to restrictions or loss of your account. You use
it at your own risk; the authors accept no liability. It does not modify the game, read its
memory, or access any network service.

## License

GNU GPLv3 — see [LICENSE](LICENSE).

```
SPDX-License-Identifier: GPL-3.0-only
```

GlyphOverlay is free software: you can redistribute it and/or modify it under the terms of
the GNU General Public License as published by the Free Software Foundation, version 3.
Any derivative or extended version must be offered under the same licence, and the source
has to stay available. That is a deliberate choice: fixes and device profiles should flow
back rather than disappear into closed builds.

The AndroidX, Kotlin and Material components this app builds on are Apache-2.0 licensed,
which combines without problem with GPL-3.0 for the finished APK.

