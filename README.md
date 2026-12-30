# UX Launcher

An Android Home app in Kotlin and Jetpack Compose: a frosted smart page, a floating bubble drawer, Liquid Glass, widgets, icon packs, search and an on-device assistant.

Package `com.uxlancher.launcher` · Android 8.0 (API 26) or newer · `arm64-v8a` and `x86_64`

- [PLAN.md](PLAN.md): modules and order of work
- [CHECKLIST.md](CHECKLIST.md): every feature and how it was checked
- [LIMITS.md](LIMITS.md): what Android does not allow, and what is not tested

## Two builds

| Flavor | For | Extra |
| --- | --- | --- |
| `full` | Sideloading | SMS search, all-files search, and notification shade, recents and lock-screen gestures |
| `play` | Google Play | None of those permissions. File search covers folders you pick |

Both use the same package name, so only one can be installed at a time.

## Build the APK

You need JDK 17 or newer and the Android SDK (platform 37.2). Android Studio installs the SDK for you.

```bash
./gradlew :app:assembleFullRelease     # app/build/outputs/apk/full/release/app-full-release.apk
./gradlew :app:assemblePlayRelease     # app/build/outputs/apk/play/release/app-play-release.apk
./gradlew :app:bundlePlayRelease       # App bundle for Google Play
```

### Your own signing key

Without a key, release builds are signed with your computer's debug key. That is fine for trying the app, but Google Play refuses it. For a real release:

```bash
keytool -genkeypair -v -keystore ux-launcher.jks -alias ux -keyalg RSA -keysize 4096 -validity 10000
```

Then create `keystore.properties` in the project folder. Git ignores this file and `*.jks`. Keep a copy of both somewhere safe: without them you cannot update the app.

```properties
storeFile=ux-launcher.jks
storePassword=…
keyAlias=ux
keyPassword=…
```

## Install

1. Copy the APK to the phone and open it, or run `adb install -r app-full-release.apk`.
2. Allow installs from that source if Android asks.
3. Open **UX Launcher**, follow the setup and choose **Set as Home app**.

On Android 13 and newer, a sideloaded app must be allowed before notification access, SMS or the accessibility service can be turned on: Android Settings › Apps › UX Launcher › ⋮ › **Allow restricted settings**.

To go back: Android Settings › Apps › Default apps › Home app.

## Tests

```bash
./gradlew testDebugUnitTest :app:testFullDebugUnitTest   # unit and UI tests, no device needed
./gradlew :app:lintFullRelease :app:lintPlayRelease
./gradlew :app:generateBaselineProfile                   # with a phone connected
./gradlew :baselineprofile:connectedFullBenchmarkReleaseAndroidTest   # start-up and frame times
```

The UI tests save pictures in `app/build/screens`.

## Device test checklist

Things an emulator cannot show. Please try these on a real phone.

**Feel**
- [ ] Swiping pages and the drawer is smooth, and reaches 120 Hz on a 120 Hz phone
- [ ] Catching the drawer in mid-swipe and reversing it feels natural
- [ ] An app grows from its icon. Closing with the Home gesture: does it shrink into the icon? (depends on the phone)
- [ ] Glass edges bend the wallpaper behind them; tilting the phone moves the wallpaper slightly

**Home**
- [ ] Long-press an icon, keep the finger down and move: the popup closes and the drag starts
- [ ] Drag to the screen edge to change page; onto an icon to make a folder; into and out of the dock
- [ ] Add a widget that needs setup, resize it, drop a second widget on it to stack them
- [ ] Each of the 8 page transitions; an 8 × 8 grid; layout lock
- [ ] Pinch, double tap and two-finger swipes, on empty space
- [ ] Restart the phone: everything is where you left it

**Apps**
- [ ] Install, update and remove an app: icons follow
- [ ] Work profile apps show a badge, and can be paused
- [ ] A third-party icon pack; another icon for one app
- [ ] Notification dots appear and go away

**Search and assistant**
- [ ] Contacts, files, and (full) messages
- [ ] Weather for your place and for a city; "20 usd in eur"
- [ ] Voice input
- [ ] Gemini Nano on a supported phone; Gemma download, pause, use, delete
- [ ] Copy a phone number, open the assistant: a chip appears. Nothing happens until you tap
- [ ] Select text in another app › **Ask UX Launcher**; share text to it
- [ ] A reminder arrives, and does so after a restart too
- [ ] Morning greeting, tasks with Done / Later / Skip, evening review, quiet hours

**Care**
- [ ] TalkBack: move an icon with the actions menu, open the drawer, use search
- [ ] Largest font size and display size
- [ ] Battery use after one day: Android Settings › Battery
- [ ] Back up, clear the app's data, restore

## Services and licences

Weather by [Open-Meteo](https://open-meteo.com/) (CC BY 4.0, free for non-commercial use), exchange rates by [Frankfurter](https://frankfurter.dev/). Library licences are in the app under Settings › About and licences. All artwork is original.
