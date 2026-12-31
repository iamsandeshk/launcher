# Feature checklist

How each item was checked:

- **T**: an automated test passes
- **S**: drawn in a UI test and looked at
- **E**: used on an Android 14 emulator with the release build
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
