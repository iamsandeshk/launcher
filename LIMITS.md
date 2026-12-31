# Limits

## Not possible on Android, and what the app does instead

| Wish | Why not | Instead |
| --- | --- | --- |
| Every app closes into its icon | Only the system animates another app's window. Phones whose Recents app is AOSP-based send the Home app a "gesture contract" (undocumented intent extras, read here with public classes only) | Where it is sent, the launcher answers with the icon's place on the current page. Elsewhere the icon plays its own settle animation |
| Glass refracts other apps or Android's own wallpaper | Apps may not read those pixels | Glass bends the launcher's built-in wallpaper or your photo. Over the Android wallpaper it is translucent |
| True depth from a photo | No on-device depth model is included | An estimate moves the lower and sharper parts more. It looks best with a clear foreground |
| Open notifications, quick settings or recents, lock the screen | No public API for launchers | `full` uses an accessibility service you turn on. `play` does not offer these actions |
| SMS search and all-files search on Google Play | Play policy does not permit these permissions for launchers | `full` only. `play` searches folders you pick |
| App shortcuts and pinning for a launcher that is not the default | Android gives access to the default Home app only | These appear once UX Launcher is your Home app |
| Block an app opened from a notification, Recents or another app | No public API for launchers. Google Play does not accept an accessibility service for this in a launcher | `full` closes it with an accessibility service you turn on. `play` holds back everything opened from Home, and sends a notification when a limit is reached |
| "Force stop" another app | Only the system and managed phones can | A strict focus sends the app away and shows Home at once, so it may be seen for a moment. Up to Android 13, `full` also ends what it left in the background. From Android 14 Android ignores that for other apps, so music may keep playing |
| A focus that cannot be escaped at all | See the next row. Phone, clock and Android's Settings also stay reachable, because calls, alarms and safety must work | Three exit tokens a month are the only early way out inside the launcher |
| An app lock or limit nobody can get around | Anyone can turn the service off, choose another Home app or uninstall this one. Stopping that needs a managed phone | It is a help for you, not protection from someone who knows your phone |
| Daily limits without a permission | Android tells app times only to apps with Usage access | You turn that on in Android's settings. Without it, focus, pause and screen lock work, and limits do not count |
| Silent uninstall | Android always asks | The system dialog is shown |
| Hide Android's "pasted from clipboard" message | System behaviour from Android 12 | Reading happens only when the assistant is open and focused. It can be turned off |
| Exact reminders | Exact alarms need a special permission | Reminders may arrive some minutes late while the phone sleeps |
| Android 15 Private Space | Needs extra launcher work and system rules | Not supported: private apps stay reachable through Android's settings |

## By design

- "Call" opens the dialler with the number filled in. You press the call button there.
- In "Home Screen only", **Remove** on an app hides it, because there is no drawer to find it in. Undo it under Settings › App drawer › Hidden apps.
- The map in the trip card is a drawing, not a real map. **Directions** opens your maps app.
- "in 25 min" on that card is the time until the event starts, not a travel time.
- Backups leave out the wallpaper photo, and restored widgets need one tap to be set up again. Android's automatic backup is off, so a layout never comes back half-finished.
- Only `arm64-v8a` and `x86_64`, because the model library has code for these two.
- Open-Meteo's free service is for non-commercial use. A commercial release needs a paid plan, or a change of address in `Weather.kt`.
- Currency rates are daily reference rates, shown with their date.

- A focus that uses your usual pages locks the layout while apps are hidden, so nothing moves into the gaps. Give the focus its own pages to arrange them.
- The timer sounds at alarm volume, so that it is heard while the phone is silenced. If Android has stopped the launcher and the phone is in deep sleep, it may be late.
- From Android 15, Do Not Disturb set by an app appears as a mode of its own in Android's settings. It is ended with the focus.
- If you change Do Not Disturb yourself during a focus, your choice stays.
- Focus history, limits and the quick note stay on the phone. They are in a backup file only when you make one. Night notes are never in it.
- A focus lasts 8 hours at most, Sleep 1 hour at least. Longer schedules are shortened. Pausing a timer moves its end.
- A schedule you have just changed starts with its next window, not in the middle of the current one.
- During a strict focus a backup does not replace the focus modes.
- "Emergency" fills in 112, which mobile networks route to the local emergency service in most countries. Android's own emergency dialler has no public way to be opened.

## AI

- Gemini Nano exists only on phones listed by Google, needs the launcher in the foreground and has a usage quota.
- Gemma 4 E2B is a download of about 2.5 GB and needs a phone with about 8 GB of memory.
- With neither, built-in English rules answer. They know the actions in the list, and do not chat.
- Speech uses the phone's recogniser. It runs offline only where the phone supports that.

## Not tested here

The app was built and tested in a container with a slow software emulator (Android 14, no graphics card, no Google services, most internet hosts blocked). These parts are built, but nobody has seen them work yet. The [device test checklist](README.md#device-test-checklist) covers them.

- 120 Hz and smoothness, the open-from-icon and return-to-icon animations, tilt parallax, photo depth, dynamic colour
- Weather, city search and exchange rates against the real services
- Gemini Nano, the Gemma download and answers, voice input
- Work profile, opening a shortcut, uninstalling from the popup, icon packs from the store (only a small test pack was used), one icon per app, widgets with a setup screen
- Contacts, file and message search with real data; notification dots; reminders
- Strict focus: closing on phones with their own background limits, and what still plays in the background afterwards; calls and alarms during Sleep
- Focus: scheduled start on a real clock, photo wallpaper per focus, screen lock prompts, quick settings tile, torch, own pages arranged by hand, the timer sound, Do Not Disturb on Android 15 and newer
- Swipes in the first seconds after a cold start: on the slow emulator the first one was sometimes missed
- The speed gained from the baseline profile
- The look of the glass fallbacks on Android 12 and older
- TalkBack, battery use over a day, and any Android version other than 14 (UI tests ran as Android 15)
