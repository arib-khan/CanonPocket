# Development progress — hardware alpha 0.1.0

## Completed in this workspace

- Researched CAPT, USB identification, LBP2900 and GPL licensing; acquired upstream relevant source and exact codec implementation from GitHub.
- Initialized Android project, Gradle wrapper, native CMake option, CI workflow, app code and documentation.
- Implemented Android USB Host transport, CAPT job protocol, monochrome band rendering, Kotlin Hi-SCoA, optional JNI codec, diagnostic export, file import/preview, job worker, local history and Android PrintService.
- Installed local JDK, Gradle distribution, SDK platform 35 and build-tools 35.0.0.
- Initial Gradle plugin artifact resolution failed in this environment despite repository access through other tooling. Built successfully using the dependency-free SDK/Kotlin fallback script, with no AGP needed for this hardware APK.
- Validated the final APK with apksigner and aapt2. Android min SDK 26 (8.0), target 35, app ID dev.arib.canonpocket. No INTERNET permission. No proprietary blobs.
- Host test results: 30 C/Kotlin byte-for-byte compression comparisons across five dimensions and six raster patterns; frame/geometry/status parsing; truncated and mismatched replies; simulated identification; simulated complete page/job sequence, split responses, and stalled decode refusal. All passed.

## Not verified

- APK installation / launch on actual Android or emulator, USB signaling, printer response, hardware test page, full print output, image alignment, error recovery, system PrintService behavior, device-specific paper size/toner behavior.
- Android native JNI build (optional only), Gradle assemble/release and AAB (configured; dependency resolution blocked), JUnit execution via Gradle (host tests did execute).
- Hardware-specific A4 raster geometry: reference captured from a related LBP3000, not a verified 2900B physical capture.
- Current native Android UI replaces Compose, Room/DataStore with framework widgets and private preferences to avoid blocked dependency resolution. No full persistent queue, automatic retry/reprint, full history retention of documents, true manual duplex workflow, n-up, adaptive threshold/Floyd–Steinberg, or full printer-specific error mapping. A4 only; system print integration experimental. No performance measurements from physical phone; memory is designed around bounded 70-row bands. Advanced UI features, other paper sizes, and release polish remain after hardware validation.

## Next gate

Install alpha, use Printer → Request USB access → Identify & read status → Print one A4 test page. Export diagnostic report and record actual outcome. If identification fails, inspect descriptors/IEEE 1284 control response; if CAPT ACK/status fails, inspect trace; if page data or alignment fails, compare a legitimate LBP2900B USB capture. Do not treat tests with simulated responses as hardware evidence.

## 0.1.1 – first physical test correction

The supplied Android 36 diagnostic report confirmed the actual device identified as Canon LBP2900, VID 04a9 PID 2676, a bidirectional USB printer interface (bulk OUT 0x01 / IN 0x82). IEEE 1284 identification, CAPT A1A1, ordinary E0A0 status, A0A8 extended status, A3A2, A2A0 job begin, and E1A2 setup all received correctly framed replies.

The job stopped before raster transfer at an E0A0 response containing 12 bytes total (eight payload bytes). The initial parser accepted only two-byte basic status or >=40-byte extended status. This build accepts the observed eight-byte basic status, reads STATUS0 only, and does not invent counters or status fields. Extended status remains required for page-counter confirmation. Diagnostic traces now include raw bounded status/job-begin frames and declared length.

A regression simulation uses the observed response lengths (6/12 for E0A0, 56 for A0A8/A1A1, 8 for job begin). The first physical job stopped before raster transfer, so the printer should be powered off/on before testing the updated signed APK with a single A4 test page. Physical page output is still to be verified.

## 0.1.2 – status flag compatibility

Physical app screenshots confirm 0.1.1 is installed and the previous compact-status packet error is no longer shown. The next failure is at ready polling: the driver interpreted status2 bit 7 as an unconditional printer fault. captdriver names this bit CAPT_FL_nERROR and even uses it as a virtual-button indication on some models; the LBP2900 readiness implementation only waits on BUSY and uses separate no-paper indicators/page counters. The exact polarity on this printer is not confirmed. The Android port therefore records the raw bit and does not infer an unconditional fault from it alone. Explicit no-paper flags, transfer failures, timeouts, page counter checks, and cancellation are still enforced. No physical error interlock or printer-side behavior is bypassed.

The host simulation asserts a complete job with nERROR set and rejects a job when the documented no-paper bit is set. Actual page printing remains pending; verify cover closed and no physical error indicator before retesting.
