# 3.0 (versionCode 3)

**Not compiled, not run, not phone-tested.** No Android SDK was available. Only a Java parse check was possible; type errors against Android APIs could remain.

## Bugs fixed
Critical
- Preview over-cropped about 1.8x compared with the recording.
- A second REC tap during session setup could create two recorders.
- Leaving the app within 0.9 s of starting left the recorder running.
- Camera could finish opening after the app was paused, and stay held.
- Join could be started twice, or takes deleted while joining.
- Final rotation now read from the first clip with MediaMetadataRetriever.

High
- Retaking overwrote the good take before the new one succeeded.
- Recreating the app lost track of all recorded scenes.
- "Make scenes" and Retake deleted takes without asking.
- Join timestamps could overlap between clips.
- Switching scenes during REC setup could save to the wrong scene.
- Front preview was flipped a second time (verify on phone).

Medium
- Join: missing-track check, muxer/temp cleanup, free-space check, caption failure no longer fails the video.
- Failed Gallery writes are removed. Recorder errors stop cleanly. Back stops recording first.

## Design
Shutter-style REC button, timer in status pill, press ripples, 9:16 preview, wider scrolling teleprompter, join progress bar, "saved" dialog with Share, confirm dialogs, new icon, dark launch background, emoji-like glyphs removed from main buttons.

## Not done
No full visual redesign, custom icon set, screen transitions, full-screen control fading, gesture hints, or cutout-specific insets. This was also not a certified line-by-line audit of every path.

## Known risks
- Full screen crops the preview sides on tall screens; the recording is wider than what you see.
- Scene clips have small audio/video length differences; check lip sync at joins.
