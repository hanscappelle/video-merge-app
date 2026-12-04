# Clip Composer

An Android app for combining videos into a single MP4.

Add at least two videos, arrange them in playback order, and tap Merge. The result is saved to Movies/ClipComposer. Audio is mixed to stereo, and clips without audio remain silent. Videos are re-encoded; mixed HDR formats or unusual audio channel layouts may not work on every device.

Optionally fade through black between clips. Each clip fades for up to half a second at the join; audio is not faded.

Trim silence from one video by choosing an audio threshold and the number of frames to retain on each side of a cut. Silent periods shorter than 0.3 seconds are kept. The video must have an audio track and at least some audio above the chosen threshold. Processing happens on the device and creates a new MP4.

Build with `./gradlew :app:assembleDebug`. Android SDK 36 and Java 17 are required.

## Upcoming Ideas

- Check whether optional loudness normalization can balance audio levels between clips without clipping.
- Check whether a clip's sound level can be displayed in the clip overview.