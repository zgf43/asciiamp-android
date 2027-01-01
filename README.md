# asciiamp for Android

A music player for the songs on your phone, with visualizers drawn in plain ASCII
that move to the beat.

![The player with the Lofi, Sakura, Lanterns, Jellyfish, Vinyl and Donut visualizers](demo.gif)

**[Download the APK](../../releases/latest)**

For Android 8.0 or newer. No ads, no account and no tracking: the app does not even
have permission to use the internet.

On a PC? There is also [asciiamp for the Windows terminal](https://github.com/zgf43/asciiamp).

## Features

- **Your own music**, by folder, album, artist or song, with a search that ignores
  accents
- **Eight visualizers** that follow the sound you are hearing, full screen if you like
- **Even loudness**, so that no song is much louder than the one before
- **A sleep timer** that fades the music out
- **Ten color themes**, and every color can be your own
- **Several queues**, each with its own song and place
- **Playlists** that you can sort by dragging, and back up to a file
- **A shuffle that keeps songs of the same artist apart** and does not bring songs
  back early
- **Plays on in the background**, with controls on the lock screen and on headphones
- **Carries on** with the song and the spot where you left it

![Albums, a queue and the player](preview.png)

*The pictures show made-up songs.*

## Install

1. On your phone, download `asciiamp-android.apk` from the
   [latest release](../../releases/latest).
2. Open the file. Android asks whether your browser may install apps; allow it.
3. Open asciiamp and let it see your music.

### Updating

Install the newer file over the old one. Playlists and queues stay.

- **By hand**: in the Songs tab, tap the three dots at the top, then **Check for updates**. That shows
  your version and opens the download page in your browser. The app itself never goes
  online, so it cannot tell you about a new version.
- **By itself**: [Obtainium](https://github.com/ImranR98/Obtainium) is a free app by
  someone else that watches GitHub for new versions and installs them. Add
  `https://github.com/zgf43/asciiamp-android` in it. Android may still ask you to
  confirm.

## Is it safe? Android warned me

Android warns about every app that does not come from the Play Store, and Play
Protect may add that it does not know this one. You do not have to take my word that
it is fine:

- **Read the code.** All of it is on this page.
- **Look at the permissions.** Android itself keeps an app to them. This one may read
  your music, keep playing in the background, and see whether there is a network,
  which the playback library asks for. It may not use the internet.
- **Check your download.** Every [release](../../releases) lists the SHA-256 checksum
  of its file.
- **Build it yourself**, as described below, and never use my file at all.

> [!NOTE]
> **Installing may take an extra step.** Since September 2026, Google asks developers
> to prove who they are, also outside the Play Store. It began in Brazil, Indonesia,
> Singapore and Thailand, and Google plans the rest of the world for 2027. I am not
> verified. Where the rule applies, Android offers an "advanced flow" for apps of
> unverified developers, or you can install with a computer and `adb`. Google
> [explains it here](https://developer.android.com/developer-verification).

## Finding your way

| Do this | To |
|---|---|
| Tap a song | play it, and the rest of the list after it |
| Hold a song | select it; tap others to select them too |
| Then tap the three dots in the bar below | play next, add to a queue, go to the album or artist, or delete. **Add to playlist** is beside them |
| Hold a folder, album or artist | play all of its songs, or add them to a queue or playlist |
| Swipe left or right | go to the next tab, or back out of an album |
| Swipe up on the small player | open the big one; swipe down to close it |
| Drag `=` | move a song in a queue or playlist; tap it to move without dragging |
| Tap the visualizer | see the next one; tap its name to choose from a list |
| Turn the phone sideways in the big player | see only the visualizer; swipe down or go back to see the buttons |
| Tap the moon in the big player | stop the music after 15 to 90 minutes, or after this song |

## Queues

A tap on a song replaces the queue in use. To keep that one, choose **Play in new
queue** instead: hold the song and tap the three dots. In the Queue tab, the arrow changes to another
queue, which goes on where you left it.

## Playlists

Uninstalling the app deletes its playlists. To keep them, open the Playlists tab, tap
the three dots at the top and choose **Back up playlists**. **Restore a backup** in the
same place brings them back. It only adds what is missing and never removes anything.
Songs that were moved to another folder are found again by their file name.

A backup holds the names and places of your songs, not the music.

## Deleting songs

Hold a song, tap the three dots in the bar below and choose **Delete from phone**. Android
asks before anything is deleted. It cannot be undone. This needs Android 11 or newer.

## The visualizers

- **Lofi**: a girl with headphones nods to the beat by her window, while the city
  outside plays the pitches. The cat does not care.
- **Sakura**: a cherry tree in bloom under the moon. Every beat shakes petals loose.
- **Lanterns**: paper lanterns rise over a mountain lake. One leaves on every beat.
- **Jellyfish**: they swim with the beat, and every tentacle waves to its own pitch.
- **Cats**: a choir on a fence. Each cat sings its own pitches and falls asleep when
  there are none.
- **Vinyl**: a record with the music in its grooves. The arm nods with the beat.
- **Donut**: turns in 3D. Every beat gives it a push, and it bulges where it is loud.
- **Bars**: the classic, one bar for every pitch.

For the whole screen, turn the phone sideways. If its rotation is locked, tap the name
of the visualizer and choose **Full screen**.

Android gives the app the sound a moment before you hear it. asciiamp uses that to
find each beat ahead of time and show it when it is heard.

Is the picture early or late, perhaps on Bluetooth? Tap the name of the visualizer,
then **Adjust the timing**. Bluetooth has a setting of its own.

## Even loudness

Some songs are made much louder than others. asciiamp measures each song once, in the
background, and turns loud ones down to the level that streaming services use. Quiet
songs stay as they are, and your files are never changed. To turn it off, tap the three
dots at the top of the Songs tab, then **Even loudness**.

## Colors

Tap the palette beside the search, or the name of the visualizer and then **Change the
colors**. Choose one of ten themes, the same as in the Windows version. Below them you
can change single colors: tap one, then pick a color or mix it with the sliders.

Your own colors belong to the theme they were made in, so you can try another theme and
come back. **Original colors** undoes them. Text that could not be read on your
background is shown in black or white instead.

## Good to know

- **Formats**: the app plays MP3, M4A/AAC, FLAC, Ogg Vorbis, Opus and WAV. It uses the
  decoders of your phone, so this can differ a little between phones.
- **No artist or title in the file?** Then they are taken from its name
  (`Artist - Title [video id].opus`). The app never changes your files;
  it only deletes a song when you tell it to.
- **Missing songs?** Files of 0 bytes are left out and counted at the end of the song
  list. Others may not be in Android's own list of music yet.
- **A song does not play?** Tap "Some songs did not play. See why?" and copy the report
  into an [issue](../../issues). It names the song and your phone's model.
- **New app**: it has been used on only one phone so far. If something is wrong on
  yours, please tell me.

## Build the app yourself

You need [Git](https://git-scm.com), a
[JDK](https://adoptium.net) 21 or newer, and the Android SDK, which comes with
[Android Studio](https://developer.android.com/studio). In PowerShell:

```powershell
git clone https://github.com/zgf43/asciiamp-android
cd asciiamp-android
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

Your own app is then `app\build\outputs\apk\debug\app-debug.apk`. On Linux and macOS,
use `./gradlew` and set `ANDROID_HOME` to where your SDK is.

It is signed with your key instead of mine, and Android does not install one over the
other. Back up your playlists and uninstall the old one first.

## Tests

```powershell
.\gradlew.bat testDebugUnitTest
```

They run on the PC, on a simulated phone. Pictures of the screens end up in
`app\build\screens`.

## How it works

Written in Kotlin with plain Android views. The only library in the app is Google's
[Media3](https://developer.android.com/media/media3), with what it needs itself.

| File | Job |
|---|---|
| `MainActivity.kt` | the screens, menus and gestures |
| `Look.kt`, `ColorPanel.kt` | themes and own colors, and where they are chosen |
| `Looks.kt`, `Covers.kt` | icons and panels; album covers |
| `Library.kt` | finds the music, and sorts and searches it |
| `PlayerService.kt` | plays in the background |
| `Queues.kt`, `Playlists.kt` | what is remembered |
| `Shuffle.kt` | the shuffled order |
| `Heard.kt` | copies the sound, and knows which moment is being heard |
| `Loudness.kt` | measures how loud songs are, and evens them out |
| `Sleeper.kt` | the sleep timer |
| `Rhythm.kt` | finds the tempo and the beats |
| `Spectrum.kt`, `Fft.kt` | how loud each pitch is |
| `Scene.kt`, `Lofi.kt`, `Cats.kt`, `Scenes.kt` | the visualizers |
| `SceneView.kt` | draws them 30 times a second |
| `Trouble.kt` | why a song did not play |

They are in `app/src/main/java/asciiamp`.

## License

[GPL-3.0](LICENSE): you may use, change and share asciiamp. If you share a changed
version, its source code must be available under the same license.
