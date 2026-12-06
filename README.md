# Clip Composer

An Android app for combining videos into a single MP4.

Each tool includes a short guide in the app. Processing is performed on the device and creates new videos without replacing the originals.

The app follows the device's light or dark appearance setting.

Add at least two videos, arrange them in playback order, and tap Merge. The result is saved to Movies/ClipComposer. Audio is mixed to stereo, and clips without audio remain silent. Enable audio normalization to balance levels between clips. Videos are re-encoded; mixed HDR formats or unusual audio channel layouts may not work on every device.

Results saved by the other tools are automatically appended to the merge list, including each successfully saved split segment. Merge results are not added back to the list. Clear all removes the selected videos from the list without deleting the saved files. The merge screen shows an estimated total length based on the input durations; the exported length may differ slightly.

Optionally fade through black between clips. Each clip fades for up to half a second at the join; audio is not faded.

Trim silence from one video by choosing an audio threshold and the number of frames to retain on each side of a cut. Silent periods shorter than 0.3 seconds are kept. The video must have an audio track and at least some audio above the chosen threshold. Processing happens on the device and creates a new MP4.

Split a video by adding manual cut points. Each resulting segment is saved as a separate video in Movies/ClipComposer.

Mix audio by choosing a destination video and a source video. The destination picture and original audio are retained, and the source audio is blended over it with an adjustable balance. The mixed result is saved as a new MP4.

For a voice overlay, record narration using the Android screen recorder with microphone audio enabled, then choose that recording as the audio source video. Its picture is not used, and the narration starts at the beginning of the image source video. Recording controls vary by device.

Add large centered or small bottom-left white text to one video for the entire clip or for a chosen number of whole seconds from the start. Text automatically wraps and scales to fit, and the original audio is retained. The result is saved as a new MP4.

Reduce the size of one video by choosing a maximum resolution and a compression level. The resolution limit applies to the shorter edge, preserves the aspect ratio, and does not upscale smaller videos. The video is re-encoded as H.264 with its audio retained and saved as a new MP4 in Movies/ClipComposer. Stronger compression trades quality for size; the resulting file is not guaranteed to be smaller than an already compressed source. Device encoder capabilities may limit the available settings.

The size-reduction screen shows the original file size when available and estimated sizes for the selected resolution and each compression level. The target video bitrate scales with the square of the output's shorter edge, relative to 1, 2.5, or 5 Mbps at 720 pixels, bounded to 0.25–20 Mbps. Limits above the source resolution do not upscale or change the estimate. Estimates use duration and the requested video bitrate, plus the source audio bitrate when known; otherwise they exclude audio. They exclude container overhead and actual output can differ.

Build with `./gradlew :app:assembleDebug`. Android SDK 36 and Java 17 are required.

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