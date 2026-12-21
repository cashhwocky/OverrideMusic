# OverrideMusic

An independent Android player for YouTube Music. Built in Kotlin with Jetpack Compose and Media3. Android 8.0 or newer.

[Get the latest APK](https://github.com/cashhwocky/OverrideMusic/releases/latest) · [Website](https://cashhwocky.github.io/OverrideMusic/) · [Web app for iPhone](https://cashhwocky.github.io/OverrideMusic/app/)

## New in 1.2.1

OverrideMusic now shares Override Browser's lavender accent, violet-tinted surfaces and purple gradient logo. The launcher foreground is smaller and centered within Android's adaptive icon. Existing installations switch to Override purple once, and the accent picker remains available.

## New in 1.2

Swipe left for the next track or right for the previous one on either player. Swipe down to minimize and up on the mini player to reopen it. The cover starts full size. Tap the cover or the record button for vinyl mode.

Tap the format under the waveform or open **Settings → Audio quality**. Changing quality reopens the active stream and keeps your place. The badge shows the format and bitrate of the opened stream when reported by the service.

| Mode | Selection |
| --- | --- |
| Best available | Highest available bitrate |
| Balanced | Closest to 128 kbps |
| Light | Closest to 64 kbps |
| Data saver | Lowest available bitrate |

A song may have fewer formats than the number of settings. **Normalize volume** is optional. It measures the decoded PCM audio on your device, gently reduces loud passages, and leaves the system volume alone.

- Choose playback speed from 0.5× to 2× in Settings, the audio sheet or the current track’s menu.
- Share the song from a particular second using its menu.
- Change lyric text size with the two type buttons. Lyrics stay awake and follow the current song.
- Use the queue to jump back to the playing row or move a song in either direction.

## Daily Spin

Daily Spin blends discoveries, liked songs and recent plays. Tap the sliders beside Play mix to choose a source and target length. The queue uses whole tracks, so the time is approximate. The player now has a rotating record, a cover-only view, an interactive waveform and a sleep timer. Tap the sleeve to switch views.

![Daily Spin and the vinyl player with the service’s sign-in prompt](docs/turntable.webp)

## First launch

![OverrideMusic setup showing the record, accent picker and sign-in screen](docs/setup.webp)

## Listening

Choose one of six accents during setup. Start in guest mode or connect YouTube Music. Search across songs, artists, albums, playlists and videos. Video results play as audio. Use the queue to move or remove songs, or open lyrics when the music service provides them. Playback continues with the screen off.

- Tap **+** to like a song. In guest mode, likes stay on the device. Tap the checkmark again to open the playlist menu. Choose **Unlike** to remove the song from Liked songs and close the menu. Connected accounts can also add it to a YouTube Music playlist.
- In **Library**, open a playlist you own. Use the pencil to rename it and the plus to find a song. The song menu offers move and remove actions when YouTube supplies an editable entry ID. New playlists are private.

## Accounts and privacy

Sign-in opens Google in a dedicated WebView. Session cookies remain in the app's WebView store. The app uses them for authenticated requests to YouTube Music. Searches, artwork and streaming requests go to the music providers. There is no OverrideMusic backend or telemetry. Guest likes and recent activity are stored locally. Guest likes are kept separate from account likes. Signing out stops playback, clears the session and removes local recent activity.

This is an unofficial client. Google can decline WebView sign-in. Service changes, region, network and track availability can affect features. Playback normally uses public streams. If YouTube requests sign-in, the app can request playback with your connected YouTube Music account. Availability and quality depend on the service.

## Web app

OverrideMusic also runs as a web app, made for iPhone: open the [web app](https://cashhwocky.github.io/OverrideMusic/app/) in Safari, tap Share, then Add to Home Screen. It keeps playing with the screen locked and shows lock screen controls. It has the same setup, accents, Daily spin, vinyl player, queue, lyrics and sleep timer as the Android app. Sign in by linking from the Android app (Settings > Link web app shows a code) to sync liked songs, playlists, albums and artists, or continue as a guest and keep likes in the browser.

The site lives in `web/` and is published to GitHub Pages by `.github/workflows/pages.yml`. Browsers can't reach YouTube Music directly, so the web app talks to a small stateless Supabase Edge Function in `supabase/functions/overridemusic`. Deploy it with:

```sh
npx supabase functions deploy overridemusic --project-ref czvuyxdbbzradtpfhojr --no-verify-jwt
```

Sign-in uses Google's sign-in for TVs and needs your own Google OAuth client of type **TVs and Limited Input devices** with the YouTube Data API v3 enabled. Store it on the server once:

```sh
npx supabase secrets set GOOGLE_CLIENT_ID=... GOOGLE_CLIENT_SECRET=... --project-ref czvuyxdbbzradtpfhojr
```

## Development

Use JDK 17, Android SDK 36 and the checked-in Gradle wrapper.

```sh
./gradlew :app:testReleaseUnitTest :app:assembleRelease
./gradlew :app:connectedDebugAndroidTest
```

The first-run test expects a clean emulator. It leaves account sign-in untouched. Network probes depend on service availability. Use **Actions → Android → Run workflow** to request the emulator job or include `[device]` in a push to main.

## Credits

> Made entirely by ChatGPT 6.3 Astra Max
>
> Maintained by [@cashhwocky](https://github.com/cashhwocky)

The YouTube Music search, stream resolution, request signing and response parsers are adapted from [AlexLMP Revived](https://github.com/cashhwocky/AlexLMPRevived/blob/f40827f34c84261d0bb5cce08093155039e034cd/custom/YtMusicBridge.kt) by cashhwocky, jpb896 and contributors. Changes include a native Media3 range data source, WebView-only session storage, playlist paging and editing by individual playlist entry.

- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) under the GPL
- [Outfit](https://github.com/Outfitio/Outfit-Fonts) under the [SIL Open Font License](app/src/main/assets/Outfit-OFL.txt)
- AndroidX, Material and Coil under Apache 2.0

OverrideMusic is distributed under the [GNU GPL v3](LICENSE). YouTube and YouTube Music are trademarks of their respective owners.

## Publishing an update

A release needs the **same** signing key and a higher Android `versionCode`. Keep the key private. Configure the following in this repository’s GitHub Actions secrets.

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | Base64 of the original OverrideMusic PKCS12 keystore with alias `override` |
| `KEYSTORE_PASSWORD` | Its store password |

Set `versionName` to the next three-number version and increase `versionCode` in `app/build.gradle.kts`. On main, a commit whose message starts with `Release v` runs the tests and build, signs the APK, verifies the signature and publishes the APK with its SHA-256 checksum. Other pushes never request signing credentials.

Versions 1.1.0 and 1.2.0 use offline signing. The signature patch in `.github/signatures` is a binary Git diff from the unsigned APK to the signed APK. The workflow checks the original build hash, applies this public signature, verifies the final hash and certificate, then tests the in-place update on Android before publishing. The private key stays outside the repository.

On main, include `[verify-apk]` in a commit message to install the latest public APK on an Android emulator and test the setup and library screens. The workflow also checks the original signing certificate fingerprint.
