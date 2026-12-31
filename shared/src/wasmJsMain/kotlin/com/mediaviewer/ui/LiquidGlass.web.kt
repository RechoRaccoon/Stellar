package com.mediaviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect

// (The web has no live glass at all: see LiteGlass.)
internal actual fun liquidShaderSupported(): Boolean = false

internal actual fun liquidGlassEffect(
    width: Float, height: Float, corner: Float, edge: Float, bend: Float,
    tint: Color, tintAlpha: Float, dim: Float, blur: Float, edges: GlassEdges, light: GlassLight
): RenderEffect? = null
