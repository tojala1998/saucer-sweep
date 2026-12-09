# Saucer Sweep: native refresh-rate motion test for Android

A native Android app inspired by [TestUFO](https://www.testufo.com) from Blur Busters, the browser motion tests that popularized judging refresh rate and motion clarity by eye. Saucer Sweep is an independent project with its own code, art and name, and is not affiliated with or endorsed by Blur Busters.

It was built for a Galaxy Tab 3 7.0 (SM-T217S, LineageOS 14.1, API 25), where a custom kernel changes the panel rate underneath Android, but it should work on any Android device with the caveats below.

## Compatibility
- **Needs Android 7.1 or newer (API 25).** That covers nearly every device from the last several years, phones included.
- **It measures the real rate on any screen.** It times the display's own refresh signals instead of trusting what Android reports, so 90, 120 and 144 Hz screens should read correctly.
- **Adaptive-refresh phones (LTPO, variable 1-120 Hz):** an app built for an old Android version may not be given the top rate, depending on the phone's refresh-rate setting. The reading is still correct for the rate the screen actually runs at, but this hasn't been tested.
- **Change Hz...** only works if the Galaxy Tab 3 companion app (`org.galaxycodex.displaylab`) is installed. On other devices the button does nothing.
- Landscape only. Newer phones may show a notice that the app was built for an older Android version; it still installs and runs.
- **Tested on:** Galaxy Tab 3 7.0 only (60 and 75 Hz).

## Build
There is no prebuilt APK in this repo. Two ways to build it:

**Android Studio (any OS):** create an empty project with package `org.galaxycodex.saucersweep` and minSdk 25, then copy in `src/` (Java sources), `res/` and `AndroidManifest.xml`. It has no dependencies, so no Gradle changes are needed.

**Command line (Windows, no Gradle):** `build.ps1` runs `javac`, `d8`, `aapt2`, `zipalign` and `apksigner` directly. It expects the Android SDK build-tools and a JDK in a folder next to this one:
```
..\pipepipe-tab3\android-sdk\build-tools\36.0.0
..\pipepipe-tab3\android-sdk\platforms\android-37.0\android.jar
..\pipepipe-tab3\jdk\jdk-25.0.5.1+2
```
Edit the paths at the top of `build.ps1` to point at your own SDK and JDK (PowerShell 7.3 or newer), then run `pwsh -NoProfile -File build.ps1`. It creates a throwaway debug key the first time and writes `SaucerSweep-Tab3.apk`.

**Source:** `src/` (`MainActivity`, `MotionView`, `FrameStats`), `res/`, `AndroidManifest.xml`. Package `org.galaxycodex.saucersweep`.

## How it measures
Android reported a flat 60 Hz on the Tab 3 even when the panel ran faster, so the app ignores `Display.getRefreshRate()` and measures from Choreographer vsync timestamps.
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
adb install -r SaucerSweep-Tab3.apk   # after building it
adb shell am start -n org.galaxycodex.saucersweep/.MainActivity --es mode lanes --es lanes fixed --ei speed 960 --ez grid true
adb shell am start -n org.galaxycodex.saucersweep/.MainActivity --es mode check
adb logcat -s SaucerSweep
adb uninstall org.galaxycodex.saucersweep
```
Every 2 s, logcat prints a line like `hz=119.98 avg_hz=119.9790 period_ms=… sd_ms=… drops_total=… work_ms=… android_hz=60.0 …`.

## License

[MIT](LICENSE). Use it, change it, share it.
