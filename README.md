# Lazy Scroll

For all the lazy guys: I have this app that auto-scrolls your Reels and YT Shorts. It also has a skip button, so you don't have to move your hand in a downward direction.

*For the lazy scrollers.* Made by **xeseing**.

## Download
1. Get `lazy-scroll-v1.2.apk` from the [latest release](https://github.com/xeseing/lazy-scroll/releases/latest) and open it on your Android phone (Android 11 or newer). Allow installing from your browser or file manager when asked.
2. Open **Lazy Scroll** and follow the **Setup** list. Turn on its accessibility service.

**"Lazy Scroll" is greyed out in Accessibility?** That's Android's "restricted settings" protection for apps installed from a browser, not a bug. It takes 20 seconds:
1. Settings › Apps › **Lazy Scroll** › **⋮** (top right) › **Allow restricted settings** (confirm with your PIN/fingerprint).
2. Settings › Accessibility › Installed apps › **Lazy Scroll** › turn it **on**.

The app shows these steps (with an **App info** shortcut) until the service is on.

**Updating:** install the newer APK over the old one; your settings and the accessibility permission are kept.
3. Turn on the main switch and open Instagram Reels or YouTube Shorts.

When an Instagram Reel or a YouTube Short finishes, Lazy Scroll swipes to the next one for you. It can also show a small floating **Next** button. It is a small sideloaded Android app (Android 11+) with no network access, no analytics and no third-party libraries. It takes no screenshots, and nothing leaves your phone.

## Using it
The app's main screen is a short settings list.

- The big **On / Off** card is the master switch. The Quick Settings tile toggles the same switch. When it is **off**, the app is completely idle:
  - No button is shown, and nothing is skipped.
  - The accessibility service asks the system for no events.
  - No timers or receivers run.
- **Options** (they only apply while the master switch is on):
  - **Auto-skip when finished** (default on): swipes to the next video when its progress bar reaches the end.
  - **Next button** (default on): a plain white "skip" icon on the left edge, level with the like button. Tap it to skip right away.
- **Setup**:
  - **Accessibility service**: turn on the Lazy Scroll service. If it is greyed out, the app shows the two steps to allow it.
  - **Battery**: set it to **Unrestricted**, so Android doesn't stop the service.
  - **Quick Settings tile**: optional.

## How it works
- **`ReelScrollService`** is an accessibility service limited to `com.instagram.android` and `com.google.android.youtube`. Each app is described by an `AppProfile` (`AppProfile.kt`): the views that mark its Reels/Shorts player, how to read its progress bar, and the Next button's height.
- **Player detection:** the mode is on when one of the profile's screen views is visible: `…:id/clips_viewer_view_pager` on Instagram, and `…:id/reel_recycler` or `…:id/reel_player_page_container` on YouTube. It is checked at most once per second. Leaving takes two misses at least 1 s apart (`ActiveTracker`), so a picture-in-picture window or a brief glitch doesn't reset anything.
- **Progress (`ProgressDetector`):** while auto-skip is on, the progress is read every 500 ms.
  - **Instagram:** the `…:id/scrubber` SeekBar's range, in ms.
  - **YouTube:** the SeekBar inside `…:id/reel_time_bar`, whose description reads like "0 minutes 3 seconds of 1 minute 14 seconds". `YtProgressParser` parses it (English UI only). The node is refreshed before every read so the value is never stale.
  - **When it swipes:** when the position reaches the end, or when it jumps from near the end back to the start (the video restarted). It never swipes before a video finishes, and at most once per video. A new duration, a different progress bar, or your own swipe starts over.
  - **No readable progress bar:** the video is not auto-skipped. Use the Next button.
- **Swipe:** a 200 ms upward gesture in the middle of the screen, followed by a 1.2 s pause.
- **Next button:** a `TYPE_ACCESSIBILITY_OVERLAY` window, so no "display over other apps" permission is needed. It sits 12 dp from the left edge, at 46% of the screen height on Instagram and 52% on YouTube. It is removed when the player is gone, the screen turns off, or the switch is off.

## Build (Windows, free tools)
1. Install a JDK 21 (for example Temurin) and set `JAVA_HOME`.
2. Install the Android command-line tools and set `ANDROID_HOME`. Then install the SDK packages:
   ```
   sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0"
   ```
3. Build, test, lint and install:
   ```
   gradlew testDebugUnitTest assembleDebug lintDebug
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```
   If the SDK is not found, create `local.properties` containing `sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk`.

## Phone setup
1. Open the app, tap **Accessibility service**, go to **Installed apps**, open **Lazy Scroll**, and turn it on.
2. If that switch is greyed out ("Restricted setting"), open **App info**, then ⋮, then **Allow restricted settings**, and try again.
3. Tap **Battery** and select **Unrestricted**.
4. Turn on the **On / Off** card. Optionally, add the Quick Settings tile.

## Logs
```
adb logcat -s ReelAutoNext
```
- `master=… autoSkip=… overlay=… -> running=…` when a switch changes.
- `active=<package> (reason)` when a player appears or goes away.
- `path=progress pos/dur=…` or `path=none` every 5 s while auto-skip is on.
- `swipe (progress|button)`.

## Known limits
- The view ids were checked on Instagram 457 and YouTube 21.47. Either app can rename them in an update, and then auto-skip stops.
- Videos without a readable progress bar (photo posts, or YouTube in a non-English UI) are never auto-skipped. Use the Next button for those.
