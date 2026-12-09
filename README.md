# Saucer Sweep: refresh-rate motion test for the Tab 3 (SM-T217S)

A native Android app inspired by [TestUFO](https://www.testufo.com) from Blur Busters, the browser motion tests that popularized judging refresh rate and motion clarity by eye. Saucer Sweep is an independent project with its own code, art and name, and is not affiliated with or endorsed by Blur Busters. It's built for the Galaxy Tab 3 7.0 on LineageOS 14.1 (API 25), where the custom kernel changes the panel rate underneath Android.

- **APK:** `SaucerSweep-Tab3.apk` (package `org.galaxycodex.saucersweep`, about 25 KB)
- **Build:** `pwsh -NoProfile -File build.ps1`. It uses the same toolchain as tab3-bookshelf and tab3-display-lab (`..\pipepipe-tab3` SDK and JDK, no Gradle). The debug key is `saucersweep-debug.keystore`.
- **Source:** `src\` (`MainActivity`, `MotionView`, `FrameStats`), `res\`, `AndroidManifest.xml`

## How it measures
Android always reports 60 Hz here, so the app ignores `Display.getRefreshRate()` and measures from Choreographer vsync timestamps.
- **Live Hz:** total time divided by vsyncs over the last 120 frames, ignoring stalls.
- **avg Hz:** the long-run average since the last reset, which is good to a few thousandths of a Hz after about 10 s.
- **Jitter** is the standard deviation of single-frame intervals. **worst** is the longest gap in the window.
- **Dropped** counts vsyncs the app missed. The scene advances by the real number of vsyncs, so a drop shows as a visible jump.
- **app work** is the app's own CPU time per frame, from FrameMetrics. If it gets close to the frame time, the app is the bottleneck, not the panel.
- **Rate switches while the app is open** are detected after about 12 steady frames, and the numbers re-measure on their own. The exception is an exact 2× or 3× change, such as 60↔120: it looks the same as the app missing every other frame, so the app counts it as drops. **Reset stats** re-measures. Leaving and returning to the app, or the notification shade, also resets.

## Screens
- **Saucers (lanes):** each lane shows the same saucer moving at the same speed.
  - **full · ½ · ¼:** full rate, half rate and quarter rate.
  - **full · 60 · 30:** full rate against the old 60 Hz and 30 fps. The 60 lane is labeled "uneven cadence" when the panel rate isn't a whole multiple of 60 (for example 90 or 144 Hz).
  - **single:** one large saucer.
  - Speed is 240 to 1920 px/s, and the grid can be turned on or off.
- **Frame check:** 16 cells, one lit per refresh, with a vsync counter and a graph of the last 240 frame intervals (red = skipped). Photograph it with a 1/15 to 1/30 s shutter. The lit cells should form a gap-free run of about Hz/30 cells at 1/30 s. This is the camera ground truth that the panel really shows every frame.
- **Controls:** tap anywhere to show or hide the control bar. **Change Hz…** opens Display Lab if it's installed.

## adb
```
adb install -r SaucerSweep-Tab3.apk
adb shell am start -n org.galaxycodex.saucersweep/.MainActivity --es mode lanes --es lanes fixed --ei speed 960 --ez grid true
adb shell am start -n org.galaxycodex.saucersweep/.MainActivity --es mode check
adb logcat -s SaucerSweep
adb uninstall org.galaxycodex.saucersweep
```
Every 2 s, logcat prints a line like `hz=119.98 avg_hz=119.9790 period_ms=… sd_ms=… drops_total=… work_ms=… android_hz=60.0 …`.

## License

[MIT](LICENSE). Use it, change it, share it.
