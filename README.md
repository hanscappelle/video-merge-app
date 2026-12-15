# Clip Composer

![Clip Composer: your videos, in sequence](marketing/feature-graphic.png)

An Android app for combining and editing videos on your device. Processing creates new videos without replacing the originals. The app follows the device's light or dark appearance setting, and each tool includes a short in-app guide.

Share a video to Clip Composer from another app and choose a tool. For Mix audio, choose whether it is the image or audio source. Multiple shared videos can be added to Merge; check their order after sharing. Shared access may be temporary, so complete your edit while the app can still read the videos.

## Tools

### Merge

1. Select one or more videos at a time using the Android video picker. On supported devices, each selection is appended in the order you select the videos. On other devices, check the order and use the arrows to rearrange them. Add at least two videos.
2. Optionally enable audio normalization, fades between clips, or a fade to black at the end.
3. Tap **Merge**. The resulting MP4 is saved to `Movies/ClipComposer`.

Audio is mixed to stereo; clips without audio remain silent. Fades last up to half a second and affect video only. Videos are re-encoded; mixed HDR formats or unusual audio channel layouts may not work on every device. The estimated total length is based on input durations, so the exported length may differ slightly.

Results saved by other tools, including each successfully saved split segment, are automatically added to the merge list. Merge results are not added back. **Clear all** removes selections from the list without deleting saved files.

### Trim silence

Choose an audio threshold and the number of frames to retain on each side of a cut. Zoom the audio timeline and drag it or use the position slider to inspect cuts in more detail; zooming does not change the cuts. Silent periods shorter than 0.3 seconds are kept. The video must have an audio track and at least some audio above the selected threshold. The result is a new MP4.

### Split video

Move the slider and add manual cut points; the audio-level timeline and a preview of a nearby frame can help identify where to split. The frame preview updates after you stop moving the slider and can be turned off using the checkbox. You can add cuts and split as soon as the video duration is available, without waiting for audio analysis. Each resulting segment is saved as a separate video in `Movies/ClipComposer`.

Alternatively, choose **Automatic sections** and enter the section length and the gap to cut out, in whole seconds (1–86400 for sections, 0–86400 for gaps). Starting at the beginning, the pattern repeats; a partial final section is kept and a partial final gap is removed. The screen shows the original duration and estimated total duration of the retained sections. Times are rounded down to whole seconds and actual exported durations may differ slightly. Automatic splitting supports up to 1000 sections.

### Mix audio

Choose an image source video and an audio source video, then adjust the balance between their audio tracks. The image source picture is kept; source audio ends with the shorter video. Mute audio to remove the image source track, or normalize audio to adjust both tracks before applying the balance. With one video selected, either option can be used to process that video on its own. The result is saved as a new MP4.

**Voice overlay:** Record narration using the Android screen recorder with microphone audio enabled, then choose that recording as the audio source video. Its picture is not used, and the narration starts at the beginning of the image source video. Recording controls vary by device.

### Add text

Add large centered or small bottom-left white text for the entire clip or for a chosen number of whole seconds from the start. An optional preview shows the text on the first frame; use the checkbox to turn it off. Text automatically wraps and scales to fit; the original audio is retained. The result is saved as a new MP4.

### Reduce size

Choose a maximum resolution and compression level. The resolution limit applies to the shorter edge, preserves the aspect ratio, and does not upscale smaller videos. The video is re-encoded as H.264 with its audio retained and saved as a new MP4 in `Movies/ClipComposer`. Stronger compression trades quality for size; the result is not guaranteed to be smaller than an already compressed source. Device encoder capabilities may limit the available settings.

The screen shows the original file size when available and estimated sizes for the selected resolution and each compression level. The target video bitrate scales with the square of the output's shorter edge, relative to 1, 2.5, or 5 Mbps at 720 pixels, bounded to 0.25–20 Mbps. Limits above the source resolution do not upscale or change the estimate. Estimates use duration and the requested video bitrate, plus the source audio bitrate when known; otherwise they exclude audio. They exclude container overhead and actual output can differ.

## Build

Requirements: Android SDK 36 and Java 17.

```sh
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The [latest debug APK](release/app-debug.apk) is available for testing; it is debug-signed and is not a production release.

## Upcoming Ideas

- Explore video trimming on a timeline.
- Check whether a clip's sound level can be displayed in the clip overview.
- Crop, rotate, and change aspect ratio for portrait, square, and landscape videos.
- Add audio controls for muting, volume adjustment, and fades.
- Add more text styles and manually entered subtitles.
- Adjust video playback speed.
- Compare the actual exported file size with the original and the estimate.
- Explore automatic captions and background removal, considering model size, processing time, and privacy.

## Inspiration from Other Editors

Other video editors offer features that could inform future development:

- [Adobe Premiere on mobile](https://www.adobe.com/products/premiere/app.html): multi-track editing, captions, speech enhancement, background removal, effects, and creative assets.
- [KineMaster](https://kinemaster.com/): video templates, reusable projects, and cloud sharing.
- [CapCut](https://www.capcut.com/tools/auto-caption-generator): timeline editing and automatic captions.
- [DaVinci Resolve](https://www.blackmagicdesign.com/products/davinciresolve): desktop editing, advanced color correction, visual effects, motion graphics, and audio post-production.

These are ideas and comparisons, not features currently available in Clip Composer. Availability in other apps may vary by platform and plan.