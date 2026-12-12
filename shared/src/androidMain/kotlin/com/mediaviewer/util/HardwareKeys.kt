package com.mediaviewer.util

import android.view.KeyEvent

/**
 * Lets a screen claim hardware keys (VRM mode uses the volume buttons as a
 * shutter). MainActivity offers every key event here first; a screen sets
 * [handler] while it's showing and clears it when it leaves.
 */
object HardwareKeys {
    @Volatile var handler: ((KeyEvent) -> Boolean)? = null

    fun dispatch(event: KeyEvent): Boolean = handler?.invoke(event) == true || volumeButtons(event)

    // The timeline's "Like and scroll with volume buttons" (see
    // VolumeButtons). A screen's own [handler] (VRM mode) goes first. The
    // whole press is kept from the system, so the volume doesn't change.
    private fun volumeButtons(event: KeyEvent): Boolean {
        val up = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return false
        }
        val use = VolumeButtons.handler ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) use(up)
        return true
    }
}
