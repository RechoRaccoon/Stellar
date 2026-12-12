package com.mediaviewer.util

/**
 * "Interact with Timeline using volume sliders": the timeline sets
 * [handler] while the setting is on and a post is showing with nothing over
 * it, and clears it otherwise. Android's key handling (HardwareKeys) tells
 * taps, double taps and holds apart and calls it with up = true for volume
 * up, false for volume down; while it's null the buttons just change the
 * volume.
 */
object VolumeButtons {
    enum class Press { TAP, DOUBLE_TAP, HOLD }

    @kotlin.concurrent.Volatile var handler: ((up: Boolean, press: Press) -> Unit)? = null
}
