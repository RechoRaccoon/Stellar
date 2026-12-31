package com.mediaviewer.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

// v4 glass on Android 13 and up (AGSL). The shader is compiled once; each
// effect takes a copy of its uniforms as it's made, so the one shader is
// reused for every panel.
private object AgslLiquid {
    @get:RequiresApi(33)
    val shader: RuntimeShader by lazy { RuntimeShader(LiquidGlass.SHADER) }
}

internal actual fun liquidShaderSupported(): Boolean = Build.VERSION.SDK_INT >= 33

internal actual fun liquidGlassEffect(
    width: Float, height: Float, corner: Float, edge: Float, bend: Float,
    tint: Color, tintAlpha: Float, dim: Float, blur: Float, edges: GlassEdges, light: GlassLight
): RenderEffect? {
    if (Build.VERSION.SDK_INT < 33) return null
    val s = AgslLiquid.shader
    s.setFloatUniform("size", width, height)
    s.setFloatUniform("radius", corner)
    s.setFloatUniform("edge", edge)
    s.setFloatUniform("strength", bend)
    s.setFloatUniform("tint", tint.red, tint.green, tint.blue, tintAlpha)
    s.setFloatUniform("dim", dim)
    s.setFloatUniform("edges", edges.code)
    s.setFloatUniform("light", light.code)
    val lens = android.graphics.RenderEffect.createRuntimeShaderEffect(s, "content")
    val effect = if (blur > 0f) android.graphics.RenderEffect.createChainEffect(
        lens, android.graphics.RenderEffect.createBlurEffect(blur, blur, android.graphics.Shader.TileMode.CLAMP)
    ) else lens
    return effect.asComposeRenderEffect()
}
