# Scene Recorder

A scene-by-scene talking-head recorder for Android. Paste your script, record
one line at a time like a teleprompter, retake only the bad scene, and join
everything into **one clean final video** — no subtitles burned in, no black
bars, no watermark, nothing uploaded.

Built for short-form Hindi/English story and talking-head videos.

## Features

- **Script → scenes**: paste a script (one scene per line) or auto-split it
  into sentences — Hindi danda (।), `.`, `!`, `?` supported.
- **Teleprompter overlay**: the current scene line is shown large on the
  camera preview, with a clear-band face guide.
- **True full-screen mode**: tap the expand icon on the camera preview for
  immersive full-screen recording (system bars hidden, floating controls);
  tap the shrink icon or Back to exit.
- **Premium dark UI**: charcoal/navy design, teal + coral accents, rounded
  cards and pill buttons, frosted circular icon buttons, pulsing REC button
  with timer.
- **Front/back camera flip**, 1080p/720p and 30/60 FPS options (locked after
  the first scene so all clips match for joining).
- **Digital zoom slider** (real sensor crop zoom via `SCALER_CROP_REGION`).
- **Retake single scene** without re-recording the whole video.
- **Auto-advance** to the next scene after each recording.
- **One-tap join**: scene MP4s are remux-concatenated with
  `MediaExtractor` + `MediaMuxer` (no re-encode, no quality loss) and saved
  to Gallery → Movies → SceneRecorder.
- **SRT caption file** (scene lines timed to each clip) saved to
  Downloads → SceneRecorder, ready for CapCut/Edits.
- **Save scene clips** individually, and **Share final** video directly.
- Works fully offline. Camera/mic permissions only.

## Screenshots

<!-- Add phone screenshots here, e.g.:
![Recording screen](docs/screenshots/recording.png)
![Full-screen mode](docs/screenshots/fullscreen.png)
-->

_Coming soon — screenshots will be added from a real device test._

## Tech stack

- **Java** (single-Activity, programmatic UI, no AndroidX, no external libs)
- **Camera2 API** — preview, front/back camera, FPS ranges, crop zoom
- **MediaRecorder** — H.264 + AAC portrait recording (1080×1920 / 720×1280)
- **MediaExtractor + MediaMuxer** — lossless remux join of scene clips
- **MediaStore** — saving final video/clips to the gallery (Android 10+)
- Min SDK 29 (Android 10), target SDK 34

## How to build

No Gradle needed — a small shell script compiles, dexes, packages, aligns and
debug-signs the APK.

Requirements: JDK 8+ and Android SDK with platform `android-34` and
build-tools `34.0.0`.

```bash
export ANDROID_HOME=$HOME/Android/Sdk   # adjust to your SDK path
export JAVA_HOME=/path/to/jdk           # if java is not on PATH
./build.sh
```

This produces `scene-recorder-v3.apk` in the repo root. A local debug
keystore is generated automatically if missing (it is git-ignored — never
commit signing keys).

Install on a phone:

```bash
adb install -r scene-recorder-v3.apk
```

or copy the APK to the phone and open it (allow "install unknown apps").

## Project structure

```
.
├── AndroidManifest.xml
├── build.sh
├── src/com/akash/scenerecorder/MainActivity.java
└── docs/screenshots/
```

## Status

Version 2.0 — redesigned premium dark UI with immersive full-screen recording
mode and zoom. Developed with AI assistance (AI pair programming / vibe
coding), directed and device-tested by the author. Camera, recording and
join behaviour are verified on a real phone before each release; if you find
a device-specific issue, please open an issue with your phone model and
Android version.

## Author

**Akash Mali** — B.Tech in Artificial Intelligence and Data Science, Pune.
GitHub: [@akashmali-dev](https://github.com/akashmali-dev)

## Version 3.0
See CHANGELOG.md. build.sh now also compiles `res/` (icon, theme). Not yet built or phone-tested.
