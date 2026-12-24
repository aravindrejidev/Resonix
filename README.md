<div align="center">

<br/>

<img src="docs/logo.png" alt="Resonix logo" width="160" />

# Resonix

### Bit-Perfect Music Player for Android

<p>
  <strong>Your music, exactly as it was recorded.</strong><br/>
  <em>A native C++ audio engine with FFmpeg decoding, 64-bit processing, exclusive-mode output and USB DAC bit-perfect playback, wrapped in a soft neumorphic interface.</em>
</p>

<br/>

<p align="center">
  <img alt="Status" src="https://img.shields.io/badge/STATUS-BETA-ff5a64?style=for-the-badge&labelColor=22252c" />
  <img alt="Version" src="https://img.shields.io/badge/VERSION-0.1.0-ffb547?style=for-the-badge&labelColor=22252c" />
  <a href="https://github.com/aravindrejidev/Resonix/stargazers"><img alt="Stars" src="https://img.shields.io/github/stars/aravindrejidev/Resonix?style=for-the-badge&label=STARS&labelColor=22252c&color=ffb74d&logo=github&logoColor=ffb74d" /></a>
  <a href="https://github.com/aravindrejidev/Resonix/blob/main/LICENSE"><img alt="License" src="https://img.shields.io/badge/LICENSE-GPL--3.0-cfd3da?style=for-the-badge&labelColor=22252c" /></a>
  <a href="https://github.com/aravindrejidev/Resonix/commits"><img alt="Last commit" src="https://img.shields.io/github/last-commit/aravindrejidev/Resonix?style=for-the-badge&label=LAST%20COMMIT&labelColor=22252c&color=4da3ff" /></a>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/PLATFORM-ANDROID_8.0%2B-3ddc84?style=for-the-badge&labelColor=22252c&logo=android&logoColor=3ddc84" />
  <img alt="Kotlin" src="https://img.shields.io/badge/BUILT_WITH-KOTLIN-7f52ff?style=for-the-badge&labelColor=22252c&logo=kotlin&logoColor=7f52ff" />
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-JETPACK_COMPOSE-4285f4?style=for-the-badge&labelColor=22252c&logo=jetpackcompose&logoColor=4285f4" />
  <img alt="C++17 engine" src="https://img.shields.io/badge/ENGINE-NATIVE_C%2B%2B17-00e5ff?style=for-the-badge&labelColor=22252c&logo=cplusplus&logoColor=00e5ff" />
  <img alt="FFmpeg" src="https://img.shields.io/badge/DECODER-FFMPEG-39ff88?style=for-the-badge&labelColor=22252c&logo=ffmpeg&logoColor=39ff88" />
  <img alt="Oboe" src="https://img.shields.io/badge/OUTPUT-OBOE_%C2%B7_AAUDIO-a78bfa?style=for-the-badge&labelColor=22252c" />
</p>
<br/>

