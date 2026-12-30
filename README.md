<p align="center">
  <img src="banner.gif" width="100%" alt="Blob Player">
</p>

# Blob Player

A music player for Android with lively shapes, colors taken from album art and listening stats. It plays the music stored on your phone.

**Version:** 2.4.1 · **Android:** 10 and newer · **Interface language:** Russian

<p align="center">
  <img src="divider.gif" width="100%" alt="">
</p>

## Features

### Playback

- Local music from the phone's media library, including FLAC, WAV, ALAC, MP3 and AAC
- Background playback with notification controls
- Queue, shuffle and repeat
- Gapless playback
- Equalizer and playback speed
- A badge showing the file format, bit depth and sample rate

### Player and appearance

- Two cover styles: card or full width
- Buttons tinted to match the cover
- Blurred cover background (Android 12 and newer)
- Swipe the cover to change tracks
- Adjustable interface size and an option to hide the status bar
- Snowfall over the app
- An animated splash screen where album covers fly to their places on the home screen

### Library

- Home, library and search
- Album pages
- List or grid view
- Filtering by format

### Lyrics

Synced lyrics with karaoke highlighting, provided by [LRCLIB](https://lrclib.net). Online search can be turned off in settings.

### Profile

- Custom name and avatar
- Listening time, day streaks and most played songs
- A status based on what you listen to and how

<p align="center">
  <img src="divider.gif" width="100%" alt="">
</p>

## Installation

1. Download the APK.
2. Open it on your phone and allow installation from this source.
3. On first launch, grant access to your music.

<p align="center">
  <img src="divider.gif" width="100%" alt="">
</p>

## Building

You need JDK 17, Android SDK 35 and a Gradle version compatible with Android Gradle Plugin 8.7.

```bash
gradle assembleDebug
```

The APK will appear in `build/outputs/apk/debug/`.

The build is signed with the `blob.jks` key. Do not publish this key or its passwords.

## Tech stack

| Part | Technology |
| --- | --- |
| Language | Kotlin 2.0 |
| UI | Jetpack Compose, Material 3 |
| Playback | Media3 (ExoPlayer, MediaSession) |
| Blur | Haze |

## Permissions

| Permission | Purpose |
| --- | --- |
| Audio access | Show and play the music on your phone |
| Playback service | Play in the background |
| Internet | Search for lyrics |

A lyrics search sends only the song title and artist name.

<p align="center">
  <img src="divider.gif" width="100%" alt="">
</p>

## Author

[Corei5](https://github.com/c0rel5)
