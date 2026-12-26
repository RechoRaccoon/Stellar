package com.mediaviewer.vrm

/**
 * v3 VRM Cam's view cycle. Avatar is the normal page; Overlay puts the
 * live selfie behind a transparent avatar; Debug is the live selfie with
 * tracking landmarks. Tracking and recording keep running in every view.
 */
enum class VrmCamView(val label: String) {
    AVATAR("Avatar"),
    OVERLAY("Overlay"),
    DEBUG("Debug");

    val showsCamera: Boolean get() = this != AVATAR
    val showsAvatar: Boolean get() = this != DEBUG
    val transparentAvatar: Boolean get() = this == OVERLAY
    val showsLandmarks: Boolean get() = this == DEBUG

    fun next(): VrmCamView = entries[(ordinal + 1) % entries.size]
}
