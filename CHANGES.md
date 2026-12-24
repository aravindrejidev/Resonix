# Resonix – playback / settings fix pass

## Bugs fixed
| Symptom | Cause | Fix |
|---|---|---|
| Mini player cover did not change with the song | `rememberAlbumArt` used `produceState`, which keeps its *old* value when the key changes, so it never loaded the new cover | State is now created per art URI (`AlbumArt.kt`) |
| Seek bar did nothing, Play/Pause/Next/Prev dead, phone media player empty | Every command went UI → Media3 `MediaController` → `MediaSession` → custom `SimpleBasePlayer` → engine; any break in that chain silently dropped the command and no notification appeared | Media3 removed. `PlaybackService` is now a plain service driven by direct calls (`PlaybackController`), with a framework `MediaSession` + its own media notification |
| Seek landed ~0.1 s early and the bar snapped back | Backward keyframe seek; position kept showing the old value until the decoder caught up | Sample-accurate seek in the decoder; position shows the seek target immediately |
| Pressing Play after the output device disappeared did nothing | `resumeTrack()` only restarted an existing stream | Stream is reopened when needed |
| Sleep timer died when the app was closed | Lived in the ViewModel | Now lives in the service |

## Settings / Tools that are now real (everything except the EQ)
* Output (Auto / AAudio / OpenSL ES), Exclusive mode – stream is reopened immediately
* Bit-perfect – on: each file at its own sample rate; off: everything resampled to 48 kHz (applies from the next song)
* Direct volume control – in-engine volume, slider in Settings and on Now Playing
* ReplayGain Off / Track / Album (also Opus R128 tags)
* Peak limiter on/off (only engages when gain/bass/width can raise the level, so default playback is untouched)
* Tools → Preamp, Bass boost, Stereo width, Balance
* Tools → Signal shows the real output stream (e.g. "AAudio · Exclusive · 96 kHz")
* Settings → Playback → Notification controls (opens system settings if notifications are blocked)

## Still to do
* Equalizer (UI only; `eqEnabled` / `eqBands` / `eqPreset` are saved but not applied). Plug it into `DspChain::process` in `cpp/Dsp.h`, before the limiter.

---

# Round 2 – Now Playing redesign, full-frame artwork, sectioned Settings

## Now Playing (`ui/screens/NowPlayingScreen.kt`)
One structure, two looks – top bar (close · "Playing from <folder>" · ⋮) → artwork → title / artist →
seek bar + times → transport → [volume] → output line.
* **Full-frame artwork** (default): the cover fills the top of the screen edge-to-edge, fades into a
  background tinted from the cover's own colours (`ui/ArtPalette.kt`), flat Apple-style controls,
  "Hi-Res Lossless / Lossless" badge under the seek bar, quality caption on the cover, drag the cover
  down to close, status-bar icons forced light while it is showing.
* **Framed**: the previous raised-plate look, now on the same structure (left-aligned title block,
  quality chips, ⋮ menu).
* **⋮ menu** (`ui/components/PlayerMenu.kt`): Full-frame artwork on/off · Keep screen on · Sound tools.

## Settings (`ui/screens/SettingsScreen.kt`)
The one long list is now a list of **sections**, each opening its own page of grouped settings:
Appearance · Player · Library · Audio engine · About. Every row on the main list shows what is
currently chosen. System Back (and tapping the Settings tab again) steps out of a section.
* New: Player → **Full-frame artwork** switch (same setting as the ⋮ menu: `SettingsState.fullFrameArt`).

## Other
* `NowPlayingUiState` gained `channelCount`, `bitrateKbps`, `source` (folder name).

---

# Round 3 – backend: DVC done properly, maximum-clarity output for AUX and USB DAC

## Direct volume control (before: a plain software gain on top of Android's volume)
* **Dither + 64-bit maths**: attenuation happens in double precision and is rounded once, at the end, with TPDF dither (`cpp/Quantizer.h`).
* **System volume folded in**: switching DVC on moves Android's current attenuation into the engine level, so loudness never jumps (`playback/DirectVolume.kt`, maths in `OutputPlanner.kt` → `VolumeMath`).
* **System volume parked at maximum while music plays**, put back at equal loudness when it stops/pauses (also after a crash). Optional: Settings → Audio engine → Volume.
* **Hardware volume keys control the DVC level** (media session in remote-volume mode).

## Output path
* **Output format** Auto / Float / 32 / 24 / 16 bit; engine does the final rounding itself (`cpp/Quantizer.h`).
* **Dither** Off / Auto / Always. *Auto* adds it only when the signal was changed or has to be rounded down – an untouched 16-bit file played to a 16-bit stream is bit-exact (verified in `enginetest`).
* **Resampler quality** Standard / High / Maximum (libswresample filter size, cut-off, precision). 20 kHz passband error: 0.50 dB → 0.006 dB → 0.000 dB.
* **Sample-rate planning** (`OutputPlanner.chooseRate`): the file's rate if the output takes it, else the nearest rate of the same family (44.1 → 88.2/176.4, 48 → 96/192). Bit-perfect off = the device's own mixer rate (was a fixed 48 kHz).
* **Accurate seek / position** and normalised stream start time (done in round 1/2, kept).
* Adaptive buffer: grows by one burst whenever the device underruns. Denormal flush in the bass filter.
* Stream open falls back step by step: DAC refused → default device, 24-bit refused → float, etc.

