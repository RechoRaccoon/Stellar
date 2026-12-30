package com.mediaviewer.util

/**
 * Features kept in the tree but left out of the app until they're ready
 * again. Flip a flag to `true` to put that page back; nothing else has to
 * be restored.
 *
 * v2's own VRM mode is not gated here: it still opens from the camera
 * notch when Dev Tools → Enable Camera/VRM Features is on.
 */
object Features {
    /** v3 Create's VRM Cam, and the v3 camera that page is. */
    const val VRM_CAM_ENABLED = false
    /** v3 Create's Editor. */
    const val EDITOR_ENABLED = false

    /** Theme icon slots the maker currently offers. The full [ThemeStore.SLOTS]
     *  list stays, so a theme that already stored these pictures still loads. */
    fun themeSlotShown(id: String) = when (id) {
        "vrmcam" -> VRM_CAM_ENABLED
        // (Cut is only on the Editor's Split button.)
        "editor", "cut" -> EDITOR_ENABLED
        // Only on what v3 doesn't have, and themes are v3's: the Hub's Calculator,
        // Timer and More button, and the follower scan. Nothing draws the quill.
        "calc", "erase", "timer", "more", "person_search", "quill" -> false
        else -> true
    }
}
