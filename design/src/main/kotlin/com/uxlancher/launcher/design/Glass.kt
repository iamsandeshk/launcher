package com.uxlancher.launcher.design

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import kotlin.math.roundToInt

/** Holds a recording of what is behind the glass. Recorded once per frame on the GPU; no pixels are copied. */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    internal var ready by mutableStateOf(false)
}

data class GlassConfig(val enabled: Boolean = true, val blur: Float = 18f, val refraction: Float = 0.6f, /** 0 is clear, 0.5 as designed, 1 milky. */ val milk: Float = 0.5f) {
    fun tint(c: Color) = c.copy(alpha = (c.alpha * if (milk < 0.5f) 0.35f + milk * 1.3f else 0.4f + milk * 1.2f).coerceIn(0f, 0.92f))
}

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlass = compositionLocalOf { GlassConfig() }

@Composable fun rememberBackdrop(): Backdrop { val l = rememberGraphicsLayer(); return remember(l) { Backdrop(l) } }

/** Marks the content which glass surfaces bend and blur. Glass must be drawn outside this node. */
fun Modifier.backdropSource(b: Backdrop) = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record(size = size.toIntSize()) { this@drawWithContent.drawContent() }
        b.ready = true
        drawLayer(b.layer)
    }

enum class GlassLevel { REFRACT, BLUR, TINT }

fun glassLevel(config: GlassConfig, hasBackdrop: Boolean, sdk: Int = Build.VERSION.SDK_INT) = when {
    !config.enabled || !hasBackdrop -> GlassLevel.TINT
    sdk >= 33 -> GlassLevel.REFRACT
    sdk >= 31 -> GlassLevel.BLUR
    else -> GlassLevel.TINT
}

/**
 * Liquid Glass. Android 13+: an AGSL lens bends the backdrop near the rim, splits colours slightly and adds a specular
 * edge. Android 12: blur only. Older versions, or no backdrop: a translucent gradient with a bright rim.
 */
@Composable
fun Modifier.liquidGlass(radius: Dp, tint: Color = LocalUx.current.glassTint, edge: Color = LocalUx.current.glassEdge): Modifier {
    val backdrop = LocalBackdrop.current
    val config = LocalGlass.current
    val shape = RoundedCornerShape(radius)
    val level = glassLevel(config, backdrop != null)
    val rim = Brush.linearGradient(listOf(edge, edge.copy(alpha = edge.alpha * 0.12f), edge.copy(alpha = edge.alpha * 0.45f)))
    val dark = LocalUx.current.dark
    if (level == GlassLevel.TINT || backdrop == null) {
        val solid = if (config.enabled) tint.copy(alpha = (config.tint(tint).alpha + 0.22f).coerceAtMost(0.94f)) else tint.copy(alpha = 0.94f)
        return this.clip(shape).background(Brush.verticalGradient(listOf(solid.copy(alpha = (solid.alpha + 0.06f).coerceAtMost(1f)), solid))).border(0.75.dp, rim, shape)
    }
    val layer = rememberGraphicsLayer()
    val density = LocalDensity.current
    val radiusPx = with(density) { radius.toPx() }
    val blurPx = with(density) { config.blur.dp.toPx() / 2 }
    val px = density.density
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var at by remember { mutableStateOf(Offset.Zero) }
    val effects = remember { EffectCache() }
    return this
        .onGloballyPositioned { coords = it; at = it.positionInRoot() }
        .clip(shape)
        .drawWithContent {
            if (backdrop.ready && size.width >= 1f && size.height >= 1f) {
                // Reading `at` redraws the glass whenever it is placed somewhere else. The live position is more exact:
                // parents may also be moved by graphicsLayer, without a new layout pass.
                val placed = at
                val pos = coords?.takeIf { it.isAttached }?.positionInRoot() ?: placed
                val shift = backdrop.origin - pos
                layer.record(size = IntSize(size.width.roundToInt(), size.height.roundToInt())) { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
                layer.renderEffect = effects.get(level, size, radiusPx.coerceAtMost(size.minDimension / 2), blurPx, config.refraction, px, dark)
                drawLayer(layer)
            }
            drawRect(config.tint(tint))
            drawContent()
        }
        .border(0.75.dp, rim, shape)
}

private class EffectCache {
    private var key: List<Any>? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null
    fun get(level: GlassLevel, size: Size, r: Float, blur: Float, refraction: Float, density: Float, dark: Boolean): androidx.compose.ui.graphics.RenderEffect? {
        val k = listOf(level, size, r, blur, refraction, dark)
        if (k == key) return effect
        key = k
        effect = when {
            Build.VERSION.SDK_INT >= 33 && level == GlassLevel.REFRACT -> LiquidShader.effect(size, r, blur, refraction, density, dark)
            Build.VERSION.SDK_INT >= 31 && blur > 0f -> RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP).asComposeRenderEffect()
            else -> null
        }
        return effect
    }
}

@RequiresApi(33)
object LiquidShader {
    const val SOURCE = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bend;
uniform float rim;
uniform float light;

float sdf(float2 p) {
    float2 q = abs(p - size * 0.5) - size * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}
half4 main(float2 p) {
    float d = sdf(p);
    float2 e = float2(1.0, 0.0);
    float2 g = float2(sdf(p + e.xy) - sdf(p - e.xy), sdf(p + e.yx) - sdf(p - e.yx));
    float2 n = g / max(length(g), 0.0001);
    // 0 in the flat middle, 1 at the rim; squared so the lens has a rounded bevel.
    float t = clamp(1.0 + d / rim, 0.0, 1.0);
    float lens = t * t;
    float2 off = -n * lens * bend;
    float2 lo = float2(0.5);
    float2 hi = size - 0.5;
    half4 c = content.eval(clamp(p + off, lo, hi));
    // A little dispersion, only where the glass is steep.
    c.r = content.eval(clamp(p + off * 1.12, lo, hi)).r;
    c.b = content.eval(clamp(p + off * 0.88, lo, hi)).b;
    // Light from the top left, and a weaker bounce at the opposite edge.
    float s = dot(n, normalize(float2(-0.6, -0.8)));
    float spec = pow(t, 6.0) * (pow(max(s, 0.0), 2.0) * 0.55 + pow(max(-s, 0.0), 3.0) * 0.22);
    float sheen = (1.0 - p.y / size.y) * 0.05;
    c.rgb += half3((spec + sheen) * light) * c.a;
    return clamp(c, half4(0.0), half4(half3(c.a), c.a));
}
"""
    fun effect(size: Size, radius: Float, blur: Float, refraction: Float, density: Float, dark: Boolean): androidx.compose.ui.graphics.RenderEffect {
        val s = RuntimeShader(SOURCE)
        s.setFloatUniform("size", size.width, size.height)
        s.setFloatUniform("radius", radius)
        s.setFloatUniform("bend", refraction * 34f * density)
        s.setFloatUniform("rim", (18f * density).coerceAtMost(size.minDimension / 2).coerceAtLeast(1f))
        s.setFloatUniform("light", if (dark) 0.6f else 1f)
        val lens = RenderEffect.createRuntimeShaderEffect(s, "content")
        val out = if (blur > 0f) RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)) else lens
        return out.asComposeRenderEffect()
    }
}