## USB DAC
* `playback/AudioRouteMonitor.kt`: knows where the sound is going (USB DAC / AUX / Bluetooth / HDMI / speaker) and what the device accepts.
* `playback/UsbBitPerfect.kt` (Android 14+): `AudioManager.setPreferredMixerAttributes` with the best bit-perfect format the DAC offers (rate, channels, smallest container that holds the file's bit depth) and a *strict* stream (no conversion, no SRC, shared path). Volume then comes from DVC, which is switched on automatically while it is engaged.
* Plugging / unplugging a DAC re-plans the current song and continues from the same position.
* Settings → Audio engine shows the connected output and whether bit-perfect is available.

## Tests that were run on the host (real FFmpeg, real Oboe headers, fake output device)
`Dsp.h`, `Quantizer.h`, the decoder (FLAC/MP3/Opus), the whole `AudioEngine` (16-bit and 24-bit/96 kHz files are bit-exact at the output; plan → stream request; fallbacks; reopen rules; xrun handling; mid-song resume), and the planner / DVC maths.

---

# Round 4 – the equalizer engine (graphic + parametric)

## Engine (`cpp/Eq.h`, wired into `cpp/Dsp.h` ahead of everything else in the chain)
* One cascade of up to 32 biquads in 64-bit precision, one set of filter memories per channel.
* Filter types: **Peak, Low shelf, High shelf, Low-pass, High-pass, Notch** (RBJ designs, Q-form for shelves — the same convention as Equalizer APO / AutoEQ).
* **Glide, no clicks**: frequency, gain and Q glide to a new value in ~10 ms; switching a band on/off fades through flat; switching the EQ on/off cross-fades. Verified: a 0 → +15 dB jump produces no discontinuity.
* **Auto headroom**: the stage is turned down by the highest point of the combined response (measured on a fine log grid at the real sample rate), so boosting can never clip.
* **Bit-exact when idle**: EQ off, or every band at 0 dB → the stage is skipped entirely (a 16-bit file still comes out identical, verified end to end).
* Real-time safe: parameters reach the audio thread through a sequence-locked set of atomics — no locks, no allocation; verified under ThreadSanitizer, AddressSanitizer and UBSan.

## Settings / model (`audio/EqModel.kt`, `ui/AppSettings.kt`)
* `peqEnabled`, `peqBands` (up to 16), `eqAutoHeadroom`; graphic EQ (`eqEnabled`, `eqBands`) is now applied too.
* The graphic EQ is ten octave bands (31 Hz … 16 kHz, Q 1.41); both equalizers occupy fixed slots of one cascade, so turning one off never disturbs the other.
* Filter maths in Kotlin = the engine's C++ maths to 3·10⁻¹² (checked against values printed from C++), so the curve on screen is exactly what is applied.

## Tools screen
* **Graphic EQ** card (PREVIEW tag removed) now has the Auto-headroom row.
* **Parametric EQ** card, directly below it:
  * live frequency-response graph — drag a dot sideways for frequency, up/down for gain; a touch that does not land on a dot still scrolls the page;
  * band chips (1 · 80 Hz, …, + Add band), type chips, and for each of Frequency / Gain / Q: slider, − / + fine steps (1/12 octave, 0.1 dB, 0.05–0.5 Q) and a field you can tap to **type an exact value** ("2.5k", "-3.5", "0.71");
  * Band on/off, 0 dB reset, Delete; **Paste** (AutoEQ / Equalizer APO text from the clipboard), **Copy** (same format), **Reset**.

---

# Round 5 – housekeeping: docs, database, backup, Gradle wrapper

## Fixed
| Problem | Fix |
|---|---|
| README still said the equalizer was interface-only (note, feature list, Tools tab, roadmap, disclaimer) although Round 4 made it real | All of those now describe the working graphic + parametric EQ; EQ added to the DSP-chain diagram and stage table (it is the first stage); `Eq.h` added to the folder table; roadmap and LOC chart updated |
| Any database schema change wiped the library and the folder list (`fallbackToDestructiveMigration()`) | `exportSchema = true` + `room.schemaLocation` (`app/schemas/`), a `Migrations.ALL` list (`data/Migrations.kt`) and a policy: only the never-released versions 1 and 2 and downgrades may be rebuilt; any other version bump without a migration fails loudly instead of silently deleting data |
| `allowBackup="true"` with no rules would restore the library DB, the last-opened folder (SAF URI) and the Direct-volume state onto another phone, where those are invalid or wrong | `res/xml/backup_rules.xml` + `data_extraction_rules.xml`: only `resonix_ui_settings` is backed up / transferred |
| No `gradlew` in the repository | Official wrapper for Gradle 9.5.0 added (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`); README build section updated |
| Stray 1-byte file `docs/f` | Removed |

## Needs one build on a machine with the Android SDK
* The first `./gradlew :app:assembleDebug` writes `app/schemas/com.resonix.player.data.AppDatabase/3.json`. **Commit it** — it is the baseline every future migration is written and tested against.
* These changes were made without an Android SDK / NDK at hand, so they have not been compiled yet.

---

# Round 6 – gapless playback, honest output rate, ring-buffer fix

All native changes below were compiled against the real Oboe 1.11.0 headers and exercised on a Linux host with the real `AudioEngine`, `AudioDecoder` (FFmpeg) and DSP, driving a stand-in for Oboe by hand: 79 checks pass in a normal build, under AddressSanitizer + UBSan and under ThreadSanitizer (no warnings), 20 repeated runs (5 of them under CPU load) and a separate 2^32-sample ring-buffer run. The Kotlin parts (`PlaybackQueueManager`, `NativeAudioEngine`) were compiled with Kotlin 2.4.20 against stubs for coroutines and Room; the Android UI, service and Gradle changes were only parsed, not built.

## Added
* **Gapless playback** (setting *Gapless playback*, on by default).
  * Engine: two decoders. `prepareNextFd()` opens the following song while the current one plays; when the playing decoder ends, the decode thread carries on with the prepared one and records the exact ring-buffer position where it starts (the *boundary*). The audio callback splits its block at that position, so the ReplayGain of the new song starts on its first sample. `consumeGaplessAdvance()` reports the hand-over; `getAudioTrackInfo()` / `getCurrentPositionMs()` follow the heard audio (the old song's position until the boundary, the new one's after). A seek while the old song is still audible goes back to the old decoder and drops the prepared song; `cancelNext()`, `isNextReady()`.
  * Only when both songs come out as the same stream: the engine refuses a different output rate or channel count; the service additionally requires the same bit depth with the USB bit-perfect mixer (its format was chosen for the first song) and the same sample rate with Bit-perfect output on.
  * Queue manager: prepares the follower after each load, after a shuffle change and after a seek, and moves `nowPlaying` / the queue index when the engine reports the hand-over.
  * Verified sample for sample: output of two songs is identical to the two decoded files back to back.
* **The real device rate** (Android 14+, `getHardwareSampleRate`) is read and shown (`device 96 kHz`).
* **Own resampling instead of Android's**: streams are opened without Oboe's sample-rate conversion (a lenient attempt with it remains the last resort). If the platform will resample (hardware rate differs; the stream came back at another rate; on older Android a shared stream on the speaker / headphone jack whose mixer rate is known), the decoder is reopened for that rate and the stream follows. Remembered per output, so later songs need no extra open. Not applied to the bit-perfect mixer or to exclusive streams the device grants.
* **Signed release workflow** (`.github/workflows/release.yml`) and environment-driven signing in `app/build.gradle.kts`.

## Fixed
* **Ring buffer indices were `size_t`**: on armeabi-v7a they wrapped after about 3 hours of 192 kHz stereo (about 12 hours at 48 kHz) and, because the capacity is not a power of two, put the read position in the wrong place. Now 64-bit everywhere. Copies are two straight `memcpy`s instead of a modulo per sample (less work in the audio callback).
* **Bit-perfect planning assumed 2 channels** for every song; the real channel count is now read from the file (mono / multichannel files no longer ask for a mismatching mixer format).

## Files
Native: `RingBuffer.h`, `AudioEngine.h/.cpp`, `native-lib.cpp`. Kotlin: `NativeAudioEngine.kt`, `PlaybackQueueManager.kt`, `PlaybackService.kt`, `AppSettings.kt`, `SettingsScreen.kt`. Build: `app/build.gradle.kts`, `.github/workflows/release.yml`.

## Not done
* **Queue view and playlists** (needs interface design and a database migration 3 → 4; the migration path from Round 5 is ready for it).
* The direct USB (UAC2, libusb) output path that bypasses AudioFlinger entirely.

---

# Round 7 – queue view and playlists

## Added
* **Queue view.** Now Playing → three-dot menu → *Queue*. Songs in play order, current one highlighted, played ones dimmed; tap = jump, cross = remove, bin = clear what follows. The queue is published to the UI as a `QueueSnapshot` on `PlaybackStateBus.queue`, which changes only when the queue does (not on every tick).
* **Queue editing in `PlaybackQueueManager`**: `playAt`, `enqueueNext` ("Play next"), `enqueue` ("Add to queue"), `removeFromQueue`, `clearUpcoming`, `playTracks` (play a list as the queue). Adding while the queue had played out starts the new song. Index bookkeeping no longer assumes a song appears once (a queue may hold a song twice); the gapless hand-over picks the occurrence right after the current position. Every change re-prepares the gapless follower.
* **Song actions sheet** (`TrackActionsSheet`): press and hold a song in Home, Search, a playlist or the queue. `TrackRow` got an optional `onLongClick`.
* **Playlists** (`PlaylistsScreen`, opened from the playlist button on Home or the Home menu; it sits over the tabs and under the mini player / navigation bar).
  * Data: `playlists` and `playlist_tracks` tables (`Playlist`, `PlaylistEntry`, `PlaylistDao`), **database version 4** with `MIGRATION_3_4` (two `CREATE TABLE` statements exactly as Room generates them; nothing existing is touched). Entries refer to songs by `trackUri` without a foreign key, so a rescan that rewrites track rows never empties a playlist.
  * Create / rename (duplicate names refused) / delete, add one or many songs, remove a single occurrence, Play / Shuffle from any song.
  * Shared `NeoDialog`, `NameDialog`, `ConfirmDialog`, `NeoTextField` components.
* Back handling: sheet first, then Now Playing (its queue first), Search, Playlists (playlist → list → closed), tabs.

## Checked
* The playlist SQL (migration DDL and every DAO query) was run in real SQLite; the resulting `PRAGMA table_info` matches what Room expects.
* `PlaybackQueueManager`, `PlaybackStateBus`, `Playlist.kt`, `PlaylistDao.kt` compile with Kotlin 2.4.20 against stubs for Room and coroutines.
* **Not compiled / not run**: all Compose UI (`PlaylistsScreen`, `QueueScreen`, `TrackActionsSheet`, `NeoDialogs`, the edits to Home / Search / Now Playing / MainActivity), `PlayerViewModel`, `PlaybackService` and the Room-generated code. No Android SDK or Compose libraries were available. Names of the new icons (`AutoMirrored.Rounded.QueueMusic` / `PlaylistAdd` / `PlaylistPlay`) are from memory.

## Not done
* Reordering songs (drag) in a playlist or the queue.
* Backing up playlists.

---

# Round 8 – Direct USB output (USB Audio Class driver)

Resonix can now play to a USB DAC **without Android's audio stack**: no AudioFlinger, no mixer, no Android resampler. Off by default (Settings → Audio → *Direct USB output (experimental)*).

## Added
* **Native USB audio driver** (`UsbAudio`, `UsbTransport`, `UsbfsTransport`, `UsbStreamer`, `UsbDirect`):
  * `UsbAudio` — parses the device's raw descriptors (UAC1 and UAC2: alt settings, channels, subslot size / bit resolution, rates, endpoints, sync type, feedback endpoint, clock topology incl. selectors / multipliers), asks the UAC2 clock for its rates (GET_RANGE), chooses the alt setting for a song (exact rate and channels; smallest sample size that holds the song's bit depth; mono may use a stereo alt) and the nearest rate when one is missing. Devices that need implicit feedback are refused.
  * `UsbfsTransport` — the kernel side, over the usbfs file descriptor of the `UsbDeviceConnection` with the ioctls libusb uses (`DISCONNECT_CLAIM`, `SETINTERFACE`, `CONTROL`, `SUBMITURB` / `REAPURBNDELAY` / `DISCARDURB`, `GET_SPEED`, `CONNECT`).
  * `UsbStreamer` — a thread keeping 12 isochronous transfers of about 4 ms queued, filling each just before it is sent. Packet sizes: exact nominal (remainders carried) without feedback; with an asynchronous endpoint the device's feedback value (10.14 or 16.16, read by plausibility) in 16.16. Silence rather than a stall when the decoder falls behind or playback is paused; failure (unplugged, or erroring for ~0.4 s) is reported once.
  * `UsbDirect` — the sequence a DAC wants: claim control + streaming interfaces, alt 0, set the clock and read it back, select the alt, stream; and the way out: streaming interfaces released first, the control interface last (the kernel's audio driver binds through it), so Android gets the DAC back.
* **Engine integration** (`AudioEngine`): `attachUsbDevice` / `detachUsbDevice` / `setUsbDirect` / `consumeUsbLost` / `isUsbStreaming`. When a song starts with a DAC attached and the setting on, Android's stream is closed and the DAC is opened (rate converted in the decoder if the DAC lacks it); the streaming thread pulls audio through the same `renderBlock` as the Oboe callback, so DSP, dither, ReplayGain and **gapless** work unchanged. A song in the same format as the open stream just carries on; anything the DAC cannot do falls back to Android's audio for that song and gives the DAC back.
* **Kotlin**: `UsbDirectManager` (finds the DAC, asks Android's permission, opens the connection, passes the descriptors and a duplicate of the file descriptor to the engine, reacts to plug / unplug), a Direct USB setting and status line in Settings → Audio, `UsbDirectStatus` on the state bus. In the service the direct output counts like the bit-perfect mixer for volume (Android's volume cannot reach the DAC, so it is folded into the engine level) and for the gapless rule (same rate and bit depth); losing the DAC moves the song back to Android's audio.
* Manifest: optional `android.hardware.usb.host` feature.

## Checked
* On a Linux host, with the real `AudioEngine`, `AudioDecoder`, DSP and USB code and a simulated DAC (`tools/host-tests/FakeDac.h`: synthetic UAC2 high-speed and UAC1 full-speed descriptors, control requests, isochronous transfers in virtual time, feedback values, unplugging): 84 USB checks + 130 engine checks, in a normal build, under ThreadSanitizer (no warnings) and AddressSanitizer / UBSan, repeated runs and under CPU load.
  * Descriptors parse as specified; rates come from GET_RANGE; formats and rates are chosen as described above; implicit feedback is refused.
  * Packet sizes are exact (44.1 kHz = 5 / 6 frames per microframe, 44 / 45 per frame at full speed), never exceed the endpoint, and follow a DAC whose clock is 0.1 % fast to within 0.2 % (16.16 and 10.14 feedback).
  * **The bytes the DAC receives are the song, exactly**: 16-bit and 24-bit (in 3 bytes) files, mono to stereo, two songs gaplessly back to back, a rate conversion; no frame lost, repeated or reordered.
  * Setting up and giving back: alt 0 → clock → alt, interfaces claimed once, released streaming-first; a DAC that refuses the clock, or reads back another rate, is not used; unplugging is noticed and the interfaces are handed back; with the setting off, or when the DAC cannot play a song, Android's audio is used.
* `UsbDirectManager`, `PlaybackStateBus` and the engine wrapper compile with Kotlin 2.4.20 against stubs. The service, settings and UI changes were parsed only.

## NOT checked (please read)
* **No real DAC was involved.** The usbfs layer (`UsbfsTransport`) compiles but has only ever run against nothing; real DACs differ (stalled requests, quirky feedback, clock selectors, how long they need to settle) and Android's permission flow, SELinux and kernel versions are untested. Expect to have to adjust something on the first real DAC.
* The NDK build (including armeabi-v7a) was not run.
* Not supported: DSD / DoP, hardware volume (UAC feature unit), implicit feedback, high-bandwidth (multi-transaction) endpoints are only read, not exercised.

---

# Round 9 – the DAC's volume control, reordering, and working from a phone

## Added
* **DAC hardware volume** (Direct USB). Feature Units are read from the descriptors (UAC1: control bit 1; UAC2: bits 3:2 read/write), the unit on the stream's input terminal is chosen, the range (UAC2 `GET_RANGE`, UAC1 `GET_MIN / MAX / RES`) and the current level are read when the DAC is first set up. `setGain()` is split in the engine: the DAC's volume takes as much of the attenuation as its range and step allow (its 0 dB, or its maximum if that is lower, counts as unity), software takes the remainder, so the samples stay untouched wherever the DAC can do it. The level is set *before* sound goes out; later changes go through a helper thread (the UI thread never waits for a control transfer; the latest request wins); the DAC is put back to where it was when Resonix lets go. Setting **Use the DAC's own volume control** (on by default); with it off the DAC is left at its unity and the engine does the volume.
* **USB report** (Settings → Audio → *Copy USB report*): phone, app, Android's view of the USB bus (vendor / product ids, permission, interfaces), the engine's state, the DAC's alt settings / rates / endpoints / sync type / feedback endpoint / volume range, and the last 300 driver log lines (every setup step and its result, the stream's periodic statistics). It replaces `adb logcat` for someone with only a phone.
* **Drag to reorder** the queue and the songs of a playlist: a grip at the end of every row. The row follows the finger, the rows it passes slide aside, the list is reordered on the spot and the change is sent once on release (`PlaybackQueueManager.moveInQueue`, `PlaylistDao.reorder`; the gapless follower is prepared again when the next song changes). The arithmetic (`ReorderMath`) is plain Kotlin, tested separately (936 checks, including where the playing song ends up for every combination).
* **Phone-friendly workflows**: `apply-changes.yml` (upload `Resonix-changes.zip` to the repository root and everything else happens: unpack, delete the listed files, mark `gradlew` executable, commit, start the build); `build.yml` now logs to a file, puts only the errors on the run's Summary page for copying, and keeps the whole log as an artifact.

## Fixed
* A latent lock hazard in the engine: the DAC object was destroyed while the pointer mutex was held. It is now destroyed after the lock is released.

## Checked
* The 160 engine checks (now including: a −20 dB level done entirely by the DAC with the PCM untouched, −80 dB with the DAC at its minimum and the rest in software, the setting off, a level change during playback reaching the DAC, the DAC put back on release, the report's contents) and 102 USB checks (feature units in UAC1 and UAC2, range queries, the planning arithmetic including DACs whose maximum is below 0 dB, the asynchronous path, restore) pass in a normal build, under ThreadSanitizer and AddressSanitizer / UBSan.
* The Compose parts of the reordering (and the clipboard action) were written like the rest of the UI and are **not compiled**.

## Not done
* **DSD (DoP)**. It needs a bit-exact path (no volume, no resampling) and a real DAC to tell whether the DAC recognises the marker bytes; it is better built once Direct USB has been seen working on a real DAC.

---

# Round 10 – new logo, a re-ordered Now Playing, sliding titles, an Output button and the Audio pipeline

## Changed
* **The logo** is the new mark (the "R" with the play triangle between waveform bars, in its ring). App icon: `drawable-nodpi/ic_launcher_logo.png` (432 × 432 px, the mark inside the central 66 dp circle, transparent around it) shown by `ic_launcher_foreground.xml`; the background layer is plain black, the black behind the logo. README header: `docs/logo.png` (the old `docs/logo.svg` is replaced). `docs/banner.svg` has the new mark in place of the old icon on its plate (everything else in the banner is as it was).
* **Now Playing, full-frame look** now has exactly the controls of the framed look (title, artist, format chips, seek bar, volume, transport, Output pill); only the cover differs. See *Round 10, second pass* below.
* **Title and artist never wrap.** `MarqueeText` keeps them on one line; one that does not fit rests 2 s, slides left at a steady 34 dp/s until its own copy is exactly where it started (56 dp gap, so the loop point cannot be seen), rests 2 s and goes on. The ends fade out while it moves. A song with a short name does not move at all. Used in both looks.

## Added
* **Output button** on both looks (a pill under the transport). It opens a panel with the outputs that are connected (phone speaker, AUX, USB DAC, Bluetooth, HDMI — not the earpiece or call links), the one in use ticked. Tapping one hands its device id to the engine (`AudioRouteMonitor.select` → `PlaybackService.selectOutput`), the song is re-planned and reopened on it from the same position. Details:
  * A pick holds until an output is added or removed; then it is let go and Android decides again (plugging in headphones should move the sound to them).
  * `AudioRouteMonitor` now publishes `devices` (the list, in a steady order) and `preferredId`; `route` follows the pick, so everything planned from the route (rates, bit-perfect, volume) follows it too.
  * With **Direct USB** on and a DAC ready, Android no longer lists the DAC, so it gets a first row of its own; picking any other output sets the engine's Direct USB flag off (`EngineSettings.apply(…, usbDirect)`) and plans through Android; picking the DAC row hands the choice back.
* **Audio pipeline** button under the list, opening a card (scrolls inside) with the stages of the signal path for the song that is playing, built by `SignalPath.build` from the settings, the track and the engine's own output line (`StreamFacts` takes that line apart; a wording change can blank a row but not break the card).

## Checked
* `SignalPath`, `StreamFacts` and `buildOutputUi` (plain Kotlin) were compiled with kotlinc against stand-ins for the Android / Compose types and run on sample cases: the output line of a shared AAudio stream with Android resampling, of an exclusive bit-perfect stream, of an OpenSL stream and of a Direct USB stream, an empty line, and the Output panel with and without Direct USB, with and without another output picked.
* The Compose and Android parts (the panel, the card, the marquee, the Now Playing layouts, `AudioRouteMonitor`, `PlaybackService`) pass a syntax check only and are **not compiled**.

## Known limits
* If Android refuses to route to the picked device the engine falls back to Android's own choice (as it does for any device id it cannot open) and the list still shows the pick ticked; the engine does not report which device it really got.
* The Output pick is not saved: after the app is closed, Android decides again.

## Round 10, second pass – the full-frame cover as one continuous background

The first pass of this round re-ordered the full-frame screen as if it were a separate screen (flat controls, a three-button foot). What was wanted was only the cover treatment, so that is what this pass does, and the full-frame look goes back to the framed look's controls.
* **`CoverBackdrop`** builds one background from the cover itself: the sharp cover as wide as the screen, up to the top edge (at most 1.25 × the width tall, cropped at the sides to get there); behind and below it the same cover **flipped upside down and blurred heavily** (shrunk in halves to 64 px and box-blurred in three passes, off the main thread), so it starts with the very colours the sharp cover ends with; the sharp cover's lower third dissolves into it along a smootherstep curve, so there is no edge; over the blurred part a wash of the cover's dominant colour, deepening towards the bottom (deeper when the cover is bright, so the white text stays readable). A very tall screen continues the mirroring. A song with no cover gets a plain wash of the tint.
* The controls are one `ControlsSection` used by both looks. The full-frame look draws them with the dark palette whatever the app theme says (the background is always dark).
* Removed: the hand-measured full-frame `Layout`, the flat transport buttons / seek bar, the three-button foot and the output caption.
* The box blur was compiled and run on its own (uniform colour stays uniform, a point spreads symmetrically, an edge gives a monotonic ramp); the Compose parts are **not compiled**.

---

# Round 11 – lyrics

## Added
* **Lyrics page**, opened by a new button left of the Output pill (the Queue button now sits right of it, so the row is *lyrics · output · queue*). Over a blurred copy of the cover (`CoverBackdrop(blurOnly = true)`, always dark like the full-frame look), with previous / play / next at the foot.
  * Synced lyrics: the current line is full size and bright, the others dim and a little smaller; it is kept a quarter of the way down; word-synced lines light up word by word, driven by a position that is moved on every frame between the service's updates; a tap on a line seeks to it; dragging pauses the following for 3.5 s; lines of the second singer of a TTML duet are right-aligned; a second text at the same moment (translation, transliteration) is shown under the line; a pause shows a small note.
  * Plain lyrics are plain scrolling text. With no lyrics the page says where they are looked for, and the button is dimmed.
* **Formats** (`lyrics/Lyrics.kt`, no Android classes, so it was compiled and run on its own): LRC (multiple leading times, header tags, `[offset:]`, `h:mm:ss`, translation merging), ELRC (`<mm:ss.xx>` and mid-line `[mm:ss.xx]` word tags, spaces kept), TTML (a small built-in XML reader; clock, offset and plain-seconds times; spans timed on the same clock as the `<p>` or from its start; `agent` voices; background vocals; line-only TTML), plain text. The first of these is chosen by what the text looks like, not only by its file name.
* **Where lyrics come from** (`lyrics/LyricsLoader.kt`): a file with the song's name in the song's folder — `.ttml`, `.elrc`, `.lrc`, `.txt` (also `Song.en.lrc`) — found through the folder access the person granted (the folder is asked from the provider, or worked out from a path-like document id); then the lyrics inside the file (`lyrics/EmbeddedLyrics.kt`: FLAC Vorbis comments, ID3v2.2–2.4 `USLT` / `SYLT` (ms) / `TXXX`, MP4 `©lyr` with `moov` at either end). Word sync beats line sync beats plain; a file next to the song beats one inside it when they are equal. Looked up each time the song changes (`PlayerViewModel.lyrics`).

## Checked
* The parsers and tag readers were compiled with kotlinc and run on LRC / ELRC / TTML samples (including Malayalam text, offsets, translations, Apple-style TTML with two singers, broken XML) and on real FLAC, MP3 (ID3v2.3 and 2.4, UTF-16 and UTF-8) and M4A files (made with PyAV and tagged with mutagen).
* The Compose and Android parts (the page, the loader, the Now Playing row) pass a syntax check only and are **not compiled**.

## Not done
* Ogg Vorbis / Opus tags, SYLT in MPEG frames, lyrics fetched from the internet (the app has no INTERNET permission).
* Sidecar files next to songs that come from the media library (not from a folder added in Resonix) are only found where Android still hands out the file path.

---

# Round 12 – a smooth, glowing lyrics fill; version inputs in the release workflow

## Changed
* **Word-synced lyrics (ELRC, TTML) no longer switch on word by word.** The line being sung is drawn dim, and on top of it the same line bright with a soft white halo, but only where the song has got to: every earlier word, and the sung part of the current word, running left to right at the speed the word is sung, with a feathered front edge (`GlowingWords`). It is done while drawing (a mask layer, then the bright text with `BlendMode.SrcIn`), from the play position, so there is no recomposition per frame; a word broken over two lines is followed character by character; between two words the front keeps moving over the space. The arithmetic (`lyrics/WordSweep.kt`) was compiled and run on its own.
* **A line synced only as a whole** glows softly while it is sung, easing in and out together with its brightness.
* **The position clock** the lyrics follow is now one running clock that a new report from the service only nudges (a fifth of the difference; a seek, a difference over 200 ms, is taken at once), instead of being reset by every report, which showed as small jerks.
* The lyrics rows no longer clip their children, so a glow is never cut off at the edge of its row.

## Added
* **Signed Release workflow with the version asked for where it is started.** *Actions → Signed Release → Run workflow* now has **Version name**, **Version code** (empty = worked out from the name, `0.2.1` → `201`), **Publish**, **Pre-release** and **Release notes**. It checks the four secrets and that the keystore opens with them, builds with `-PappVersionName` / `-PappVersionCode` (new, read in `app/build.gradle.kts`; a plain build is still `0.1.0` / `1`), verifies the signature *and* that the APK carries the version asked for, names the file `Resonix-<version name>.apk`, writes its SHA-256, and (if Publish is on) creates the release `v<version name>`. A pushed tag `v*` still works and takes the name from the tag.
* `.gitignore` now keeps `*.jks`, `*.keystore`, `*.p12` and `Resonix-secrets*` out of the repository.

## Checked
* The version step of the workflow was run in bash on ten inputs (good, with a leading `v`, with a suffix, empty code, bad name, bad code, from a tag, with spaces, leading zeros).
* The Compose drawing code is **not compiled** here.

---

# Round 13 – the in-app updater; one APK per processor

## Added
* **In-app updater** (`update/`). Before this the app could not update itself (and had no Internet permission).
  * `UpdateController` looks at `api.github.com/repos/aravindrejidev/Resonix/releases/latest` — when asked (Settings → About → Updates → *Check for updates*) and by itself at most once a day when the app opens (*Check automatically*, on by default, switch in the same place). The request carries only the app's name and version. A newer release (its tag compared with the installed version name; `1.10.0` > `1.9.0`, a release > its own pre-release) opens `UpdateDialog`: what is new, *Update* / *Later* / *Skip this version*.
  * *Update* downloads the APK that suits the phone (`UpdateLogic.pickAsset`: the phone's `SUPPORTED_ABIS` in its own order, then `-universal.apk`, then a lone APK of any name) to the cache with a progress bar and *Cancel* / *Hide*; checks its SHA-256 against the release's `.sha256` file; checks that it is Resonix, that its version code is higher and that it is signed with the same key as the installed app (so a debug build gets a clear message instead of Android's blank refusal); then *Install* hands it to Android's installer through a `FileProvider` (`${applicationId}.updates`, only `cache/updates/`). The first time Android asks to allow Resonix to install apps; the window says so.
  * New permissions: `INTERNET`, `REQUEST_INSTALL_PACKAGES`. README's privacy text and permissions table say so.
  * The release JSON reader, the version comparison, the choice of APK, the checksum parsing and the downloader (redirects as GitHub does them, progress, cancel, a short download, the `.part` file, SHA-256, https only) are plain Kotlin and were compiled and run against a local server that serves a release, a redirect, a 3 MB file and its checksum.
* **One signed APK per processor.** With `-PappAbiSplits=true` (the release workflow sets it) Gradle's ABI splits make `arm64-v8a`, `armeabi-v7a` and `x86_64` APKs and a universal one; `cmake.abiFilters` takes over the job of `ndk.abiFilters` (the two cannot both be set with splits). Ordinary builds are unchanged: one APK. The workflow names them `Resonix-<version>-<abi>.apk`, writes a `.sha256` for each, fails if one is missing, verifies every APK's signature and version, and puts a "Which file?" table in the release text.

## Checked
* The packaging step of the workflow was run in bash on four fake APKs, and with one missing.
* The Compose / Android parts (`UpdateController`, `UpdateDialog`, the Settings rows, the Gradle splits) are **not compiled**.

## Known limits
* Updating needs the release to follow the file naming above; releases made by hand with other names fall back to the universal or a lone APK, or to *Open page*.
* Only the latest non-pre-release is offered. There is no resume of a half download (it starts again).

---

# Round 14 – a better lyrics page: singers on two sides, a smoother glowing fill

(This round also contains the files of the Round 12 glow, `lyrics/WordSweep.kt` and `ui/components/GlowingWords.kt`, which had not reached the repository: the page was still switching words on one by one.)

## Changed
* **Singer labels are not shown any more, and they place the lines.** An LRC line written `v1:text` or `V2：text` has its label taken off (also when it is the first word of an ELRC line). `v1` is the first singer and is on the left, `v2` the second and is on the right, `v3` the first again, and so on; a line with no label is the first singer's; if the labels name only one singer there is no duet and everything stays on the left. In a duet each side also keeps a margin on the other side, so the two voices read as two columns. TTML already did this through its `agent`s.
* **Background vocals** written in brackets, `(ooh)`, are set smaller.
* **The lines fade out at the top and bottom edge** of the page instead of being cut off, and the wash over the blurred cover is a little lighter so the cover's colours show.
* **The fill of word-synced lyrics is redrawn** (`GlowingWords`). The line is drawn dim; over it the same line is drawn bright through a **vertical soft mask**, a ramp of about 32 dp whose edge glides from left to right through each word at the speed the word is sung, from the first letter to the last, across the spaces, and from one wrapped line to the next. A faint white glow stays on what has been sung; a stronger halo travels with the edge, trails off behind it and dies away when the line is done. The edge itself is smoothed (it follows the singing a few tens of milliseconds behind, so a change of speed from one word to the next never shows as a step, and it never runs backwards by a little), and the play position it follows is one running clock that each new report only nudges. Each visual line is drawn on its own, so a glow is cut off by nothing and never lights the line above or below.
* **A line synced only as a whole** (plain LRC) glows softly while it is sung.

## Checked
* The label handling was compiled and run on the lines of the reported file (every line `v1:`), on a real duet, on ELRC with the label as its own word and as part of the first one, on translations with labels, and on text that only looks like a label (`very nice`, `v:no number`, `v1 means one`).
* The arithmetic of the fill (`WordSweep.coordinate`) was run on word times with and without gaps: it moves without jumps. The drawing code is **not compiled** here.


---

# Round 15 – EQ reset and lock, friendlier parametric EQ, more sort orders, folders that keep themselves up to date, removing folders

## Added
* **Reset** for the graphic equalizer (all ten bands to 0 dB, preset "Flat"; it does not switch the equalizer on).
* **Band lock**, next to the Graphic / Parametric switch. While locked, a clear pane lies over the bands, graph, presets and buttons of both equalizers, so touches change nothing and the page still scrolls. The setting is kept. The on/off switch is not locked.
* **Parametric EQ, easier to use:** numbered dots on a taller graph with more frequency lines and a gain scale; the selected band's values in the corner of the graph; a tap on a dot only selects it; dragging moves it from where it was (no jump) on a scale that stays put; the band row follows the selection and dims switched-off bands; a line saying what each filter type does; "Width (Q)" / "Sharpness (Q)" with a hint; **−** / **+** can be held to keep stepping.
* **Sort window** (⋮ → Sort songs) with 12 orders: track #, disc and track #, title, file name, path, artist, album, year, year / album, date added to library, date added / modified, length; ascending or descending. The play queue uses the same code (`ui/SongSort.kt`), so it always matches the list. Numbers in names are compared by value (2 before 10).
* **Remove a folder:** the bin on its row in Settings → Library, or ⋮ → Remove this folder on Home; it asks first. No file is deleted.
* **Folders are checked whenever the app comes to the front.** The files are only listed (names, sizes, dates) and compared with the library; if something differs, only the new or changed files are read, and a message says what changed. Nothing changed: no banner, no message.

## Changed
* **Rescans are incremental**: a file with the same size and date is not opened again. New songs are written to the database in batches of up to 100 instead of one by one.
* A folder (or subfolder) that cannot be listed no longer deletes its songs from the library.
* **Database version 5** (`trackNumber`, `discNumber`, `fileName`, `filePath`, `addedToLibrarySec`, `fileSize`), with a migration; playlists and songs are kept. The first start after the update reads every file once (scanner version 3) to fill these in.
* The native tag prober also reads the track and disc number.
* "Queue" is gone from the Now Playing ⋮ menu; the Queue button stays.

## Version
* 1.0.1: the README no longer says beta, and builds made without a version (debug, local) call themselves 1.0.1.

## Not included
* Sorting by rating, play count, time last played and shuffle order: Resonix does not record ratings or plays yet.

## Checked
* `SongSort.kt` and `FolderScanner.kt` were compiled with Kotlin 2.4.20 and run: the sort orders on sample songs, the scanner on a simulated folder (new, removed, changed, renamed, unreadable, unlistable, emptied, removed-folder cases). Android classes were stand-ins.
* The migration SQL was run on a SQLite copy of the old table. `AudioDecoder.cpp` passes a syntax check against the bundled FFmpeg headers.
* The Compose screens, the view model, `MainActivity` and `TrackProber.cpp` are **not compiled**.
