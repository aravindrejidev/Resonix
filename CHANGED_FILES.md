# Changed files only — round 10

Relative to the `Resonix-main.zip` you uploaded (the repository with rounds 5–9 in it). Copy the contents of the `Resonix-main/` folder in this zip over your project; every file here is a **complete file** (not a patch), so it simply replaces or adds that file. With the `apply-changes.yml` workflow: upload `Resonix-changes.zip` to the repository root and it does the rest.

**What this round is:** the new logo (app icon, README logo, banner), the re-ordered full-frame Now Playing, sliding (marquee) song and artist names, the Output button with its output list, and the Audio pipeline card. Details are at the end of `CHANGES.md` (Round 10).

## Delete

Nothing has to be deleted for the build to work. These two are leftovers that are no longer used (the workflow removes them; with a manual merge you can delete them yourself):

- `docs/logo.svg` (replaced by `docs/logo.png`)
- `docs/f` (stray 1-byte file)

## Added

| File | What |
|---|---|
| `app/src/main/res/drawable-nodpi/ic_launcher_logo.png` | the new logo, as the app icon's foreground picture |
| `docs/logo.png` | the new logo for the README header |
| `app/src/main/java/com/resonix/player/ui/OutputUi.kt` | what the Output button and its panel show |
| `app/src/main/java/com/resonix/player/ui/SignalPath.kt` | builds the stages of the Audio pipeline |
| `app/src/main/java/com/resonix/player/ui/components/MarqueeText.kt` | one-line text that slides when it is too long |
| `app/src/main/java/com/resonix/player/ui/components/OutputSheet.kt` | the Output panel |
| `app/src/main/java/com/resonix/player/ui/components/PipelineCard.kt` | the Audio pipeline card |

## Modified

| File | What |
|---|---|
| `CHANGES.md` | Round 10 |
| `README.md` | logo, Now Playing, Output button, Audio pipeline |
| `docs/banner.svg` | the new mark in place of the old icon on the plate |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | now shows `ic_launcher_logo.png` |
| `app/src/main/res/drawable/ic_launcher_background.xml` | plain black |
| `app/src/main/java/com/resonix/player/MainActivity.kt` | passes the outputs and the pipeline to Now Playing |
| `app/src/main/java/com/resonix/player/playback/AudioRouteMonitor.kt` | list of outputs, the picked output |
| `app/src/main/java/com/resonix/player/playback/EngineSettings.kt` | Direct USB flag can be overridden |
| `app/src/main/java/com/resonix/player/playback/PlaybackController.kt` | `selectOutput` |
| `app/src/main/java/com/resonix/player/playback/PlaybackService.kt` | `selectOutput`, plans for the picked output |
| `app/src/main/java/com/resonix/player/ui/PlayerViewModel.kt` | exposes the outputs, `selectOutput` |
| `app/src/main/java/com/resonix/player/ui/neo/NeoIcons.kt` | Speaker, Usb, Bluetooth, Tv, Timeline icons |
| `app/src/main/java/com/resonix/player/ui/screens/NowPlayingScreen.kt` | new layout, marquee, Output button |

## Not compiled

The Compose and Android parts could not be built here (no Android SDK). They were syntax-checked, and the plain-Kotlin parts (`SignalPath`, `OutputUi`) were compiled and run with stand-ins. If the build reports an error, copy the line from the run's Summary page.
