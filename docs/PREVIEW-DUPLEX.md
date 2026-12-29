# Preview and manual duplex (0.2.0 beta)

The 0.1.2 driver printed successfully on the project owner's Canon LBP2900B (user report). The CAPT command implementation, compression and actual 600 DPI band raster path are unchanged in this update.

## Preview

Select PDF/image/text documents. Switch documents using the selector for multi-document jobs. Choose all, even, odd or a custom range; Previous and Next move through the selection in print order. The preview updates when orientation, margins or image options change and shows estimated output on a physical A4 sheet, including the printable-area offsets used by the driver. Tap the preview to enlarge; pinch to zoom. Preview is a screen-resolution approximation: physical alignment, toner and fine dithering cannot be guaranteed.

## Manual duplex

Select one document with at least two pages, enable Manual double-sided printing and choose the direction of the even and odd passes. The app uses one copy and all pages. Start manual duplex, then print the evens. Only after the printer reports job completion will the reload step appear. Verify the paper orientation and sequence with a small test first; no printer-side sensor can determine which physical sheet face is loaded. Adjust the odd-pass reverse option to suit the loaded stack, confirm reloading, and print paired odd pages. If the document has an odd number of pages, print its final odd page on a fresh sheet in a separately confirmed pass. The session is kept in process memory, does not survive OS process termination, and does not auto-retry failures. No document is sent to a network service.

The new UI and manual duplex workflow require on-device testing. The v0.1.2 APK remains the known working build. New debug builds from GitHub Actions can use a different signing key, requiring an uninstall before installation (export logs first).

## Suggested physical test

1. Create a four-page PDF marked 1, 2, 3, 4 with arrows showing the top edge.
2. Preview each sheet; change margins and orientation to compare.
3. Print only even pages, then verify odd-only selection.
4. Test manual duplex on the four-page PDF. Confirm page pairings and physical orientation.
5. Repeat with five pages (the last page must use a fresh sheet).
6. Cancel a pass and verify that the next pass does not start automatically.
