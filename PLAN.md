# Plan

One Gradle module per area, so each can be built and tested by itself.

| Module | Holds |
| --- | --- |
| `:core` | Models, settings (DataStore), database (Room), grid logic, apps, weather, tasks, notification dots, focus modes, timer and app rules, screen time, backup |
| `:design` | Theme, Liquid Glass shader and fallbacks, icons, wallpapers, springs |
| `:gestures` | Long-press, popup and drag state machine; swipes, pinch and double tap |
| `:widgets` | Android widgets, icon packs, icon shapes and cache |
| `:layouts` | Home pages, dock, folders, drawers, smart page, home sheets |
| `:search` | Calculator, units, currency, matching, search engine |
| `:ai` | Actions, rules, Gemini Nano, Gemma, voice, clipboard, daily flow |
| `:settings` | Settings screens, setup, permissions |
| `:app` | Activities, wiring, `full` and `play` flavors |
| `:baselineprofile` | Baseline profile generator and startup benchmark |

Order of work: core → gestures and design → widgets and icons → search → AI → layouts → settings → app → tests, release builds, documents.
Version 1.2: Focus page left of Home → strict focus, exit tokens, Sleep → new default wallpaper and time widget.

Version 1.1: focus engine → pages of their own per focus → control panel and cards → app limits and locks → settings → tests, device run, documents.
After each module: build, test, fix, commit.

See `CHECKLIST.md` for the state of each feature and `LIMITS.md` for what Android does not allow or what could not be checked.
