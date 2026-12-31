# Feature checklist

How each item was checked:

- **T**: an automated test passes
- **S**: drawn in a UI test and looked at
- **E**: used on an Android 14 emulator with the release build (the last rounds of 1.1 with a debug build of the same code)
- **B**: built, but its result was **not seen running**. These are repeated in [LIMITS.md](LIMITS.md#not-tested-here)

## Builds
| Feature | Checked |
| --- | --- |
| `full` and `play`, release (R8) | Both E |
| `play` without SMS, all-files or accessibility | Permissions of the built APK listed |
| Lint | 0 errors |

## Design
| Feature | Checked |
| --- | --- |
| Smart home: ring clock, weather, cards, trip route, chips, assistant pill, dock | T S E |
| Bubble drawer with search on top and dock below | T S E |
| Glass: AGSL refraction (13+) | T (compiles) S E |
| Glass: blur (12) and tint (below) | T (choice of level only) |
| Light and dark, switched while running | T S E |
| Dynamic colour | B |

## Launcher
| Feature | Checked |
| --- | --- |
| Setup and default Home app | T S E |
| Apps, open, app info | T E |
| App shortcuts in the popup, pinned with + | E |
| Opening a shortcut | B |
| App installed or removed | T E |
| Uninstall from the popup, work profile | B |
| Widgets: add with Android's permission dialog, live updates | E |
| Widgets: stack, resize, unstack, set up again | T (logic) |
| Widgets: own configuration screen | B |
| Icon pack: choose, remove, install again | T E (a small test pack) |
| One icon per app | B |
| Shapes, sizes, labels | T S |
| Notification dots | S, listener B |
| Wallpapers, parallax | S, tilt and photo depth B |

## Home and gestures
| Feature | Checked |
| --- | --- |
| Pages: add, delete, reorder | T S |
| Dock, folders by dragging | T S E |
| Grid up to 8 × 8, nothing lost when it shrinks | T |
| 8 page transitions | T (maths), Slide: E |
| Layout lock | T |
| Long-press popup; moving the finger closes it and starts the drag | T S E |
| Drag within a page and onto an icon | T E |
| Drag to another page, to the dock, out of a folder | T (drop logic) |
| Multi-select | T S |
| Long-press on empty space | T S E |
| Swipe up, swipe down | T E |
| Pinch, two fingers, double tap | T (recognition) |
| Home button returns to the first page | T E |

## Layouts
| Feature | Checked |
| --- | --- |
| App Library, A–Z, vertical grid, paged grid, bubble cloud | S (App Library and bubble cloud also E) |
| Home Screen only | E |
| Hide apps | E |

## Animation
| Feature | Checked |
| --- | --- |
| Springs that can be interrupted | T (drawer decision), E (runs) |
| Open from the icon | B |
| Return into the icon | B |
| 120 Hz | B |

## Focus (1.1)
| Feature | Checked |
| --- | --- |
| Focus page as page −1, the only place for it; start with a length, end; wallpaper follows it | T S E |
| Hidden apps; categories with exceptions; phone, clock and Settings always stay | T S E |
| Own pages and dock; the usual pages are never touched | T |
| Locks: wait, sentence, screen lock, until the end | T S (wait, sentence), screen lock B |
| Do Not Disturb on, and back to what it was | T E |
| Timer with rounds, breaks, pause and skip; right after a long gap | T S |
| Running notification with a clock | E, its buttons B |
| A running focus survives an update and a hard restart | E |
| Schedules, over midnight and a clock change | T |
| Goal from a task, done from the page | T S |
| Seven days and streak | T E |
| Assistant: "start work focus", "focus for 25 minutes", "end focus", "note that …" | T |
| Quick note, dark theme, media volume | Note: T; others B |
| Torch, quick settings tile, photo wallpaper per focus | B |
| Backup with focus modes, their pages, limits and note; 1.0 backups still restore | T |
| Update from 1.0.0 keeps the layout | E |

## Strict focus and Sleep (1.2)
| Feature | Checked |
| --- | --- |
| Apps that were not added: gone from Home, drawer and search until the end, no extra minutes | T |
| Opened from elsewhere: closed at once, Home comes back | E |
| Four looks of the running time | T S |
| Three exit tokens a month; none left means no early end | T S |
| Sleep: time, note and Phone only; Home cannot be reached | T S E |
| Night notes on the Focus page, deleted with two taps, never in a backup | T S |
| 8 hours at most, Sleep 1 hour at least, for lengths, rounds and schedules | T |
| Focus modes of version 1.1 become strict lists of allowed apps | T E |
| "Silk" instead of the grey default wallpaper; new time and weather widget | T S E |

## App limits and locks (1.1)
| Feature | Checked |
| --- | --- |
| Order of rules, extra minutes, strict | T S E |
| Block screen on opening from Home | T S |
| `full`: app opened outside the launcher is closed | E |
| "5 more min" opens it for that time | T E |
| Screen time from Android's usage records | T E |
| Daily limit reached | Time running out while the app is in front: E (with extra minutes, same code). Opening it after the daily limit: E |
| Pause before opening; screen lock on an app | T S (screens), screen lock prompt B |
| `play`: notification when time is up | B |

## Search
| Feature | Checked |
| --- | --- |
| Calculator, units, natural language, web row | T S E (units) |
| Currency, cached with date | T |
| Apps, settings | T |
| Contacts, files, messages, app shortcuts | B (file filters: T) |

## Assistant
| Feature | Checked |
| --- | --- |
| Rules for every action | T |
| Nothing risky without a tap; "call" opens the dialler | T S E |
| Model replies checked before use, fall back in order | T (with stand-in models) |
| Gemini Nano, Gemma download and use | B |
| Voice | B |
| Clipboard chips, only when focused, never stored | T |
| Shared text: chips, never acts by itself | T S |
| "Ask UX Launcher" on selected text | E |
| Daily flow, evening review, quiet hours | T |
| Cards for events, charging, headphones | T |
| Reminders | B |

## Settings
| Feature | Checked |
| --- | --- |
| Every page opens; changes are saved | T S |
| Setup, one permission at a time | T S E |
| Backup and restore | T |

## Quality
| Feature | Checked |
| --- | --- |
| Layout survives a killed process | E |
| Damaged or lost database is repaired | T |
| Contrast (WCAG AA), labels, actions for TalkBack | T (contrast, labels), TalkBack itself B |
| Memory | About 40 MB PSS on the emulator |
| Idle work | 1 frame drawn in about 20 seconds at rest |
| Baseline profile | Recorded on the emulator in one pass (19,941 rules) and packed in both releases. Its speed gain was not measured |
