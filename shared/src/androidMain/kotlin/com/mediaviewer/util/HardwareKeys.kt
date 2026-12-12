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

    // The timeline's "Interact with Timeline using volume sliders" (see
    // VolumeButtons). A screen's own [handler] (VRM mode) goes first. Every
    // press is kept from the system, so the volume doesn't change. A tap
    // waits out the double-tap time first, so a double tap isn't also taken
    // for two taps; a hold fires as soon as it's held long enough.
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var pendingTap: Runnable? = null
    private var pendingTapUp = false
    private var holdCheck: Runnable? = null
    // This press already did something (a double tap or a hold), so letting
    // go of it does nothing more.
    private var pressUsed = false

    private fun volumeButtons(event: KeyEvent): Boolean {
        val up = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return false
        }
        val use = VolumeButtons.handler
        if (use == null) {
            cancelPending()
            return false
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                val waiting = pendingTap
                pendingTap = null
                waiting?.let { main.removeCallbacks(it) }
                if (waiting != null && pendingTapUp == up) {
                    pressUsed = true
                    use(up, VolumeButtons.Press.DOUBLE_TAP)
                } else {
                    // The other button's tap was waiting: it was just a tap.
                    if (waiting != null) waiting.run()
                    pressUsed = false
                    val hold = Runnable {
                        holdCheck = null
                        pressUsed = true
                        VolumeButtons.handler?.invoke(up, VolumeButtons.Press.HOLD)
                    }
                    holdCheck = hold
                    main.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            KeyEvent.ACTION_UP -> {
                holdCheck?.let { main.removeCallbacks(it) }
                holdCheck = null
                if (!pressUsed) {
                    val tap = Runnable {
                        pendingTap = null
                        VolumeButtons.handler?.invoke(up, VolumeButtons.Press.TAP)
                    }
                    pendingTap = tap
                    pendingTapUp = up
                    main.postDelayed(tap, android.view.ViewConfiguration.getDoubleTapTimeout().toLong())
                }
            }
        }
        return true
    }

    private fun cancelPending() {
        pendingTap?.let { main.removeCallbacks(it) }
        holdCheck?.let { main.removeCallbacks(it) }
        pendingTap = null
        holdCheck = null
    }
}
