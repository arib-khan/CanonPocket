# Architecture and CAPT port

```mermaid
flowchart TD
  A[Android app / share sheet] --> B[SAF private local copy]
  C[Android PrintService] --> B
  B --> D[PDF / image / text PageSource]
  D --> E[600 DPI 70-row raster bands]
  E --> F[Hi-SCoA encoder]
  F --> G[CAPT job / page protocol]
  G --> H[Android USB Host bulk OUT]
  H --> I[Canon LBP2900B]
  I --> J[Bulk IN / CAPT status]
  J --> G
  G --> K[UI / job status / diagnostic log]
```

Packages: `ui`, `usb`, `document`, `driver`, `queue`. Kept together as one Android module for a small hardware alpha; abstractions separate transport and codec, source rendering, and scheduling.

## Sources and feasibility

- https://github.com/agalakhov/captdriver — GPLv3 upstream; `src/prn_lbp2900.c` registers LBP2900 as WORKS on Linux. Source README warns it is alpha. The maintained fork is https://github.com/mounaiban/captdriver.
- https://github.com/mounaiban/captdriver/wiki/List-of-CAPT-only-Canon-Printers — LBP2900 VID 04a9/PID 2676.
- https://github.com/mounaiban/captdriver/wiki/SPECS:-CAPT-Protocol-Executive-Summary — CAPT 2.1 family.
- https://github.com/mounaiban/captdriver/wiki/SPECS:-Page-Parameters-Reference-Output-Sizes — A4 captured fields on LBP3000, a related CAPT 2.1 model sharing page/codec code upstream.
- https://github.com/agalakhov/captdriver/blob/master/SPECS — LBP2900 command format and Hi-SCoA compression specification.

No binary Canon driver, CUPS, device-file privileges, network print server, or generated protocol command values were used. The CUPS printer backend has been replaced by Android USB Host APIs. The same codec code words, origins, bit XOR, and band padding are ported to Kotlin and compared against the exact upstream C implementation. JNI wrapper is optional; it validates inputs and allocates bounded buffers.

## Sequence

```mermaid
sequenceDiagram
  participant U as Android USB
  participant P as CAPT printer
  U->>P: USB class GET_DEVICE_ID
  P-->>U: IEEE 1284 ID string
  U->>P: A1A1, E0A0/A0A8
  P-->>U: Identification/status
  U->>P: A3A2, A2A0, E1A2, E1A1
  P-->>U: Job and status replies
  opt Uninitialized
    U->>P: E0A3, E0A2, E0A4, E0A5
    P-->>U: Acknowledgments
  end
  U->>P: D0A9 (page and compression parameters)
  loop Raster bands
    U->>P: C0A0 Hi-SCoA data
  end
  U->>P: C0A4
  U->>P: Status polling
  P-->>U: New decoded/received counter
  U->>P: E1A1, E0A7, E1A1
  P-->>U: Acknowledgments
  U->>P: Status polling
  P-->>U: Paper output and completion counter
  U->>P: E1A1, E0A9
  P-->>U: Job-end acknowledgment
```

This is the upstream known command family and order, not a captured Android transaction. CAPT command/size words are little endian; message sizes include the header. Some device replies encode size as BCD; the response reader checks either representation and validates command ID. It supports the six-byte prefix followed by the remaining packet. Status queries must be completed before further commands. No raw document content is dumped.

A4 geometry: 4960 × 7014 device pixels, 592 raster bytes × 6776 lines, margins/physical bounds 120 and 96. This is a reference profile, not a verified LBP2900B calibration. Raster pixels use MSB-first black=1, white=0; 70-line independently compressed bands and zero eob marker follow upstream generic ops. The print path checks complete band count and a changed decode counter before firing. Job-end success requires page completion counters, not just USB writes. User-interrupt cleanup is best effort; no automatic resend.

## Security / lifecycle

USB permission is required. Transfers run off UI thread, bounded timeout and 4096-byte partial-write loop. Foreground service with notification and cancellable one-active-job worker, one-hour capped partial wakelock; note that host OS behavior is still pending device testing. Failed or interrupted output is not auto-replayed. Files copied to private cache with 100 MB input limit, images downsampled, bitmap bands recycled, and only metadata retained in bounded logs/history.
