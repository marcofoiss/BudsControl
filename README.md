<div align="center">

<!-- Logo: add docs/logo.png, then uncomment -->
<!-- <img src="docs/logo.png" width="120" alt="BudsControl logo" /> -->

# 🎧 BudsControl

**A Material You companion app for OnePlus, OPPO and realme earbuds.**

[![Release](https://img.shields.io/github/v/release/marcofoiss/BudsControl?style=for-the-badge&include_prereleases)](https://github.com/marcofoiss/BudsControl/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/marcofoiss/BudsControl/build.yml?style=for-the-badge&branch=main)](https://github.com/marcofoiss/BudsControl/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/license-MIT-blue?style=for-the-badge)](https://github.com/marcofoiss/BudsControl/blob/main/LICENSE)

![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)

[![Stars](https://img.shields.io/github/stars/marcofoiss/BudsControl?style=flat-square)](https://github.com/marcofoiss/BudsControl/stargazers)
[![Last commit](https://img.shields.io/github/last-commit/marcofoiss/BudsControl?style=flat-square)](https://github.com/marcofoiss/BudsControl/commits/main)

[Features](#features) • [Installation](#installation) • [Usage](#usage) • [Configuration](#configuration) • [Contributing](#contributing) • [License](#license)

</div>

> [!WARNING]
> **Experimental.** BudsControl targets the OnePlus Nord Buds 3 but has not yet been verified on real hardware. Some controls may behave differently on your model.

## Preview

<div align="center">

<!-- Add screenshots or a GIF, then uncomment -->
<!-- <img src="docs/demo.gif" width="300" alt="BudsControl demo" /> -->

*Screenshots coming soon. Until then, try the built-in **demo mode**, no earbuds required.*

</div>

## Overview

Earbud settings usually live inside a vendor app. **BudsControl** is a small, open-source alternative with a Google Pixel look: connect, check battery, switch noise control and get out of the way.

It talks to the earbuds directly over Bluetooth Classic (RFCOMM). The protocol layer is pure Kotlin and follows the research published by [QuickBuds](https://github.com/spizganed/QuickBuds).

## Features

| Controls | Experience |
| --- | --- |
| 🔋 Battery for left, right and case, with charging state | 🎨 Material You dynamic color (Android 12+) |
| 👂 Wear status (on supported models) | 🔁 Reconnects to your last device and retries dropped links |
| 🔇 Noise control: Off / Noise cancelling / Transparency | 🧪 Demo mode with simulated data |
| 🎚️ Three built-in EQ presets | 🧾 TX/RX protocol log with one-tap copy |
| 🎮 Game mode, wear detection and dual connection toggles | ℹ️ Firmware version and product ID |
| 🔍 Find my earbuds, with a safety confirmation | |

Controls depend on what your earbuds report. EQ preset names are not yet confirmed for the Nord Buds 3.

## Installation

### Option 1: Prebuilt APK

1. Open [**Releases**](https://github.com/marcofoiss/BudsControl/releases) on your phone.
2. Download `BudsControl.apk` from the latest release.
3. Open it and allow installation from that source.

> [!NOTE]
> Releases contain **debug builds**, which may be signed with a different key each time. If an update fails to install, uninstall the previous version first. If no release is listed yet, build from source.

### Option 2: Android Studio

```bash
git clone https://github.com/marcofoiss/BudsControl.git
```

Open the folder in Android Studio, wait for the Gradle sync, then run the `app` configuration.

### Option 3: Command line

Requires **JDK 17**, **Gradle 8.9** and the **Android SDK (API 35)**. The repository does not include a Gradle wrapper script.

```bash
git clone https://github.com/marcofoiss/BudsControl.git
cd BudsControl
gradle assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Usage

1. **Pair** your earbuds in Android's Bluetooth settings.
2. **Force stop** HeyMelody or similar apps, as they can hold the connection.
3. **Launch** BudsControl and grant the Bluetooth permission.
4. **Tap** your earbuds in the paired devices list.

The app interface is currently in **Italian**.

| Action | In the app |
| --- | --- |
| Change noise control | **Controllo del rumore** |
| Pick an EQ preset | **Equalizzatore** |
| Toggle features | **Funzioni** |
| Ring the earbuds | **Strumenti → Trova le cuffie** |
| Inspect protocol frames | **Strumenti → Log del protocollo** |
| Try without earbuds | **Prova la modalità demo** |

## Configuration

### Requirements

| Requirement | Details |
| --- | --- |
| Android | 8.0 (API 26) or newer |
| Bluetooth | Classic Bluetooth, with earbuds already paired |
| Permission | `BLUETOOTH_CONNECT` on Android 12+ |
| Earbuds | OnePlus, OPPO or realme models using the shared RFCOMM protocol |

There are no config files or settings screens. The app only remembers the last device you connected to.

<details>
<summary><strong>Troubleshooting</strong></summary>

<br>

- **Connection fails:** take the earbuds out of the case, close other companion apps and check the protocol log to see which channel was tried.
- **A control is missing:** your earbuds did not report support for it.
- **A control does nothing:** copy the protocol log and [open an issue](https://github.com/marcofoiss/BudsControl/issues).

</details>

<details>
<summary><strong>Project layout</strong></summary>

<br>

```text
app/src/main/java/dev/budsctl/
├── protocol/     Frame codec and parsers (pure Kotlin)
├── bluetooth/    RFCOMM link
├── controller/   Real and demo controllers
└── ui/           Compose screens and theme
```

</details>

## Roadmap

- [x] Frame codec and parsers, with unit tests
- [x] Battery, noise control, EQ and feature toggles
- [x] Demo mode and protocol log
- [ ] Verification on OnePlus Nord Buds 3
- [ ] Foreground service for background connection
- [ ] Gesture customization
- [ ] English localization
- [ ] Signed release builds

## Contributing

Contributions are welcome, especially **test reports from real earbuds**.

1. [Fork the repository](https://github.com/marcofoiss/BudsControl/fork).
2. Create a branch: `git checkout -b feature/my-change`
3. Run the tests: `gradle testDebugUnitTest`
4. Commit, push and open a [pull request](https://github.com/marcofoiss/BudsControl/pulls).

When reporting a device, include the model, firmware version and protocol log. Remove your Bluetooth address before posting.

## Support

> [!TIP]
> **Find BudsControl useful?** [⭐ Star the repo](https://github.com/marcofoiss/BudsControl) to help others discover it.
> Found a bug or want a feature? [Open an issue](https://github.com/marcofoiss/BudsControl/issues/new).

## License

Released under the [MIT License](https://github.com/marcofoiss/BudsControl/blob/main/LICENSE).

## Acknowledgments

- [QuickBuds](https://github.com/spizganed/QuickBuds) for documenting the earbud protocol.

<sub>BudsControl is an independent project, not affiliated with or endorsed by OnePlus, OPPO, realme or Google.</sub>
