package com.mediaviewer.editor

import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri

/**
 * On-device media work for the Editor: reading a picked file, exporting the
 * timeline, and handing the finished file to a save path. Each platform uses
 * its own decoder and encoder; nothing is sent off the device.
 */
expect object EditorEngine {
    suspend fun probe(context: PlatformContext, uri: PlatformUri): MediaProbe

    /**
     * Renders [timeline] into a file in the app's cache and returns its path.
     * [onProgress] is 0–1. Throws if the timeline is empty or encoding fails.
     */
    suspend fun export(
        context: PlatformContext,
        timeline: EditorTimeline,
        settings: ExportSettings,
        onProgress: (Float) -> Unit,
    ): String

    fun readExport(path: String): ByteArray

    /** A URL the feed's player can open for [source] (a clip's [EditorClip.source]). */
    fun playable(source: String): String
}