[**Features**](#features) · [**Signal Path**](#signal-path) · [**Download**](#download) · [**Settings**](#settings) · [**Build**](#build) · [**Architecture**](#architecture) · [**Roadmap**](#roadmap) · [**Contributing**](#contributing) · [**Disclaimer**](#disclaimer)

<br/>

</div>

> [!NOTE]
> Resonix is in **beta (v0.1.0)**. The playback engine, output planning, equalizer (graphic and parametric) and sound-shaping tools are all working. What "bit-perfect" can mean depends on your phone and where the sound goes; see the [Disclaimer](#disclaimer).

---

<a id="about"></a>
## 🌟 About the Project

**Resonix** is a native Android music player for people who care about what happens between the file and the speaker. It does not hand your music to the system player. It decodes every file with FFmpeg, keeps the signal in 64-bit floating point, does the final rounding to 16 / 24 / 32 bit itself (with proper dither), and sends the result to the hardware through Oboe, using AAudio in exclusive mode where the device allows it. Plug in a USB DAC on Android 14 or newer and Resonix asks the system for a strict bit-perfect path.

When you change nothing (no gain, bass, width or balance), the sound chain is an exact pass-through: a 16-bit file played to a 16-bit stream comes out bit-for-bit identical. The developer's host-side engine tests check this (see [`CHANGES.md`](CHANGES.md)).

No accounts. No ads. No telemetry. The only thing Resonix ever asks the Internet for is whether a newer version has been released on GitHub (the in-app updater, which you can switch off). Your music is read from the folders you choose and stays on your phone.

<div align="center">
  <img src="docs/banner.svg" alt="Resonix banner" width="100%" />
</div>

<!--
  SCREENSHOTS: add your images to docs/screenshots/ and remove this comment markup
  to show the gallery. Suggested shots: Home, Now Playing (full-frame), Now Playing
  (framed), Tools, Settings > Audio engine, Search.

<br/>

<div align="center">
  <table>
    <tr>
      <td width="33%" align="center"><img src="docs/screenshots/home.png" alt="Home" width="100%" /><br /><sub><b>Home</b></sub></td>
      <td width="33%" align="center"><img src="docs/screenshots/now-playing.png" alt="Now Playing" width="100%" /><br /><sub><b>Now Playing</b></sub></td>
      <td width="33%" align="center"><img src="docs/screenshots/tools.png" alt="Tools" width="100%" /><br /><sub><b>Tools</b></sub></td>
    </tr>
    <tr>
      <td width="33%" align="center"><img src="docs/screenshots/audio-engine.png" alt="Audio engine settings" width="100%" /><br /><sub><b>Audio engine</b></sub></td>
      <td width="33%" align="center"><img src="docs/screenshots/search.png" alt="Search" width="100%" /><br /><sub><b>Search</b></sub></td>
      <td width="33%" align="center"><img src="docs/screenshots/themes.png" alt="Themes and accents" width="100%" /><br /><sub><b>Themes &amp; accents</b></sub></td>
    </tr>
  </table>
</div>
-->

---

<a id="features"></a>
## ✨ Features

<div align="center">

<table>
  <tr>
    <td width="50%" valign="top">

#### Audio Engine
- **FFmpeg decoding** — a native FFmpeg build (LGPL, `n9.0.1`) reads FLAC, ALAC, WAV, AIFF, APE, WavPack, TTA, MP3, AAC, Opus, Vorbis, WMA, AC3, DTS and more, including 24-bit files.
- **64-bit signal path** — decoder output, ring buffer and DSP all run in double precision. The signal is rounded once, at the very end.
- **Neutral means untouched** — with every control at its neutral value the chain is an exact pass-through, and the limiter stays out of the way.
- **Lock-free by design** — a single-producer / single-consumer ring buffer and atomic parameters. No locks and no allocations on the audio thread.
- **Sample-accurate seeking** — the decoder drops audio up to the exact target. The position you see is the audio you *hear*, not what the decoder has read ahead.
- **Adaptive buffer** — grows by one burst each time the device underruns.
- **Safe fallbacks** — AAudio ⇄ OpenSL ES, DAC refused → default device, 24-bit refused → float, and an `AudioTrack` driver if native output cannot open at all.

#### Output & Devices
- **Output API** — Auto, AAudio or OpenSL ES. If one cannot open, the other is used.
- **Exclusive mode** — asks for sole access to the stream, which skips Android's mixer and its effects *when the device grants it*. Many outputs do not; Resonix checks what it really got (see *When Android would resample* below).
- **Direct USB output (experimental, off by default)** — Resonix talks USB Audio Class to the DAC itself over the USB device Android hands out and plays to it without Android's audio stack at all: no AudioFlinger, no mixer, no Android resampler, no effects. See *Direct USB output* below.
- **Gapless playback** — the next song is opened while the current one plays, and playback runs straight from the last sample of one into the first of the next, sample for sample. ReplayGain changes on exactly that sample. It applies whenever both songs come out as the same stream (same output rate and channel count; with the USB bit-perfect mixer also the same bit depth); otherwise the stream has to be reopened and there is a short gap, as in any player. Switch it off in Settings.
- **Bit-perfect sample rates** — each song plays at its own rate, or the nearest rate the output accepts. Switch it off and everything goes out at the device's own rate, so the stream never reopens between songs.
- **USB DAC bit-perfect (Android 14+)** — picks the best format the DAC offers and asks the system for a strict stream: no conversion, no resampling, no effects.
- **Output awareness** — knows whether sound goes to a USB DAC, AUX, Bluetooth, HDMI or the speaker. Plugging a DAC in or out re-plans the song and carries on from the same position.
- **Output button** — the pill under the transport on Now Playing, in both looks. It lists the outputs that are connected right now (phone speaker, AUX, USB DAC, Bluetooth, HDMI) and sends the song to the one you tap: Resonix asks Android for that device when it opens the stream, so the song moves on the spot. The pick lasts until an output is plugged in or taken out, then Android decides again (if Android refuses a device, the engine falls back to Android's own choice). With Direct USB on, the DAC is the first row, and picking another output steps Direct USB aside until you pick the DAC again.
- **Audio pipeline** — the button under that list opens a scrollable card with the route of the song that is playing, top to bottom: file, decoder, sample-rate conversion, buffer, equalizer, bass shelf, stereo width, gain and balance, limiter, final rounding, output stream and device — with the real values for this song, and whether each optional stage is acting on the samples or out of the way.
- **Output format** — Auto (32-bit float), Float, 32, 24 or 16 bit. The engine does the final rounding itself.
- **TPDF dither** — Off, Auto or Always. *Auto* adds it only when the signal was changed or has to be rounded down.
- **Resampler quality** — Standard, High or Maximum.

    </td>
    <td width="50%" valign="top">

#### Volume & Sound Shaping
- **Direct Volume Control** — the engine sets the loudness in 64-bit precision with dither. It folds Android's current volume into its own level (so switching it on never changes the loudness), can park the system volume at maximum while music plays, and puts it back at equal loudness afterwards, even after a crash. The hardware volume keys control the engine level.
- **ReplayGain** — Off, Track or Album. Opus R128 tags are understood too.
- **Peak limiter** — ceiling at about −0.18 dBFS, 5 ms attack, 100 ms release, one shared gain for all channels so the stereo image never shifts. No lookahead, so no added latency.
- **Preamp** ±12 dB · **Bass boost** (low shelf, up to +10 dB below about 120 Hz) · **Stereo width** (mono to twice as wide) · **Balance** (left ↔ right).
- **Click-free** — gain and balance changes glide in over about 10 ms.
- **Sleep timer** — 15, 30, 45, 60 or 90 minutes. It lives in the playback service, so it keeps running when the app is closed.
- **Equalizer** — a 10-band **graphic** EQ (31 Hz to 16 kHz, ±12 dB, 9 presets) and a **parametric** EQ with up to 16 bands (Peak, Low / High shelf, Low / High pass, Notch; 20 Hz to 20 kHz, ±24 dB, Q 0.1 to 20) with a live response graph and AutoEQ / Equalizer APO paste and copy. One of the two is active at a time. It runs in 64-bit in front of the rest of the chain, turns itself down for headroom so boosting cannot clip, and is skipped completely when flat. Both have a Reset, and a lock that keeps stray touches from changing the bands.

#### Playback
- **Lyrics** — the quote button on Now Playing (left of the Output pill; the Queue button is on its right) opens the lyrics over a blurred copy of the song's own cover, with previous / play / next at the foot.
  - *Synced lyrics* follow the song: the line being sung is big and bright and kept in view, the others dim and fading out at the top and bottom of the page; a tap on a line plays from there; scrolling by hand pauses the following for a few seconds.
  - *Duets:* when two singers are marked, the first one's lines are on the left and the second one's on the right, like a lyrics viewer. LRC files mark them with `v1:` / `v2:` in front of the line (the label itself is never shown), TTML with its `agent`s. Background vocals written in brackets, `(ooh)`, are set smaller.
  - *Word-synced lyrics* (ELRC, TTML) are filled in smoothly as each word is sung: a vertical soft-edged mask glides through the word from left to right at the speed it is sung, a faint white glow stays on what has been sung, and a stronger halo travels with the edge and dies away when the line is done — it never switches on word by word. A line synced only as a whole glows softly while it is sung.
  - *Formats:* **LRC** (several times per line, `[offset:]`, and the same moment given twice becomes original + translation), **ELRC** (word times as `<mm:ss.xx>`, or `[mm:ss.xx]` inside the line), **TTML** (line and word timing, two singers, background vocals — the format of Apple Music's lyrics) and plain text.
  - *Where they come from:* a file with the song's name next to it (`Song.ttml`, `Song.elrc`, `Song.lrc`, `Song.txt`, also `Song.en.lrc`) in the folders you added, then the song's own tags (FLAC `LYRICS` / `UNSYNCEDLYRICS` / `SYNCEDLYRICS`, MP3 `USLT` / `SYLT` / `TXXX`, M4A `©lyr`). If both exist, the one that knows most about timing wins. Resonix never fetches lyrics from the Internet.
- **Queue** — Play, Shuffle, Next / Previous and automatic advance; unreadable files are skipped. Open **Queue** from the button at the bottom right of Now Playing to see everything in play order (the song playing highlighted, played ones dimmed): tap a song to jump to it, the cross takes it out, drag the grip at the end of a row to move it, and the bin clears everything after the current song.
- **Song actions** — press and hold any song (Home, Search, a playlist, the queue) for **Play next**, **Add to queue** and **Add to playlist** (an existing one, or a new one made on the spot).
- **Playlists** — the playlist icon on Home (or the menu) opens them. Create, rename and delete playlists, add songs from anywhere, remove single songs, drag songs into another order, and Play or Shuffle one. A playlist can hold the same song twice, keeps its place when a folder is rescanned (songs are referred to by their file, not by library rows), and a song whose file has gone is simply hidden until it returns. Playlists live in the app's database and are not part of Android's backup, because they point at folders this phone has been given access to.
- **Media session & notification** — Previous, Play / Pause and Next on the lock screen, in the notification and on headset or Bluetooth buttons.
- **Audio focus** with ducking, and an automatic pause when headphones are unplugged.
- **Background playback** — a foreground media service with a wake lock keeps music going with the screen off.

#### Library
- **Folder scanner** — pick your music folders with Android's system picker (no broad storage permission needed). Sub-folders are included, hidden folders are skipped.
- **Device library scan** — optionally also find songs indexed by Android's MediaStore.
- **Metadata** — tags are read natively through FFmpeg, with Android's own retriever filling any gaps. Embedded cover art is loaded down-sampled and cached.
- **Quality badges** — format, bit depth and sample rate in the lists, plus a *Hi-Res Lossless* / *Lossless* label on Now Playing.
- **Browse & find** — folder by folder, sort by track, disc, title, file name, path, artist, album, year, date added or length (ascending or descending), search, and add, rescan or remove folders. Folders are checked for added, removed and changed files whenever the app comes to the front. Resonix remembers the last folder you opened.

#### Interface
- **Neumorphic design** — raised plates, pressed-in tracks, knobs and sliders, drawn with custom components.
- **Theme** — Light, Dark or follow the system, with five accent colours: Crimson, Kiwi, Ocean, Violet and Amber.
- **Now Playing** — two looks with the same controls in the same order (title, artist, format chips, seek bar, volume, transport, then *lyrics · output · queue*): the cover on a raised plate, or full-frame, where the cover itself is the background. Full-frame draws the sharp cover as wide as the screen up to the top edge, and under it the same cover flipped upside down and heavily blurred, dissolving into a wash of its dominant colour, so there is no edge anywhere (it needs a screen at least 600 dp tall; shorter ones use the plate). Drag the cover down to close. A title or artist too long for the screen slides sideways (it rests two seconds, moves at a steady pace, and rests again) instead of wrapping.
- **In-app updates** — Settings → About → *Updates*. Resonix looks on GitHub for a newer release (when you ask, and by itself once a day if you leave *Check automatically* on), shows what is new, and with one tap downloads the APK for your phone's processor, checks it and opens Android's installer. See [In-app updates](#in-app-updates).
- **Mini player**, a floating navigation bar (Home · Tools · Settings), optional haptic ticks and edge-to-edge layout.

    </td>
  </tr>
</table>

</div>

---

<a id="signal-path"></a>
## 🎛️ How the Signal Path Works

Every sample takes the same route from the file to the hardware (for the song that is playing, **Now Playing → Output → Audio pipeline** shows it with its real values):

```mermaid
flowchart LR
    A["🎵 File<br/>FLAC · ALAC · MP3 · Opus …"] --> B["FFmpeg decoder<br/>decode thread"]
    B -->|"optional sample-rate<br/>conversion"| C[("Lock-free ring buffer<br/>64-bit float")]
    C --> D["DSP chain<br/>audio thread"]
    D --> E["Quantizer<br/>float · 32 · 24 · 16 bit<br/>+ TPDF dither"]
    E --> F["Oboe<br/>AAudio / OpenSL ES"]
    F --> G["🔊 Speaker · AUX · Bluetooth<br/>HDMI · USB DAC"]
```

Inside the DSP chain, in this order:

```mermaid
flowchart LR
    I(["in"]) --> E["Equalizer<br/>graphic or parametric"]
    E --> B["Bass shelf<br/>0 to +10 dB @ 120 Hz"]
    B --> W["Stereo width<br/>mid / side"]
    W --> G["Gain × balance<br/>volume · ReplayGain · preamp"]
    G --> L["Peak limiter<br/>ceiling ≈ −0.18 dBFS"]
    L --> C["Hard clamp<br/>±1.0"]
    C --> O(["out"])
```

| Stage | What it does |
|---|---|
| **Decoder** | FFmpeg turns any supported file into interleaved 64-bit PCM. If the output rate differs from the file's, libswresample converts it at the chosen quality. |
| **Ring buffer** | Holds about 2 seconds of 192 kHz stereo. The decode thread writes, the audio callback reads, and neither ever waits for the other. |
| **Equalizer** | Up to 32 biquads in 64-bit (the graphic bands first, then the parametric ones), one set of filter memories per channel. Settings glide in over about 10 ms, and the stage is turned down by the peak of its own response so a boost cannot clip. Skipped entirely when off or flat. |
| **Bass shelf** | A low shelf built from the standard RBJ biquad formulas, at 120 Hz with up to +10 dB. Skipped when off. |
| **Stereo width** | Mid / side scaling for stereo audio: 0 is mono, 1 is the original image, 2 is twice as wide. |
| **Gain × balance** | Direct volume, ReplayGain and preamp multiplied into one smoothed gain (up to +12 dB), plus left / right balance for stereo. |
| **Peak limiter** | Only active when the chain *can* raise the level (gain above unity, bass boost, wider image). Default playback is never touched. |
| **Quantizer** | Rounds to the output format. 16 and 24 bit use TPDF dither of ±1 LSB, and *Auto* skips it when the signal is already on the output's grid. |

> [!TIP]
> The DSP chain handles up to 8 channels. Stereo width and balance apply to stereo audio; other layouts get the equalizer, gain, bass and limiter stages.

### Direct USB output

The only way to be certain nothing between Resonix and the DAC touches the samples is to leave Android's audio stack out of it. With **Settings → Audio → Direct USB output** on and a USB DAC plugged in, Resonix asks for Android's permission to use the DAC, takes it over (Android's own USB audio driver lets go of it), selects the sample rate on the DAC's clock and the alt setting that holds the song's bit depth, and streams isochronous USB packets itself.

- **What it speaks:** USB Audio Class 1 and 2, plain PCM at 16 / 24 (in 3 or 4 bytes) / 32 bits, any number of channels the DAC offers. Asynchronous DACs are followed through their feedback endpoint (the DAC runs its own clock and tells the host how fast), adaptive and synchronous ones at the exact nominal rate. A mono song goes to both channels of a stereo DAC.
- **The format follows the song.** The sample rate is set exactly; the smallest sample size that still holds the song's bit depth is chosen (a 16-bit file goes out as 16 bits, a 24-bit file as 24). A rate the DAC does not have is converted once, by Resonix's resampler, to the nearest one it has. Gapless playback keeps running through it; the DAC stays set up while songs of the same format follow each other.
- **Volume.** Android's volume cannot reach a device it is not involved with, so the volume is Resonix's own (Direct volume control; the hardware keys work). If the DAC has a volume control of its own (a USB Audio Feature Unit) Resonix uses it: the DAC attenuates and the samples stay untouched, so no bits are thrown away. Where the DAC's range does not go low enough, the rest is done in software; where the DAC has none, or **Use the DAC's own volume control** is off, the volume is done in software, which costs bits like any digital volume. Whatever level the DAC was at is put back when Resonix lets go of it.
- **Costs and limits.** While it is on the DAC is Resonix's alone: other apps cannot use it, and unplugging it mid-song moves playback back to Android's audio. DACs that take their feedback from a capture stream ("implicit feedback"), DSD and hardware volume controls are not supported. Some DACs also have a microphone input; Android then wants its microphone permission for them, which is a system rule, not something Resonix uses.
- **If anything is not right** (the DAC refuses the setting, a rate or channel layout it lacks) that song simply plays through Android's audio as usual, and the Signal card says which output it really used. **Settings → Audio → Copy USB report** copies a plain-text report (what the DAC says about itself — alt settings, rates, endpoints, volume control — what Resonix did step by step, and the last log lines) to paste into a message; no computer or adb needed.

It is experimental: it was written against the USB specification and tested with a simulated DAC, and USB DACs differ in the details. Please report a DAC that misbehaves, with its name and what the Signal card says.

### When Android would resample

On a normal (shared) stream Android's mixer runs at one fixed rate, often 48 kHz, and quietly resamples anything else, with a resampler you cannot see or choose. Resonix does not leave that to chance:

- The stream is opened without Oboe's own rate conversion, so a stream that did not get the requested rate is noticed.
- **Android 14+** tells the engine the real rate of the device (`getHardwareSampleRate`). If it differs, the song is decoded for that rate instead, by Resonix's resampler at your quality setting, and the Signal card says so, for example `Resonix resampled 96 kHz → 48 kHz`. When the device confirms the rate, the card says `device 96 kHz`.
- **Older Android** cannot say. For the phone's own speaker and headphone jack the mixer rate is known in advance and the same conversion is applied. On other outputs (USB, Bluetooth, HDMI) nothing is assumed and nothing is claimed.
- What was learned is remembered for that output, so later songs go straight to the right rate without reopening the stream.
- Never touched: the USB bit-perfect mixer, and exclusive (MMAP) streams the device really grants. Those are not resampled by Android.

Where the device cannot take a song's rate at all (a 192 kHz file on a 96 kHz DAC), converting is unavoidable; the point is that it happens once, in a resampler you can see and set to Maximum.

### Picking the output sample rate

With **Bit-perfect output** on, the engine keeps the file's rate whenever the output accepts it. Otherwise it picks the nearest rate in the same family (44.1 → 88.2 / 176.4, 48 → 96 / 192), because whole-number ratios resample most cleanly, and as a last resort the closest rate above.

| File | Output accepts | Resonix plays at |
|---|---|---|
| 44.1 kHz | 44.1 kHz and others | **44.1 kHz** (unchanged) |
| 44.1 kHz | 48 / 88.2 / 176.4 kHz | **88.2 kHz** (same family) |
| 44.1 kHz | 48 / 96 / 192 kHz only | **48 kHz** (closest above) |
| 96 kHz | 44.1 / 48 kHz only | **48 kHz** (best the device offers) |

### Resampler quality

Used only when a sample-rate change is actually needed. Passband error at 20 kHz, as measured by the developer's own host-side tests (see [`CHANGES.md`](CHANGES.md)):

| Quality | 20 kHz passband error |
|---|---|
| Standard | 0.50 dB |
| **High** (default) | 0.006 dB |
| Maximum | 0.000 dB |

### Direct volume control curve

The engine's gain is the slider level squared, so the lower half of the slider has useful resolution:

```mermaid
xychart-beta
    title "Direct volume control: slider level to gain"
    x-axis "Slider level (%)" ["10", "20", "30", "40", "50", "60", "70", "80", "90", "100"]
    y-axis "Gain (dB)" -40 --> 0
    line [-40.0, -28.0, -20.9, -15.9, -12.0, -8.9, -6.2, -3.9, -1.8, 0.0]
```

---

<a id="download"></a>
## 📥 Download & Installation

<div align="center">

<a href="https://github.com/aravindrejidev/Resonix/releases/latest" target="_blank" rel="noopener noreferrer"><img src="https://cdn.jsdelivr.net/gh/JMcrafter26/badges@main/src/assets/supported/android/cozy.svg" alt="Download for Android" height="55"/></a>
<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/aravindrejidev/Resonix" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Obtainium-Auto_Updates-purple?style=for-the-badge&logo=android" height="40" alt="Add to Obtainium"/></a>

Grab the APK for your phone from the [Releases](https://github.com/aravindrejidev/Resonix/releases) page. Android 8.0 (API 26) or newer is required.

</div>

**Which file?** Every release has one APK for each kind of processor, and a universal one:

| File | For |
|---|---|
| `Resonix-<version>-arm64-v8a.apk` | Almost every modern phone and tablet. **Try this one first.** |
| `Resonix-<version>-armeabi-v7a.apk` | Older 32-bit ARM devices |
| `Resonix-<version>-x86_64.apk` | Emulators and Intel / AMD Android devices |
| `Resonix-<version>-universal.apk` | Any of them in one file, about three times the size |

Each file has a `.sha256` next to it. They differ only in which native libraries they carry; the app is the same. If you are not sure which processor your phone has, take the universal one.

**Other ways to get a build**

- **Already installed?** Open **Settings → About → Check for updates**. Resonix finds the right file for your phone by itself.
- **Obtainium:** use the badge above. Because a release has several APKs, set Obtainium's *Filter APKs by regular expression* to `arm64-v8a` (or `armeabi-v7a`) so it always picks yours.
- **GitHub Actions:** open **Actions → Manual Build → Run workflow**. When it finishes, download the `resonix-debug-apk` artifact. (A debug build is signed with a different key than a release, so a release cannot update over it, or the other way round: uninstall first.)
- **From source:** see [Build from Source](#build).

### Installing

1. Enable **Install unknown apps** for the app you use to open the APK (browser or file manager).
2. Open the downloaded APK and confirm the installation.
3. Or, from a computer with USB debugging on:
   ```bash
   adb install -r Resonix-<version>-arm64-v8a.apk
   ```

### In-app updates

Resonix can update itself from the GitHub releases of this repository, so after the first install you never need to come back to this page.

- **Check for updates** (Settings → About → Updates) asks GitHub for the latest release and compares its tag (`v0.2.0`) with the installed version. **Check automatically** does the same at most once a day when the app opens; switch it off there if you prefer. Only the latest non-pre-release is offered.
- A newer version opens a window with what is new and **Update** / **Later** / **Skip this version**. A skipped version is not offered by the automatic check again (a manual check still shows it).
- **Update** downloads the APK for your phone's processor with a progress bar (you can cancel or hide it), then checks it before anything is installed: its SHA-256 against the release's `.sha256` file, that it is Resonix, that its version code is higher, and that it is signed with the same key as the installed app. If the key differs (a debug build against a release one), you are told why instead of getting Android's silent refusal.
- **Install** opens Android's own installer and you confirm there. The first time, Android asks you to allow Resonix to install apps (*Allow from this source*); the window tells you when it is waiting for that.
- Only two kinds of request ever leave the app: one to `api.github.com` for the latest release, and the download of the APK you asked for. Nothing about you, your phone or your music is sent. This is the reason for the `INTERNET` and `REQUEST_INSTALL_PACKAGES` permissions below.

### Getting Started

1. Open Resonix and allow access to your audio when asked (and notifications on Android 13+, so playback controls can show).
2. On **Home**, tap **Add music folder** and pick the folder your music lives in. You can also choose **Scan device library** to include songs Android has indexed.
3. Tap a song, or use **Play** / **Shuffle** on a folder.
4. Open the mini player for **Now Playing**. Drag the cover down to close it, use the ⋮ menu for full-frame artwork, keep-screen-on and sound tools, and the row at the bottom for **lyrics**, the **output** (speaker, AUX, DAC … and the audio pipeline) and the **queue**.
5. Open **Tools** to shape the sound, and **Settings → Audio engine** to tune the output.

> [!TIP]
> **Listening through a USB DAC?** Use Android 14 or newer, keep **Settings → Audio engine → USB DAC bit-perfect** on, and check the *Connected output* card. While the bit-perfect path is engaged, volume comes from Direct volume control, which Resonix switches on for you.

### Permissions

Resonix asks only for what it needs. The Internet permission is for the in-app updater alone: one request to GitHub's `releases/latest` (and, when you tap Update, the download of the APK) — nothing about you, your phone or your music is sent.

| Permission | Why |
|---|---|
| `READ_MEDIA_AUDIO` (Android 13+) / `READ_EXTERNAL_STORAGE` (up to Android 12L) | Scan the device library. Folders you pick with the system picker need no storage permission. |
| `POST_NOTIFICATIONS` (Android 13+) | Show the playback notification and its controls. |
| `FOREGROUND_SERVICE` · `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keep playing in the background. |
| `WAKE_LOCK` | Keep the CPU awake while music plays with the screen off. |
| `MODIFY_AUDIO_SETTINGS` | Bit-perfect USB mixer (Android 14+) and volume handling. |
| `INTERNET` | The in-app updater (Settings → About → Updates): asks GitHub for the latest release and downloads its APK when you tap Update. Nothing else uses the network. |
| `REQUEST_INSTALL_PACKAGES` | Lets Resonix hand a downloaded update to Android's installer (you confirm there). Android asks you once to allow it. |

<details>
<summary><b>Recognised audio file types</b></summary>

<br/>

The library scanner accepts anything Android reports as audio, plus these extensions that FFmpeg plays but the system often does not label as audio:

`mp3` `mp2` `flac` `wav` `wave` `aif` `aiff` `aifc` `m4a` `m4b` `aac` `ogg` `oga` `opus` `wma` `alac` `ape` `wv` `tta` `dsf` `dff` `mka` `mpc` `caf` `ac3` `dts` `amr`

Whether a particular file plays depends on the bundled FFmpeg build.

</details>

---

<a id="settings"></a>
## ⚙️ Settings & Tools

Settings are grouped into pages, and every row on the main list shows what is currently chosen. Changes reach the audio engine immediately.

<details>
<summary><b>Full settings reference</b></summary>

<br/>

| Page | Option | Default |
|---|---|---|
| **Appearance** | Theme: System / Light / Dark | System |
| | Accent colour: Crimson / Kiwi / Ocean / Violet / Amber | Crimson |
| | Haptic feedback | On |
| **Player** | Full-frame artwork | On |
| | Keep screen on while the player is open | On |
| | Notification controls (opens system settings if blocked) | n/a |
| **Library** | Music folders: add, rescan and remove | n/a |
| | Scan device library | n/a |
| | Quality badges in song lists | On |
| | Album art in song lists | On |
| **Audio engine** | Connected output (read-only: USB DAC / AUX / Bluetooth / HDMI / Speaker) | n/a |
| | Output: Auto / AAudio / OpenSL ES | Auto |
| | Exclusive mode | On |
| | Bit-perfect output | On |
| | USB DAC bit-perfect (Android 14+) | On |
| | Gapless playback | On |
| | Bits per sample: Auto / Float / 32 / 24 / 16 | Auto |
| | Dither: Off / Auto / Always | Auto |
| | Resampler quality: Standard / High / Maximum | High |
| | Direct volume control | Off |
| | Park system volume at maximum (while DVC is on) | On |
| | Volume level (while DVC is on) | 100 % |
| | ReplayGain: Off / Track / Album | Off |
| | Peak limiter | On |
| **About** | Check for updates | n/a |
| | Check automatically (once a day) | On |
| | Version, licence and what Resonix is built with | n/a |

**Tools** tab: Graphic EQ · Parametric EQ · Sound shaping (Preamp, Bass boost, Stereo width, Balance) · Sleep timer · Signal, which shows the real output stream, for example `AAudio · Exclusive · 96 kHz`.

</details>

---

<a id="build"></a>
## 🛠️ Build from Source

**You need**

- **JDK 17**
- **Gradle 9.5.0**
- **Android SDK** with platform 37
- **NDK 28.2.13676358** and **CMake 3.22.1**

```bash
git clone https://github.com/aravindrejidev/Resonix.git
cd Resonix

# Build a debug APK (the FFmpeg libraries are already in the repository)
./gradlew :app:assembleDebug
# Built APK will be located at: app/build/outputs/apk/debug/
```

> [!TIP]
> The Gradle wrapper (`./gradlew`, Gradle 9.5.0) is included, so `./gradlew :app:assembleDebug` works without a separate Gradle install. Android Studio opens the project directly.

Release builds turn on R8 minification. The ProGuard rules keep every class with a native method, so the JNI bridge survives.

### FFmpeg libraries

Resonix links against prebuilt FFmpeg shared libraries (`libavcodec`, `libavformat`, `libavutil`, `libswresample`, `libswscale`) kept in `app/src/main/cpp/ffmpeg/` for `arm64-v8a`, `armeabi-v7a` and `x86_64`. The CMake step stops with a clear message if they are missing.

To rebuild them (for example to change the FFmpeg version):

1. Open **Actions → Build FFmpeg (one-time, manual) → Run workflow**.
2. Download the `resonix-ffmpeg-libs` artifact.
3. Commit its contents into `app/src/main/cpp/ffmpeg/`.

The workflow builds FFmpeg `n9.0.1` with the NDK for Android 8.0+, as an LGPL-only, decode-only library: no encoders, no muxers, no command-line programs, and network support switched off.

### GitHub Actions

| Workflow | Trigger | Result |
|---|---|---|
| **Manual Build** | Run manually | Builds the debug APK and uploads it as `resonix-debug-apk` |
| **Signed Release** | Run manually (asks for the version name and code) or push a `v*` tag | Builds the signed APKs, one per processor plus a universal one, and publishes the release. See [Signed release builds](#signed-release-builds) |
| **Apply uploaded changes** | A `Resonix-changes.zip` pushed to the repository root | Unpacks the zip over the project, commits, and starts **Manual Build** |
| **Build FFmpeg (one-time, manual)** | Run manually | Cross-compiles FFmpeg for each ABI and uploads `resonix-ffmpeg-libs` |

---

### Working from a phone

Everything can be done from the GitHub website or app, no computer needed:

1. **Apply a zip of changes:** upload `Resonix-changes.zip` to the *root* of the repository (Add file → Upload files). The **Apply uploaded changes** workflow unpacks it over the project, commits, removes the zip and starts **Manual Build**. (The workflow file `.github/workflows/apply-changes.yml` has to be in the repository first: Add file → Create new file, paste its text once.) GitHub does not let a workflow change files under `.github/workflows/`, so those files are never in the zip: edit them in the web editor (open the file → pencil icon) and commit.
2. **Get the app:** open Actions → the finished **Manual Build** run → Artifacts → `resonix-debug-apk` (a zip containing the APK; unzip it with the phone's file manager and install the `.apk`).
3. **If the build fails:** open the run → *Summary*. It lists only the errors; copy them into a message. The whole log is under Artifacts → `build-log`.
4. **If a DAC misbehaves:** Settings → Audio → Copy USB report, and paste it into a message.

<a id="signed-release-builds"></a>
### Signed release builds

**One-time setup.** Create a keystore and keep it safe (every update must be signed with the same key):

```bash
keytool -genkeypair -v -keystore resonix-release.jks -alias resonix -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 resonix-release.jks    # the value for the first secret
```

On GitHub, Settings → Secrets and variables → Actions → *New repository secret*, four times: `RESONIX_KEYSTORE_BASE64` (that base64 line), `RESONIX_KEYSTORE_PASSWORD`, `RESONIX_KEY_ALIAS`, `RESONIX_KEY_PASSWORD`. The keystore itself is never committed (`*.jks` is in `.gitignore`).

**In-app updates.** Settings → About → *Updates* has *Check for updates* and *Check automatically* (once a day, when the app opens). A newer release opens a window with its notes and *Update* / *Later* / *Skip this version*; *Update* downloads the APK for the phone's processor with a progress bar, checks it, and opens Android's installer (the first time, Android asks to allow Resonix to install apps). Releases are looked up in `aravindrejidev/Resonix` (`UpdateController.REPO`); only the latest non-pre-release counts, and its tag (`v0.2.0`) is compared with the installed version name.

**Making a release.** Actions → **Signed Release** → *Run workflow*, and fill in the version right there:

* **Version name** — for example `0.1.0`. This is what people see in the app and on the release page.
* **Version code** — a whole number that must be higher than the last release's. Leave it empty to have it worked out from the name (`0.2.1` → `201`).
* **Publish** — on: the workflow creates the release `v<version name>` and attaches the APKs (below) with their SHA-256 checksums; off: it only builds, and the signed APKs are under the run's Artifacts.
* **Pre-release** and **Release notes** are optional.

**One APK per processor.** A release holds `Resonix-<version>-arm64-v8a.apk` (most phones), `-armeabi-v7a.apk` (older 32-bit phones), `-x86_64.apk` (emulators, Chromebooks) and `-universal.apk` (all three in one, about three times the size), each with a `.sha256` file. They differ only in which native libraries they carry; the version code is the same. The in-app updater picks the one for the phone by these file names, so do not rename them. (Ordinary builds — debug, local — stay one APK; the workflow switches the split on with `-PappAbiSplits=true`.)

The workflow checks the secrets, builds with that version, verifies the signature and that the APK really carries the version asked for, and publishes. Pushing a tag such as `v0.2.0` does the same, taking the version name from the tag.

For a build on your own machine, export `RESONIX_KEYSTORE_PATH`, `RESONIX_KEYSTORE_PASSWORD`, `RESONIX_KEY_ALIAS` and `RESONIX_KEY_PASSWORD`, then `./gradlew :app:assembleRelease -PappVersionName=0.2.0 -PappVersionCode=7`. Without the variables the release build is left unsigned; without the two `-P` options it is `0.1.0` / `1`.

### Host tests for the sound engine

`tools/host-tests/` builds the real `AudioEngine`, `AudioDecoder`, DSP and USB driver on a Linux machine against a stand-in for Oboe and a simulated USB DAC, and checks gapless hand-over (sample for sample), ReplayGain on the boundary sample, seeks across a hand-over, platform-rate handling, the ring buffer, and Direct USB: descriptor parsing, format and rate choice, packet sizes, feedback following, the order of setting a DAC up and handing it back, unplugging, and bit-exact output to the DAC. See the header of `tools/host-tests/run.sh` for the packages it needs.

<a id="architecture"></a>
## 🏗️ Architecture & Tech Stack

Resonix is a single-module Kotlin app with a C++17 audio engine, joined by a thin JNI bridge. There are no third-party DSP libraries: the filters, limiter, dither and volume maths are written in this repository.

```mermaid
flowchart TB
    subgraph UI["Kotlin · Jetpack Compose"]
        SCR["Screens: Home · Now Playing<br/>Search · Tools · Settings"]
        VM["PlayerViewModel"]
        DB[("Room database<br/>tracks · scanned folders")]
        LYR["Lyrics<br/>LRC · ELRC · TTML · tags"]
        UPD["In-app updater<br/>GitHub releases"]
        SCR --- VM
        VM --- DB
        VM --- LYR
        SCR --- UPD
    end
    subgraph SVC["PlaybackService (foreground)"]
        Q["PlaybackQueueManager"]
        MS["MediaSession + notification"]
        DEV["Audio focus · route monitor<br/>Direct volume · USB bit-perfect"]
    end
    subgraph NAT["C++17 · libresonix_audio.so"]
        ENG["AudioEngine"]
        DEC["AudioDecoder<br/>FFmpeg"]
        DSP["DspChain · Limiter · Quantizer"]
        OBOE["Oboe stream"]
        ENG --> DEC
        ENG --> DSP
        ENG --> OBOE
    end
    UI -->|"PlaybackController"| SVC
    SVC -->|"JNI · NativeAudioEngine"| NAT
```

| Folder | What it does |
|---|---|
| `app/src/main/cpp/` | The sound engine: `AudioEngine`, `AudioDecoder` (FFmpeg), `TrackProber`, and the header-only `Dsp.h`, `Eq.h`, `Limiter.h`, `Quantizer.h` and `RingBuffer.h`, the Direct USB output driver (`UsbAudio`, `UsbDirect`, `UsbStreamer`, `UsbfsTransport`: descriptor parsing and format choice, setting a DAC up and handing it back, the isochronous streaming thread with feedback handling, the usbfs transport), plus the JNI bridge in `native-lib.cpp` |
| `app/src/main/cpp/ffmpeg/` | FFmpeg headers and prebuilt shared libraries for each ABI |
| `audio/` | Kotlin side of the engine: `NativeAudioEngine` (JNI wrapper), track probing, codec and quality naming |
| `playback/` | `PlaybackService`, queue manager, audio focus, output routing (the list of outputs and the one picked) and planning, Direct volume control, USB bit-perfect, and the `AudioTrack` fallback driver |
| `data/` | Room database, the folder (SAF) and MediaStore scanners, and the metadata fallback |
| `ui/` | Compose screens, the `neo/` neumorphic design system, theme, settings store, cover-art loading and colour extraction, the Now Playing overlays (lyrics page, output panel, audio pipeline card, the cover backdrop, the sliding title) and the update window |
| `lyrics/` | Lyrics: the LRC / ELRC / TTML / plain-text parser (with its own small XML reader), the readers for lyrics inside FLAC, MP3 and M4A tags, the word-by-word sweep arithmetic, and the loader that finds the lyrics of a song |
| `update/` | The in-app updater: reading GitHub's release answer, comparing versions, choosing the APK for the phone's processor, the downloader (redirects, progress, SHA-256), and the controller that checks, downloads, verifies and hands the file to Android's installer |
| `util/` | Small app-wide helpers such as toast messages |
| `.github/workflows/` | The manual build, signed release, apply-changes and FFmpeg workflows |

### Engine rules

These keep the audio thread glitch-free, and any change to the engine should respect them:

- The **decoder** is touched only by the decode thread. Seeks from other threads are posted as a request and picked up there.
- The **Oboe callback** only reads the ring buffer and runs the DSP chain. It never allocates, locks or blocks, and fills any underrun with silence.
- **Parameters** are atomics, so the UI can change them at any moment.
- The ring buffer is **flushed from the producer side** with a compare-exchange on the read index, so stale audio can never be replayed after a seek.

### Tech stack

| Component | Version |
|---|---|
| Kotlin | 2.4.20 |
| Android Gradle Plugin | 9.3.1 |
| Jetpack Compose BOM / Material 3 | 2026.08.00 |
| Room (with KSP 2.3.10) | 2.8.5 |
| Oboe (via Prefab) | 1.11.0 |
| FFmpeg | n9.0.1 (LGPL build) |
| NDK / CMake | 28.2.13676358 / 3.22.1 |
| Java | 17 |
| Android | min SDK 26 · target and compile SDK 37 |

**Built with:** Kotlin · Jetpack Compose · C++17 · Oboe · FFmpeg · Room · JNI · GitHub Actions

---

<a id="roadmap"></a>
## 🗺️ Project Status & Roadmap

<p align="center">
  <a href="https://github.com/aravindrejidev/Resonix/commits"><img alt="Last commit" src="https://img.shields.io/github/last-commit/aravindrejidev/Resonix?style=for-the-badge&label=LAST%20COMMIT&labelColor=22252c&color=ff5a64" /></a>
  <a href="https://github.com/aravindrejidev/Resonix/graphs/commit-activity"><img alt="Commit activity" src="https://img.shields.io/github/commit-activity/m/aravindrejidev/Resonix?style=for-the-badge&label=COMMITS%20%2F%20MONTH&labelColor=22252c&color=4da3ff" /></a>
  <a href="https://github.com/aravindrejidev/Resonix"><img alt="Top language" src="https://img.shields.io/github/languages/top/aravindrejidev/Resonix?style=for-the-badge&label=TOP%20LANGUAGE&labelColor=22252c&color=7f52ff" /></a>
  <a href="https://github.com/aravindrejidev/Resonix"><img alt="Repo size" src="https://img.shields.io/github/repo-size/aravindrejidev/Resonix?style=for-the-badge&label=REPO%20SIZE&labelColor=22252c&color=39ff88" /></a>
  <a href="https://github.com/aravindrejidev/Resonix/issues"><img alt="Open issues" src="https://img.shields.io/github/issues/aravindrejidev/Resonix?style=for-the-badge&label=OPEN%20ISSUES&labelColor=22252c&color=ffb74d" /></a>
</p>

<div align="center">

```mermaid
pie showData title What Resonix is made of (non-blank lines of code)
    "Kotlin (app and interface)" : 17072
    "C++ (sound engine)" : 5314
    "Build scripts and CI" : 865
```

</div>

**Done**
- [x] Native engine: FFmpeg decoder → 64-bit ring buffer → DSP → Oboe output
- [x] AAudio / OpenSL ES output with exclusive mode and automatic fallbacks
- [x] Bit-perfect sample-rate planning and a resampler with three quality levels
- [x] Output format (float / 32 / 24 / 16 bit) with TPDF dither
- [x] Direct volume control with system-volume folding and parking
- [x] USB DAC bit-perfect path (Android 14+) with live device re-planning
- [x] ReplayGain (track, album and Opus R128), peak limiter, preamp, bass boost, stereo width and balance
- [x] Sample-accurate seeking and a media session with a proper notification
- [x] Sleep timer that survives closing the app
- [x] Full-frame Now Playing: the sharp cover up to the top edge, dissolving into its own flipped and blurred copy and its dominant colour; themes and accent colours
- [x] Equalizer engine: 10-band graphic and 16-band parametric, 64-bit biquads with automatic headroom
- [x] Queue view (jump, remove, clear, drag to reorder) and playlists (database version 4, migration 3 → 4; drag to reorder)
- [x] Direct USB: the DAC's own volume control (UAC Feature Unit), a copyable USB report for debugging without adb
- [x] Phone-friendly workflows: apply an uploaded zip, a build summary that lists only the errors
- [x] New logo (app icon, README and banner)
- [x] Output button: pick where the sound goes (speaker, AUX, USB DAC, Bluetooth, HDMI) from Now Playing, and an Audio pipeline card with the real route of the song
- [x] Lyrics: LRC, ELRC and TTML (word by word, smooth glowing fill), from files next to the song or from its tags, tap a line to seek
- [x] Titles and artists that are too long slide sideways instead of wrapping
- [x] In-app updater: checks GitHub releases, picks the APK for the phone's processor, verifies it and opens the installer
- [x] Gapless playback: sample-exact hand-over between songs, ReplayGain switched on the boundary sample
- [x] The engine checks the real device rate and converts itself instead of letting Android's mixer resample (Android 14+ verified, older versions for the built-in outputs)
- [x] A release workflow that publishes signed APKs: the version name and code are typed in where the build is started, one APK per processor plus a universal one, checksums, and a check that each APK really carries the version asked for (`.github/workflows/release.yml`)
- [x] Direct USB output: UAC1 / UAC2 PCM straight to a USB DAC with feedback-endpoint clocking, no AudioFlinger (experimental)
- [x] Ring buffer indices are 64-bit on every ABI (a 32-bit index wrapped after about 3 hours of 192 kHz on armeabi-v7a)
- [x] Room schema export and a migration path (version 3 is the baseline, see `data/Migrations.kt`); the library is no longer wiped on a schema change
- [x] Settings-only backup rules: the library database and folder grants are not restored onto another phone

**Ideas**

- Lyrics from Ogg Vorbis / Opus tags, and an option to fetch missing lyrics online (today Resonix never uses the network for anything but updates)
- Resuming a half-finished update download
- Remembering the picked output between sessions

Have an idea? Open an [issue](https://github.com/aravindrejidev/Resonix/issues) and tell us.

### 📈 Star History

<p align="center">
  <a href="https://star-history.com/#aravindrejidev/Resonix&Date">
    <img src="https://api.star-history.com/svg?repos=aravindrejidev/Resonix&type=Date&theme=dark" alt="Star History Chart" width="100%" />
  </a>
</p>

---

<a id="support"></a>
## ☕ Support the Project

Resonix is free and open source, with no ads or subscriptions. If it made your music sound better, you can support it by:

- ⭐ **Starring** the repository
- 📣 **Sharing** it with fellow audio lovers
- 🐛 **Reporting** bugs and odd behaviour on the [issues page](https://github.com/aravindrejidev/Resonix/issues)

<!-- Add your donation links here, for example Ko-fi or PayPal -->

---

<a id="contributing"></a>
## 💡 Contributing

Contributions are welcome, whether it's a bug fix, a new feature, or better wording.

- **Something not working?** Open an [issue](https://github.com/aravindrejidev/Resonix/issues) with your phone model, Android version, where the sound goes (speaker, AUX, Bluetooth, USB DAC), the file format and sample rate, and what you expected. **Settings → Audio engine** and the **Signal** card in Tools show most of this.
- **Bigger changes:** open an issue first so we can talk it through.
- **Pull requests** should build cleanly (`gradle :app:assembleDebug`), follow the official Kotlin code style, and keep to the [engine rules](#engine-rules): no locks, allocations or blocking calls on the audio thread.

### 👥 Contributors

<div align="center">
  <a href="https://github.com/aravindrejidev/Resonix/graphs/contributors">
    <img src="https://contrib.rocks/image?repo=aravindrejidev/Resonix" alt="Contributors" />
  </a>
</div>

---

## 🎧 More from the Same Author

| Project | What it is |
|---|---|
| [**Resonix TV**](https://github.com/aravindrejidev/Resonix-TV) | Home-cinema audio player for Android TV, with a per-channel mixer, graphic and parametric EQ, and FFmpeg decoders for DTS, TrueHD and E-AC3 |
| [**Spectra**](https://github.com/aravindrejidev/Spectra) | Audio forensics analyzer for Android: spectrogram, fake-lossless detection, LUFS, true peak and dynamic range |

---

<a id="acknowledgments"></a>
## 🤝 Acknowledgments

- **[Oboe](https://github.com/google/oboe)** — Google's C++ library for low-latency audio on Android.
- **[FFmpeg](https://ffmpeg.org/)** — the decoders and resampler behind every file Resonix plays.
- **Robert Bristow-Johnson's *Audio EQ Cookbook*** — the biquad formulas behind the bass shelf.
- **[ReplayGain](https://wiki.hydrogenaudio.org/index.php?title=ReplayGain_specification)** — the loudness-normalisation tags Resonix understands.
- **Jetpack Compose** and **Room** — the foundations of the interface and the library database.

---

<a id="disclaimer"></a>
## ⚖️ License & Disclaimer

### License
Resonix is free software, released under the [GNU General Public License v3.0](LICENSE). It links FFmpeg, built as an LGPL-only version (no GPL parts), which is distributed under the LGPL. Oboe is distributed under the Apache License 2.0.

### Disclaimer
- **Beta software.** Resonix is at version 0.1.0. Expect rough edges, and please report them.
- **Bit-perfect has limits.** The engine can keep the signal untouched up to the point where it leaves the app. After that it depends on Android and your hardware. USB DAC bit-perfect needs Android 14 or newer and a DAC that offers a suitable format. Sound sent over Bluetooth or the built-in speaker is processed by the system or the radio link and cannot be bit-perfect.
- **Sound shaping is not magic.** Bass boost, width and gain change how a recording sounds. A large boost can still sound distorted, even though the limiter prevents clipping.
- **Measurements are the developer's own.** Figures such as the resampler's passband error come from the developer's host-side tests (see `CHANGES.md`), not from an independent lab.
- **Devices differ.** Android audio hardware and firmware vary a lot. If something misbehaves on your phone or DAC, please report it with the model name.
- **Privacy.** Everything happens on the device. Resonix has no accounts and no telemetry, and it does not upload your music or your listening. Its only network use is the updater: one request to GitHub for the latest release (once a day at most, and you can switch it off in Settings → About → Updates), and the download of the new APK when you ask for it. The downloaded file is checked against the release's SHA-256, and against the installed app (same app, newer, same signing key) before Android's installer is opened. Android's backup carries only your settings; your library list and folder access stay on the phone.

---

<div align="center">
  Built with care, one sample at a time. Happy listening! 🎧
</div>
