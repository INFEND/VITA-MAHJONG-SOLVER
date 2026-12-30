# Acceptance criteria before a universal claim
0.2.0 remains a visible-board solver for classic pairs and a four-slot pair collector. Full visible route is not a proof about the hidden game state. Category-sort, flip, lock and other special rules require observed mechanics.
- CI: compile Android APK, run JVM regressions, sign APK, publish OTA.
- Device: run classic boards, multilayer boards, tray levels and special modes. Record failed levels and verify actual touch/animation transitions; measure elapsed time and incorrect taps.
- Replay: enable diagnostic capture, export ZIP, run bash scripts/replay.sh /path/to/VITA-diagnostic.zip classic (or tray/auto). All three thresholds use the production PixelVision code. Desktop bilinear scaling may differ slightly from Android.
- Do not call the project 1.0 or claim every level until those device checks are completed. No automatic upload, game modification, purchases or ad clicks.
