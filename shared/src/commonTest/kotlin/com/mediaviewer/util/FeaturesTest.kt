package com.mediaviewer.util

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeaturesTest {
    @Test
    fun vrmCamAndEditorStayOff() {
        assertFalse(Features.VRM_CAM_ENABLED)
        assertFalse(Features.EDITOR_ENABLED)
        assertFalse(Features.themeSlotShown("vrmcam"))
        assertFalse(Features.themeSlotShown("editor"))
        assertTrue(Features.themeSlotShown("home"))
    }
}
