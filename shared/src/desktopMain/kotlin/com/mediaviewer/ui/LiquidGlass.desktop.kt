package com.mediaviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

// v4 glass through Skia: the shader is compiled once, for the whole app.
private val liquid: RuntimeEffect? by lazy { runCatching { RuntimeEffect.makeForShader(LiquidGlass.SHADER) }.getOrNull() }

internal actual fun liquidShaderSupported(): Boolean = liquid != null

internal actual fun liquidGlassEffect(
    width: Float, height: Float, corner: Float, edge: Float, bend: Float,
    tint: Color, tintAlpha: Float, dim: Float, blur: Float, edges: GlassEdges, light: GlassLight
): RenderEffect? {
    val effect = liquid ?: return null
    val b = RuntimeShaderBuilder(effect)
    b.uniform("size", width, height)
    b.uniform("radius", corner)
    b.uniform("edge", edge)
    b.uniform("strength", bend)
    b.uniform("tint", tint.red, tint.green, tint.blue, tintAlpha)
    b.uniform("dim", dim)
    b.uniform("edges", edges.code)
    b.uniform("light", light.code)
    // (Only the panel's own area. Clamped without one, Skia blurs as much as
    // the whole screen for every panel.)
    val area = IRect.makeWH(kotlin.math.ceil(width).toInt(), kotlin.math.ceil(height).toInt())
    val under = if (blur > 0f) ImageFilter.makeBlur(blur, blur, FilterTileMode.CLAMP, null, area) else null
    return ImageFilter.makeRuntimeShader(b, "content", under).asComposeRenderEffect()
}
