# Hardware verification and troubleshooting

| Printer | USB ID | Status |
|---|---|---|
| Canon LBP2900 | 04a9:2676 | Upstream Linux implementation explicitly supports. Android port unverified. |
| Canon LBP2900B | Must be read from actual unit | Target, gated to the documented 2900 ID; unverified. |
| Other Canon CAPT / generic printers | Other IDs | Not enabled. |

## First test

1. Turn on the printer, load one A4 sheet, plug its USB cable into a proper OTG adapter.
2. Open the **Printer** screen and check that USB detects the device.
3. Request permission. If no device, check the OTG setting (some phones require enabling it), adapter and cable. Printer must have its own normal power.
4. Run identify/status. If USB is seen but the ID differs, use diagnostics; do not bypass the VID/PID gate.
5. Run one test-page print only, observe whether a sheet emerges, and wait for status.
6. Export the diagnostics report and share it for driver refinement. Include phone model, Android version, whether paper was fed, whether printed content is aligned, and whether the app showed job completion. A photo of the test sheet is optional.

## Failure diagnosis

- **No device**: check USB host support, cable and OTG adapter. Try another USB host-capable phone.
- **Permission denied**: disconnect/reconnect and approve the system prompt.
- **No bulk IN/OUT**: export descriptors; current transport requires both.
- **Identify/status fails**: export logs; if necessary collect a legitimate USB capture from your working Windows printer setup using USBPcap/Wireshark, beginning before a single test print. Keep unrelated USB devices out of captures and do not include private documents. The capture is for protocol analysis.
- **No paper / generic problem**: load correct paper, check cover and paper path; the current status decoder does not confidently distinguish all error causes.
- **Output incomplete / timeout**: do not blindly retry. Check the printer output and state, export logs, then disconnect/reconnect only after checking it is idle. Cancel cannot guarantee previously buffered pages will not exit.
- **Office documents**: export PDF from the Office application, then import PDF here.
- **Android Print menu**: enable Canon Pocket via Settings → Printing. Grant USB permission in Canon Pocket first. The print menu integration still requires device verification.
- **Installation conflict**: if an older APK uses another debug signing identity, Android will reject replacement. Export existing logs before uninstalling the old alpha.

## Hardware matrix to run after first successful test

Single PDF, multi-page PDF, text, image, rotated layout, copies, page ranges, toner saving, odd/even manual passes; intentionally test disconnect and paper-out after basic print succeeds. Compare actual page counts against counters. Then test Chrome and PDF viewer print menu. Do not test very large documents until single-page printing is established.

### Update from 0.1.0

A real LBP2900B returned valid compact status during job initialization. Version 0.1.1 accepts that 8-byte payload and logs raw status frames. Install the update using the same signing identity; switch the printer off/on once to clear the interrupted job before trying one test sheet. If a new status or timeout appears, export the fresh report, even if a sheet comes out.
