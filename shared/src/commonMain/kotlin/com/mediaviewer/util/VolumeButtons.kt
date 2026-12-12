package com.mediaviewer.util

/**
 * "Like and scroll with volume buttons": the timeline sets [handler] while
 * the setting is on and a post is showing with nothing over it, and clears
 * it otherwise. Android's key handling (HardwareKeys) calls it with
 * up = true for volume up (like / unlike) and false for volume down (next
 * post); while it's null the buttons just change the volume.
 */
object VolumeButtons {
    @kotlin.concurrent.Volatile var handler: ((up: Boolean) -> Unit)? = null
}
