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
2. Open the app and follow the built-in setup assistant. It lists exactly which
   permissions are still missing.
3. Load a **device profile** (see below). Without one the overlay refuses to start,
   because every coordinate depends on your screen.
4. Press **START** and accept the screen-share dialog.

### Building it yourself

See [BUILDING.md](BUILDING.md). Short version:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug        # -> app/build/outputs/apk/debug/app-debug.apk
```

## Device profiles

The app contains no built-in device profiles. Geometry is loaded from a small JSON file
once and stored inside the app.

**Create a profile from a screenshot** — open [`profile_calibrator.html`]([profile_calibrator.html](https://resonatorresonate.github.io/deviceprofilecreator/))
in any browser (it runs entirely locally, no upload):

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

Ready-made profiles for a dozen devices are in [`device_profiles/`](device_profiles/), and
[`device_profiles/README.md`](device_profiles/README.md) documents every field.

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

*Settings → PACKAGE NAME* builds a copy of the app under a name you choose, signs it with a
throwaway key generated on the device, and asks Android to install it. It exists so users
who prefer a non-descriptive package name have one; it is not an anti-cheat bypass.

After a rename the copy is a **separate app**: permissions and the device profile have to be
set up again, and the original stays installed until you remove it.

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
| Import rejected | The error message names the offending field. Compare against `device_profiles/README.md`. |

## Limitations

- Screen resolution changes (folding devices, some split-screen modes) are not tracked while
  the overlay runs; restart it after rotating a foldable.
- Recognition is colour-based, so an unusual game skin or a bright background can confuse it.
- Portraits are read from the screenshot, not from the game's internal state; the app never
  reads game memory.
- Only the glyphs known in the bundled database get named; unknown shapes are shown as
  positions only.

## Repository layout

```
LICENSE                      GNU GPLv3, full text
app/src/main/                all Kotlin sources and resources (single source set)
device_profiles/             ready-made profiles + format documentation
profile_calibrator.html      screenshot -> importable JSON profile
BUILDING.md                  how to compile, with and without a keystore
NOTES.txt                    architecture notes and known pitfalls for contributors
```

Three older helpers (`device_calibrator.html`, `node_calibrator.html`,
`profile_manager.html`) are still in the repository. They date from the time when profiles
were compiled into the app, so they print **Kotlin snippets** and refer to build flavours,
`sourceSets`, `config/profiles/` and `DeviceConfigRegistry` — none of which exist any more.
Useful for reading off measurements, not for producing a profile; use
`profile_calibrator.html` for that.

## Developer tools and the two passcodes

Two screens are gated behind a passcode, and both codes are in the source:

| Where | Code | Opens |
|---|---|---|
| Settings → tap the title five times | `debugme!` | developer tools: debug screenshots, node/radius/bitset tuning, screen-data dump, log export |
| Brain-check opt-out dialog | `icarusandthesun` | turning the occasional deliberate miss off |

These are **convenience gates, not security**: the source is published, so anyone can read
the codes. They exist because both switches change behaviour in ways that confuse people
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

