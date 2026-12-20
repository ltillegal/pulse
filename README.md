# OndaPlayer — music player

A fast offline music player: import audio files, browse the library, play with a queue,
control it from the lock screen, collect playlists. Seven colour themes ported from LudensScope.

## Features

- **Import** — Files, AirDrop or Share; files are copied into the app. CUE sheets split one
  audio file into tracks.
- **Library** — songs, albums (grouped by artist), artists and smart lists (recently added,
  recently played, most played, long tracks), search, embedded artwork.
- **Player** — play/pause, next/previous, scrubbing, queue, background playback, lock screen
  and headphone controls. The now-playing panel can be a spectrum wave, bars or a pair of analog
  VU meters; **Sleeve on track** (default on) shows the album cover as a semi-transparent layer
  behind the wave, and without artwork the wave is shown on its own. Wave is available in every
  version; Bars and VU are part of Android Full and included free on iOS. The sleeve also stays in the
  library and mini player. The **Player** item in the bottom navigation opens the now-playing
  screen on both platforms.
- **Playlist** — the full queue opens from the top-right Playlist button or the tape-deck
  **QUEUE** key. The header shows the current track's folder (album for older iOS imports), and
  the rows support manual drag reordering. **SORT** switches between file-name order and
  alphabetical order; the current track keeps playing throughout. The classic five-key tape deck
  has QUEUE, REW, PLAY/PAUSE, F.FWD and VISUAL; the playlist keeps four transport keys.
- **Startup** — the last track is restored paused at 0:00 with a queue from its folder (album
  fallback for older iOS imports); the app opens on the Player. A background library check runs
  when the library is stale or changed.
- **Audio extras** — genre label (read from tags; FLAC/MP3/MP4/ALAC metadata) with the
  LudensScope genre corridor anchored to the live level; the **Visual** section holds **Sleeve on track**, **Curve inside sleeve** (the live curve is clamped to the p10–p90 band) and **Look up genre online** (MusicBrainz, iTunes Search API and English Wikipedia are queried in that order to fill a missing genre tag; the result is cached per track), 5-band equalizer with presets,
  ReplayGain (FLAC/MP3 tags, attenuation only) and crossfade fades. On Android these advanced audio options, the Bars/VU modes and the visual options above are part of Full; on iOS they are included for free.
- **Playlists** — create, add from the library, drag to reorder, remove tracks.
- **Track deletion** — from the context menu with confirmation; shared CUE files are kept.
- **Themes** — Blue, Dark, Light, Magenta, Green, Red, Orange (same palettes as LudensScope).
- **Languages** — English, Russian, Persian (RTL), Spanish, Portuguese, Chinese, Polish, Ukrainian and Hindi, switchable in Settings.
- **Updates** — both platforms check for a newer build automatically. Android shows a one-tap update prompt (also in Settings → Updates); iOS shows it in Settings and the Update button opens the new IPA for AltStore / LiveContainer / Files.

## Android Free and Full

Android builds now have a Free mode and an optional **Full** unlock. iOS currently keeps every feature free.

Full adds: Bars and VU visualizations, 5-band equalizer with presets, ReplayGain, crossfade, online genre lookup, Sleeve on track and Curve inside sleeve.

Full is a one-time purchase: **€5**, or **€3 during the winter holidays (15 December – 15 January)**. In the app and on the site, **Buy Full** opens PayPal for the current price. After payment, email **alek.ludens@gmail.com** for a code. The code is verified locally with the seller public key; the private key is not in this repository.

Full is unlocked inside the app (Settings → Full) with an email and an offline signed code. The seller app has an OndaPlayer tab for issuing codes and recording them in the ledger. The same code can be generated on the seller machine with:

```bash
scripts/make-onda-licence.py --email buyer@example.com
```

It uses the same seller RSA key as the other projects (`~/.config/ludensscope-seller/private.txt`).

## Website

The EN/RU site lives in [`site/`](site) — Cloudflare Pages project `ondaplayer` in
the LudensScope palette. Live: <https://ondaplayer.pages.dev/> (Russian at
`/ru/`). It reads the same `latest.json` for the download buttons (currently
GitHub assets) and has its own [deploy notes](site/README.md).

## Support

OndaPlayer is free and open source. If it is useful to you, you can support development
with a PayPal donation (from €2): <https://www.paypal.com/donate/?business=0eskimo0%40gmail.com&item_name=OndaPlayer&currency_code=EUR&amount=2>.
The same link is in the app under Settings → Support and on the website. Donations support development; the optional Android Full unlock is separate.

## Requirements

- macOS with Xcode 16+
- iPhone with iOS 18+

## Run

```bash
open Pulse.xcodeproj          # then pick your iPhone and press Cmd+R
# or, from the terminal:
./scripts/build.sh sim-run    # simulator
./scripts/build.sh install <TEAM_ID>
./scripts/build.sh ipa        # unsigned .ipa for AltStore
```

Bundle ID `com.ludens.pulse`, the project/scheme name `Pulse` and the update repository
`pulse-builds` keep their original names so existing installs keep updating; the app itself
is displayed as **OndaPlayer**.

## Structure

```
Pulse/
├── PulseApp.swift          # entry point, model container, stores
├── Audio/                  # importer, playback engine (queue, now playing, remote commands)
├── Models/                 # Track, Playlist
├── Views/                  # library, player, playlists, settings, mini player
├── Support/                # themes (LudensScope palettes), L10n, formatting
└── Assets.xcassets         # icon and accent colour
```


## Android

