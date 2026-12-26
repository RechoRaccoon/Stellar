package com.mediaviewer.vrm

/**
 * v3 VRM Cam feature flags. The livestream, soundboard, browser-overlay,
 * voice-pitch, scene and background-media code stays in the tree so it can
 * be turned back on; v3 Cam never starts those pipelines while a flag is
 * off. v2 VRM mode ignores these flags and keeps its own settings.
 */
object VrmCamFlags {
    const val LIVESTREAM = false
    const val SOUNDBOARD = false
    const val BROWSER_OVERLAYS = false
    const val VOICE_PITCH = false
    const val ACTIVITY_SCENES = false
    const val BACKGROUND_MEDIA = false
    const val PHOTO_CAPTURE = false
}
