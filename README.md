<div align="center">

# Canon Pocket

**An experimental Android USB printer driver for the Canon LBP2900 / LBP2900B.**

Print directly from your phone over USB OTG — no computer, network print server, or root required.

[![Version](https://img.shields.io/badge/version-0.1.2--hardware--alpha-00897b?style=flat-square)](downloads/)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-native-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org/)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later-blue?style=flat-square)](LICENSE)
[![Status](https://img.shields.io/badge/status-experimental-orange?style=flat-square)](#hardware-status)

### [Download APK — v0.1.2](downloads/CanonPocket-v0.1.2.apk?raw=true)

[Installation](#installation) · [Features](#features) · [How it works](#how-it-works) · [Build](#build-from-source) · [Troubleshooting](#troubleshooting)

</div>

> **Hardware alpha:** USB detection, identification, and bidirectional CAPT setup have been confirmed on the target printer. The project owner reported successful physical printing with v0.1.2. The new v0.2.0 preview and duplex beta is pending on-device verification. Use one test page at a time and do not rely on this version for important print jobs.

## Why Canon Pocket?

Older Canon CAPT laser printers depend on a host-side driver rather than accepting PDF files directly. Canon Pocket implements an experimental native Android driver that converts local documents into monochrome raster bands, compresses them with Hi-SCoA, and communicates with a compatible printer via USB.

The goal is to make these printers useful directly from an Android phone, especially where a desktop or network print server is unavailable.

### v0.2.0 beta: print setup and manual duplex

Live print-layout preview, all/even/odd/custom page selection, enlarged preview, and a guided even-first manual duplex workflow with a reload confirmation and adjustable page order. [Preview and duplex guide](docs/PREVIEW-DUPLEX.md). The linked v0.1.2 APK remains the previous known working build until a new beta APK is validated.

## Features

| Capability | Details |
| --- | --- |
| USB OTG | Printer discovery, permission request, interface claiming, and bidirectional transfer |
| CAPT protocol | CAPT 2.1 job setup, page commands, acknowledgments, and status polling |
| Hi-SCoA compression | Kotlin implementation compared byte-for-byte with upstream C; optional JNI codec |
| Document support | PDF, image and UTF-8 plain text import and preview |
| Print options | A4, 600 DPI monochrome, page ranges, copies, fit, rotation, margins, odd/even and reverse order |
| Job management | Foreground worker, cancellation, progress, local history, and separate transmission/completion reporting |
| Diagnostics | Printer identification, hardware test page, bounded protocol logs, exportable reports |
| Android integration | Android share sheet, Storage Access Framework, and experimental system PrintService |
| Privacy | No INTERNET permission, analytics, cloud processing, or root |

## Hardware status

| Verification | Status |
| --- | --- |
| Canon USB VID/PID and bidirectional endpoints | Confirmed on physical target |
| IEEE 1284 device identification | Confirmed on physical target |
| CAPT identification and initial job setup | Confirmed on physical target |
| Hi-SCoA codec (30 C/Kotlin comparisons) | Passed host tests |
| Complete job and status handling | Passed simulated tests |
| APK signature | Verified |
| Physical page output | Confirmed by project owner on v0.1.2 |
| New preview and duplex workflow | Pending on-device validation |
| Android system PrintService, release Gradle build and native JNI | Pending validation |

The 0.1.2 alpha addresses the previously observed compact basic-status reply and logs the ambiguous STATUS2 nERROR bit rather than treating it alone as proof of a printer fault. Explicit no-paper flags, transfer errors, cancellation, and page-counter checks remain enforced.

## Requirements

- Android 8.0 (API 26) or newer with USB host / OTG support.
- Canon LBP2900 or the target LBP2900B reporting USB vendor ID `04a9`, product ID `2676`. Other printer IDs are not supported.
- USB OTG adapter and USB-A-to-B printer cable.
- Printer powered from its own mains supply, with plain A4 paper loaded.

## Installation

1. [Download Canon Pocket v0.1.2 APK](downloads/CanonPocket-v0.1.2.apk?raw=true).
2. Open the APK on your Android phone and allow installation from your file manager if prompted.
3. Turn the printer on and connect it to the phone through the USB OTG adapter.
4. Open **Printer → Request USB access** and approve the Android USB dialog.
5. Select **Identify & read status** first.
6. If identification succeeds and the printer is physically ready, select **Print one A4 test page**.
7. To report a problem, use **Printer → View protocol log → Export report**.

The APK is a debug-signed hardware-alpha build, not a Play Store production release. An older APK signed with a different key may need to be uninstalled before installation; export your diagnostics first.

**Integrity:** [SHA-256 checksum](downloads/SHA256SUMS.txt).

## How it works

```mermaid
flowchart LR
    A[PDF / Image / Text] --> B[Android document renderer]
    B --> C[600 DPI raster bands]
    C --> D[Hi-SCoA compression]
    D --> E[CAPT 2.1 driver]
    E <-->|USB bulk transfers| F[Canon LBP2900]
    E --> G[Job status and diagnostics]
```

Documents are rendered in bounded 70-row monochrome bands rather than transmitting raw PDF or image bytes. The driver tracks printer responses separately from transfer progress to avoid presenting successful transmission as a confirmed printed page.

See [architecture and protocol notes](docs/ARCHITECTURE.md) for command sequences, raster geometry, and design details.

## Build from source

### Prerequisites

- JDK 17+
- Android SDK 35 and SDK build-tools 35.0.0
- Android Studio or Gradle 8.7 via the included wrapper

```bash
git clone https://github.com/arib-khan/CanonPocket.git
cd CanonPocket
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

The standard debug output is `app/build/outputs/apk/debug/app-debug.apk`. The Gradle workflow is configured but was not successfully validated in the development environment due to dependency resolution.

### Reproduce the included APK build method

The downloadable APK was built using the independent SDK/Kotlin build script, with Gradle 8.7's bundled Kotlin 1.9.22 compiler:

```bash
export JAVA_HOME=/path/to/jdk
export ANDROID_HOME=/path/to/android-sdk
export GRADLE_HOME=/path/to/gradle-8.7

./scripts/test-host.sh
./scripts/build-hardware-apk.sh
```

The resulting APK is `build/manual/CanonPocket-hardware-alpha.apk`. The script generates a local debug signing key if needed; private signing keys are not distributed. Build signatures may differ.

An optional native Hi-SCoA codec can be enabled with `-PnativeCodec=true` and NDK 26.3.11579264 / CMake 3.22.1. The downloadable APK uses the Kotlin codec.

## Project structure

```text
CanonPocket/
├── app/
│   └── src/main/
│       ├── java/dev/arib/canonpocket/
│       │   ├── ui/          # Native Android interface
│       │   ├── usb/         # USB transport
│       │   ├── document/    # Raster rendering and file import
│       │   ├── driver/      # CAPT commands and Hi-SCoA
│       │   └── queue/       # Job lifecycle and PrintService
│       └── cpp/             # Optional native codec
├── docs/                    # Architecture, tests and hardware guide
├── downloads/               # Signed hardware-alpha APK and checksum
├── scripts/                 # Host tests and APK build
├── tests/                   # Codec and protocol simulations
└── third_party/             # Upstream references and attribution
```

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Printer not detected | USB host support, adapter, cable, mains power, and USB permission |
| Status or job failed | Confirm paper, cover and toner; export protocol diagnostics |
| Output unconfirmed | Check whether the printer actually produced a sheet before trying another job |
| Test fails or stalls | Cancel the job; check printer state, then power-cycle the printer if needed |
| APK won't install | Check Android version and signing-key conflicts with a previously installed build |

This alpha exposes only A4 plain-paper printing. Physical raster alignment, model-specific error flags, and the complete output path still need validation. Automatic retries are deliberately disabled to avoid accidental duplicate jobs. Other models, automatic hardware duplex, n-up, and persistent queues are not supported. Manual duplex is implemented in the beta.

More detail: [hardware guide](docs/HARDWARE.md), [development progress](docs/PROGRESS.md), [host test results](docs/HOST-TEST-RESULTS.txt), and [APK build verification](docs/BUILD-RESULTS.txt).

## Roadmap

- [x] Verify physical print output on LBP2900B (owner report, v0.1.2).
- [ ] Verify the new preview and manual duplex beta on physical hardware.
- [ ] Calibrate page alignment and paper margins.
- [ ] Validate physical printer faults and job recovery.
- [ ] Test Android system printing and additional device versions.
- [ ] Validate repeatable Gradle and optional native builds.
- [ ] Investigate other CAPT models after validating the target printer.

## Contributing

Hardware test reports and protocol corrections are especially welcome. Please include printer model, Android version, app version, expected and observed behavior, and a sanitized diagnostic report. Remove personal document names, device serial numbers, or other sensitive information before posting logs publicly.

## License and credits

Canon Pocket is distributed under **GNU GPL-3.0-or-later**. See [LICENSE](LICENSE) and [third-party notices](third_party/NOTICE.md).

The CAPT protocol and Hi-SCoA work is based on [captdriver](https://github.com/agalakhov/captdriver) by Alexey Galakhov, Alexei Gordeev, and contributors, with reference documentation from the [maintained fork](https://github.com/mounaiban/captdriver). Original notices and reference sources are included.

Canon Pocket is an independent community project, not affiliated with or endorsed by Canon. No proprietary Canon printer binaries or firmware are distributed.

---

<div align="center">

Developed by [Arib Khan](https://github.com/arib-khan)

</div>