The same app lives in [`android/`](android) — Kotlin + Jetpack Compose + Media3, same features:
import, library with albums, queue, background playback with lock screen controls, playlists,
seven themes, English/Russian/Persian/Spanish/Portuguese/Chinese/Polish/Ukrainian/Hindi.

```bash
export ANDROID_HOME=/path/to/Android/Sdk
cd android && ./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
```

iOS imports files, while Android scans the library in place. Android additionally has
folder/genre/year categories, sorting, m3u import and in-app updates; both platforms have the
wave/bars/VU visualizer, five-key tape deck, full-screen Playlist with sorting and drag
reordering, equalizer, ReplayGain and crossfade. The Android scanner also fills missing
genres from the file tags (Huawei MediaStore hides the genre column), so a rescan populates
the Genres category and the player label.

Wireless ADB (USB cable needed once, until the phone reboots):

```bash
cd android && ./scripts/wifi-adb.sh
adb -s <phone-ip>:5555 shell ...
```


### Feature coverage

Implemented: library categories (Songs, Albums, Artists, Folders, Genres, Years), six sort fields
with reverse, smart lists (Recently added / played, Most played, Long tracks), in-folder and
embedded artwork, MediaStore playback without copying files, CUE sheets, FLAC, in-app updates.

Not implemented (platform or effort limits): native C engine, Bluetooth codec matching,
DSD/WavPack/Musepack decoders, tag editing, m3u export. APE and WMA play through the platform
MediaPlayer fallback when vendor extractors exist.

ALAC in `.m4a` plays through the bundled `org.jellyfin.media3:media3-ffmpeg-decoder` (needed on
Android 8/9, which have no platform ALAC decoder). That library is GPL-3.0: the APK includes
FFmpeg, so redistributing the APK carries GPL obligations (source availability or a written offer).
Some vendor ROMs (Huawei EMUI) expose no genre/year columns, so those categories collapse to one group.



### Android versions

- Tested on Android 8 (Huawei P10 Lite) and Android 15 (emulator, API 35).
- Android 13+: the notification permission is requested on first launch; without it playback still works but the media notification is hidden.
- Android 11+: scoped storage hides `.cue`, `.wv` and folder artwork from MediaStore. Settings → Storage → **All files access** restores them (CUE sheets, WavPack, folder covers).
- Android 15 enforces edge-to-edge; content and the player/queue overlays keep clear of the system bars.


### Release signing

`./gradlew assembleRelease` signs with the release key from `android/keystore.properties`
(ignored by git, next to `android/keystore/oversound-release.jks`) or from the
`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`
environment variables. Without a key it falls back to the debug key.

Since 1.9.22 the published APKs are release-signed. Installs made before that use the debug
key and have to be reinstalled once (same package, different signature); after that in-app
updates work as before. Keep a backup of the keystore and its passwords: losing them means the
same one-time reinstall for every user.

### Versioning

Patch releases keep the 1.9 line until 2.0: `1.9.1`, `1.9.2`, `1.9.3`, … then `2.0`.
`versionCode` is bumped by `scripts/bump-version.sh` (it drives the in-app update check), the
`versionName` is the human label. Bump it with:

```bash
cd android && ./scripts/bump-version.sh 1.9.2
```

### Updates

Both apps check `https://raw.githubusercontent.com/ltillegal/pulse-builds/main/latest.json`
on launch and on resume (at most once per 6 hours), and from Settings → Updates.

- **Android** — if a newer `versionCode` is published, a prompt shows the new version and
  notes; **Update** downloads the APK, verifies its SHA-256 and signing certificate, and opens
  the system installer. Without the install permission the prompt sends you to the system
  toggle first.
- **iOS** — the same manifest has an `ios` section (`versionCode` is the build number).
  **Update** opens the IPA download in Safari; install it from Files with AltStore,
  LiveContainer or Sideloadly. iOS does not allow an app to replace itself.

Builds live in the public [pulse-builds](https://github.com/ltillegal/pulse-builds)
repository; the source is [ltillegal/pulse](https://github.com/ltillegal/pulse).

| Library | Player | Themes |
|---|---|---|
| ![Android library](Screenshots/android-library.jpg) | ![Android player](Screenshots/android-player.jpg) | ![Android themes](Screenshots/android-themes.jpg) |

## Notes

- Audio files live in the app's Documents/Tracks folder — they survive rebuilds, but deleting
  the app removes them.
- The player uses `AVAudioPlayer` with the `playback` audio session, so nothing stops in background.
- Formats: whatever AVFoundation can decode (mp3, m4a, aac, wav, aiff, flac on iOS 11+).

## Tests

`PulseTests` covers CUE parsing, track identity, CUE window durations and ReplayGain tag
reading; `PulseUITests` covers tabs, empty states, playlist creation, legacy playlist
migration, theme selection, the in-app language switch, playback start and the audio settings
screens. Run locally:

```bash
xcodebuild test -project Pulse.xcodeproj -scheme Pulse \
  -destination 'platform=iOS Simulator,name=iPhone 16'
```

## License

OndaPlayer is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of
the License, or (at your option) any later version. See the [LICENSE](LICENSE) file.

The Android APK bundles FFmpeg through `org.jellyfin.media3:media3-ffmpeg-decoder` (GPL-3.0);
its source is available from this repository and from the upstream projects
(Jellyfin AndroidX Media, FFmpeg, AndroidX Media3).

Planned: replace the GPL FFmpeg decoder with a permissively licensed ALAC decoder
(for example the BSD-licensed Java Apple Lossless decoder) so the APK no longer carries GPL code.
