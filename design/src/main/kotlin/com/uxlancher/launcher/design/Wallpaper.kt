package com.uxlancher.launcher.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** Built-in wallpapers are drawn by code: no image files, any screen size, light and dark. */
enum class Preset(val title: String, val light: List<Color>, val dark: List<Color>, val style: Style) {
    SILK("Silk", listOf(Color(0xFFBCD6FF), Color(0xFFD3D0FF), Color(0xFFF3CFEA), Color(0xFFFFD9C7)), listOf(Color(0xFF0A1030), Color(0xFF16154A), Color(0xFF2C1748), Color(0xFF3A1A3C)), Style.SILK),
    SKY("Clear sky", listOf(Color(0xFFDDF9FF), Color(0xFFD5EDFF), Color(0xFFCFDDFF)), listOf(Color(0xFF0C2230), Color(0xFF11213C), Color(0xFF171B3E)), Style.ORBS),
    DUNES("Dunes", listOf(Color(0xFFF7E9DD), Color(0xFFEBC9B2), Color(0xFFC98F78)), listOf(Color(0xFF2A1E22), Color(0xFF3B2630), Color(0xFF53303A)), Style.HILLS),
    TIDE("Tide", listOf(Color(0xFFE3F4EF), Color(0xFFA9D8D3), Color(0xFF5E9FAE)), listOf(Color(0xFF0B1D22), Color(0xFF10303A), Color(0xFF174755)), Style.HILLS),
    BLOOM("Bloom", listOf(Color(0xFFFBE6F0), Color(0xFFE6D3F7), Color(0xFFC3CBF6)), listOf(Color(0xFF26162A), Color(0xFF231B3D), Color(0xFF192549)), Style.ORBS),
    AURORA("Aurora", listOf(Color(0xFFE2F6F0), Color(0xFFD5E3FA), Color(0xFFE6D8F8)), listOf(Color(0xFF07161D), Color(0xFF0B1B2C), Color(0xFF1B1636)), Style.RIBBONS),
    LAGOON("Liquid", listOf(Color(0xFFCFE3FF), Color(0xFFB9CBF8), Color(0xFFD9C2F2)), listOf(Color(0xFF0B1230), Color(0xFF121A42), Color(0xFF24174A)), Style.DROPS),
    MIDNIGHT("Midnight", listOf(Color(0xFF2A3150), Color(0xFF1B2140), Color(0xFF10142B)), listOf(Color(0xFF070A16), Color(0xFF090D1E), Color(0xFF0C1026)), Style.STARS),
    BLACK("Black", listOf(Color.Black, Color.Black), listOf(Color.Black, Color.Black), Style.NONE),
    PLAIN("Paper", listOf(Color(0xFFFFFFFF), Color(0xFFF4F5F8)), listOf(Color(0xFF0C0D11), Color(0xFF14161C)), Style.NONE);

    enum class Style { SILK, ORBS, HILLS, RIBBONS, DROPS, STARS, NONE }
    /** Dark in both themes, so text on it is always white. */
    val night get() = style == Style.STARS || this == BLACK
    val id get() = "preset:" + name.lowercase()
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

object WallpaperFiles {
    /** "photo" is the usual picture; "photo:work" belongs to one focus mode. */
    private fun file(c: Context, id: String) = File(c.filesDir, id.removePrefix("photo").filter { it.isLetterOrDigit() }.let { if (it.isEmpty()) "wallpaper.webp" else "wallpaper-$it.webp" })
    fun isPhoto(id: String) = id == "photo" || id.startsWith("photo:")
    fun exists(c: Context, id: String = "photo") = file(c, id).exists()
    fun delete(c: Context, id: String) { file(c, id).delete() }
    /** The photo at about [px] pixels, in ordinary memory. */
    internal fun small(c: Context, id: String, px: Int): Bitmap? = runCatching {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; val path = file(c, id).path; android.graphics.BitmapFactory.decodeFile(path, o)
        var n = 1; while (minOf(o.outWidth, o.outHeight) / (n * 2) >= px) n *= 2
        android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = n })
    }.getOrNull()
    fun load(c: Context, id: String = "photo"): ImageBitmap? = runCatching { ImageDecoder28.decodeFile(file(c, id)) }.getOrNull()

    /** Copies the picked photo in at no more than about 1.3 screens, so a 100 MP picture costs no more than a small one. */
    suspend fun import(c: Context, uri: Uri, id: String = "photo"): Boolean = withContext(Dispatchers.IO) {
        val m = c.resources.displayMetrics
        val limit = (max(m.widthPixels, m.heightPixels) * 1.3f).toInt()
        val bmp = try { ImageDecoder28.decode(c, uri, limit) } catch (e: IOException) { null } catch (e: SecurityException) { null } ?: return@withContext false
        val tmp = File(c.filesDir, "wallpaper.tmp")
        val ok = runCatching { tmp.outputStream().use { @Suppress("DEPRECATION") bmp.compress(Bitmap.CompressFormat.WEBP, 92, it) } }.getOrDefault(false)
        ok && tmp.renameTo(file(c, id))
    }
}

private object ImageDecoder28 {
    fun decodeFile(f: File): ImageBitmap? = if (!f.exists()) null else
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)).asImageBitmap()
        else android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap()

    fun decode(c: Context, uri: Uri, limit: Int): Bitmap? = if (Build.VERSION.SDK_INT >= 28)
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = max(info.size.width, info.size.height)
            if (big > limit) d.setTargetSize((info.size.width.toLong() * limit / big).toInt().coerceAtLeast(1), (info.size.height.toLong() * limit / big).toInt().coerceAtLeast(1))
        }
    else {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= limit) s *= 2
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }) }
    }
}

/** Device tilt in -1..1, smoothed. The sensor runs only while [active] and at UI rate; it is off when home is covered. */
@Composable
fun rememberTilt(active: Boolean): State<Offset> {
    val ctx = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(active) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        if (!active || sm == null || sensor == null) return@DisposableEffect onDispose { }
        val l = object : SensorEventListener {
            private val m = FloatArray(9); private val o = FloatArray(3); private var base: Offset? = null
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(m, e.values); SensorManager.getOrientation(m, o)
                val now = Offset(o[2], o[1])
                // The neutral pose drifts towards how the phone is actually held.
                val b = (base ?: now).let { it + (now - it) * 0.01f }; base = b
                val t = Offset(((now.x - b.x) / 0.5f).coerceIn(-1f, 1f), ((now.y - b.y) / 0.5f).coerceIn(-1f, 1f))
                val next = tilt.value + (t - tilt.value) * 0.18f
                if ((next - tilt.value).getDistanceSquared() > 1e-6f) tilt.value = next
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }
    return tilt
}

/**
 * [scroll] is the page position in 0..1. With [depth], near layers move further than far ones; on Android 13+ photos are
 * also bent by an estimated depth field.
 */
@Composable
fun WallpaperView(id: String, modifier: Modifier = Modifier, version: Int = 0, scroll: () -> Float = { 0.5f }, tilt: () -> Offset = { Offset.Zero }, depth: Boolean = true) {
    val dark = LocalUx.current.dark
    val preset = Preset.of(id)
    if (WallpaperFiles.isPhoto(id)) {
        val ctx = LocalContext.current
        val img by produceState<ImageBitmap?>(null, version, id) { value = withContext(Dispatchers.IO) { WallpaperFiles.load(ctx, id) } }
        val shader = remember { if (Build.VERSION.SDK_INT >= 33) DepthShader() else null }
        Box(modifier.fillMaxSize()) {
            val i = img
            if (i == null) PresetView(Preset.SILK, dark, scroll, tilt, depth)
            else Image(i, null, Modifier.fillMaxSize().graphicsLayer {
                val s = scroll() - 0.5f; val t = tilt()
                scaleX = 1.12f; scaleY = 1.12f
                val lens = depth && shader != null && Build.VERSION.SDK_INT >= 33
                val k = if (lens) 0.5f else 1f
                translationX = (-s * 0.08f + t.x * 0.025f) * size.width * k
                translationY = t.y * 0.02f * size.height * k
                renderEffect = if (lens && Build.VERSION.SDK_INT >= 33) shader!!.effect(size, Offset(-s * 0.06f + t.x * 0.03f, t.y * 0.025f)) else null
            }, contentScale = ContentScale.Crop)
        }
    } else if (id != "system") PresetView(preset ?: Preset.SILK, dark, scroll, tilt, depth, modifier)
}

internal const val DEPTH_SHADER = """
uniform shader img;
uniform float2 size;
uniform float2 shift;
half4 main(float2 p) {
    float2 uv = p / size;
    // No depth sensor: lower parts of a photo are usually nearer, and so are saturated or contrasty subjects.
    half3 c = img.eval(p).rgb;
    float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    float near = smoothstep(0.15, 1.0, uv.y) * 0.75 + sat * 0.25;
    return img.eval(clamp(p - shift * size * near, float2(0.5), size - 0.5));
}"""

@RequiresApi(33)
private class DepthShader {
    private val s = RuntimeShader(DEPTH_SHADER)
    fun effect(size: Size, shift: Offset): androidx.compose.ui.graphics.RenderEffect {
        s.setFloatUniform("size", size.width, size.height); s.setFloatUniform("shift", shift.x, shift.y)
        return RenderEffect.createRuntimeShaderEffect(s, "img").asComposeRenderEffect()
    }
}

@Composable
private fun PresetView(p: Preset, dark: Boolean, scroll: () -> Float, tilt: () -> Offset, depth: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) { paint(p, dark, scroll() - 0.5f, tilt(), depth) }
}

/** The whole picture. Also used to paint the tiny copy for [rememberFrost]. */
internal fun DrawScope.paint(p: Preset, dark: Boolean, s: Float = 0f, t: Offset = Offset.Zero, depth: Boolean = true) {
    val c = if (dark) p.dark else p.light
    drawRect(Brush.verticalGradient(c))
    fun layer(z: Float) = if (depth) Offset((-s * 0.16f + t.x * 0.05f) * z * size.width, t.y * 0.03f * z * size.height) else Offset(-s * 0.08f * size.width + t.x * 0.03f * size.width, 0f)
    when (p.style) {
        Preset.Style.NONE -> Unit
        Preset.Style.SILK -> {
            val k = if (dark) 0.62f else 1f
            orb(Offset(0.88f, 0.10f), 0.75f, Color.White.copy(alpha = if (dark) 0.07f else 0.70f), layer(0.3f)); orb(Offset(0.05f, 0.40f), 0.70f, Color(0xFF7FB2FF).copy(alpha = 0.40f * k), layer(0.4f))
            fold(0.30f, 0.055f, 0.2f, 0.34f, Color(0xFF6FA8FF), Color(0xFFA58BFF), 0.42f * k, layer(0.5f)); fold(0.42f, 0.070f, 1.5f, 0.32f, Color(0xFF9C86FF), Color(0xFFFF9BD2), 0.46f * k, layer(0.8f))
            fold(0.57f, 0.060f, 2.9f, 0.32f, Color(0xFFFF93C4), Color(0xFFFFB38A), 0.52f * k, layer(1.1f)); fold(0.73f, 0.065f, 4.1f, 0.40f, Color(0xFF7D9BFF), Color(0xFFC08BFF), 0.50f * k, layer(1.5f))
        }
        Preset.Style.ORBS -> {
            orb(Offset(0.2f, 0.2f), 0.7f, Color.White.copy(alpha = if (dark) 0.06f else 0.6f), layer(0.4f))
            orb(Offset(0.85f, 0.55f), 0.6f, lerp(c.last(), Color(0xFF7FA6FF), 0.4f).copy(alpha = 0.5f), layer(0.9f))
            orb(Offset(0.25f, 0.9f), 0.5f, lerp(c.first(), Color(0xFFFF9BD0), 0.35f).copy(alpha = 0.45f), layer(1.5f))
        }
        Preset.Style.RIBBONS -> {
            val glow = if (dark) 0.55f else 0.75f
            ribbon(0.24f, 0.10f, 0.4f, Color(0xFF5FE0B8).copy(alpha = 0.34f * glow), layer(0.5f)); ribbon(0.36f, 0.12f, 1.9f, Color(0xFF5BB8F5).copy(alpha = 0.40f * glow), layer(0.9f)); ribbon(0.52f, 0.09f, 3.1f, Color(0xFFB48BF2).copy(alpha = 0.42f * glow), layer(1.4f))
        }
        Preset.Style.DROPS -> {
            drop(Offset(0.80f, 0.16f), 0.30f, Color(0xFF7FA8FF), layer(0.5f)); drop(Offset(0.12f, 0.36f), 0.22f, Color(0xFFF3A6D8), layer(0.8f)); drop(Offset(0.72f, 0.58f), 0.38f, Color(0xFF9B8CFA), layer(1.1f)); drop(Offset(0.22f, 0.86f), 0.30f, Color(0xFF6FD6E8), layer(1.6f))
        }
        Preset.Style.STARS -> {
            orb(Offset(0.8f, 0.2f), 0.7f, Color(0xFF6F7FD8).copy(alpha = 0.22f), layer(0.4f)); orb(Offset(0.1f, 0.9f), 0.8f, Color(0xFF7A4FB0).copy(alpha = 0.16f), layer(0.7f))
            // Fixed positions from a small pattern: no flicker, nothing to store.
            for (i in 0 until 70) { val z = 0.4f + (i % 5) * 0.25f; drawCircle(Color.White.copy(alpha = 0.18f + (i * 37 % 50) / 100f), (0.7f + (i % 4) * 0.4f).dp.toPx(), Offset((i * 0.75488f) % 1f * size.width, (i * 0.56984f + 0.013f * (i % 7)) % 1f * size.height) + layer(z)) }
        }
        Preset.Style.HILLS -> {
            orb(Offset(0.72f, 0.26f), 0.22f, Color.White.copy(alpha = if (dark) 0.18f else 0.8f), layer(0.3f))
            for (i in 0..3) hill(0.56f + i * 0.11f, 0.05f + i * 0.008f, i * 1.7f, lerp(c[1], lerp(c.last(), Color.Black, 0.25f), i / 3f), layer(0.6f + i * 0.55f))
        }
    }
}

private fun DrawScope.orb(c: Offset, r: Float, color: Color, o: Offset) {
    val center = Offset(c.x * size.width, c.y * size.height) + o
    val radius = r * size.width
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
}

/** One fold of cloth: colour that fades out below, and a bright line where the light catches its edge. */
private fun DrawScope.fold(y: Float, amp: Float, phase: Float, thick: Float, from: Color, to: Color, a: Float, o: Offset) {
    val edge = Path(); val body = Path(); val steps = 96; val left = -0.3f * size.width; val right = 1.3f * size.width
    fun top(f: Float) = (y + amp * sin(f * PI.toFloat() * 1.5f + phase) + amp * 0.35f * sin(f * PI.toFloat() * 3.1f + phase * 1.7f)) * size.height + o.y
    for (i in 0..steps) { val f = -0.3f + 1.6f * i / steps; val x = f * size.width + o.x; if (i == 0) { edge.moveTo(x, top(f)); body.moveTo(x, top(f)) } else { edge.lineTo(x, top(f)); body.lineTo(x, top(f)) } }
    val low = (y + thick) * size.height; body.lineTo(right + o.x, low + size.height * 0.1f); body.lineTo(left + o.x, low + size.height * 0.1f); body.close()
    val high = (y - amp * 1.35f) * size.height + o.y
    // Two passes give colour across and a fade down without an extra layer.
    drawPath(body, Brush.verticalGradient(0f to from.copy(alpha = a), 0.45f to from.copy(alpha = a * 0.35f), 1f to from.copy(alpha = 0f), startY = high, endY = low)); drawPath(body, Brush.radialGradient(listOf(to.copy(alpha = a), to.copy(alpha = 0f)), Offset(size.width * 0.95f, high + size.height * 0.06f), size.width * 0.95f))
    drawPath(edge, Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = a * 1.3f), Color.White.copy(alpha = a * 0.3f), Color.White.copy(alpha = a), Color.White.copy(alpha = 0f)), 0f, size.width), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
}

private fun DrawScope.ribbon(y: Float, amp: Float, phase: Float, color: Color, o: Offset) {
    val path = Path(); val steps = 96; val thick = 0.26f
    fun top(f: Float) = (y + amp * sin(f * PI.toFloat() * 1.8f + phase)) * size.height + o.y
    for (i in 0..steps) { val f = -0.3f + 1.6f * i / steps; if (i == 0) path.moveTo(f * size.width + o.x, top(f)) else path.lineTo(f * size.width + o.x, top(f)) }
    for (i in steps downTo 0) { val f = -0.3f + 1.6f * i / steps; path.lineTo(f * size.width + o.x, top(f) + thick * size.height * (0.8f + 0.2f * sin(f * 5f + phase))) }
    path.close(); drawPath(path, Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), (y - amp) * size.height, (y + amp + thick) * size.height))
}

/** A drop of glass: a shaded ball with a bright edge at the top left. */
private fun DrawScope.drop(c: Offset, r: Float, color: Color, o: Offset) {
    val center = Offset(c.x * size.width, c.y * size.height) + o; val radius = r * size.width
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.18f), color.copy(alpha = 0.55f)), center - Offset(radius, radius) * 0.25f, radius * 1.3f), radius, center)
    drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent, Color.White.copy(alpha = 0.22f)), center - Offset(radius, radius), center + Offset(radius, radius)), radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), center - Offset(radius, radius) * 0.45f, radius * 0.5f), radius * 0.5f, center - Offset(radius, radius) * 0.45f)
}

private fun DrawScope.hill(y: Float, amp: Float, phase: Float, color: Color, o: Offset) {
    val path = Path()
    val steps = 96
    path.moveTo(-size.width * 0.3f, size.height * 1.2f)
    for (i in 0..steps) {
        val f = -0.3f + 1.6f * i / steps
        path.lineTo(f * size.width + o.x, (y + amp * sin(f * PI.toFloat() * 1.6f + phase)) * size.height + o.y)
    }
    path.lineTo(size.width * 1.3f, size.height * 1.2f); path.close()
    drawPath(path, Brush.verticalGradient(listOf(color, lerp(color, Color.Black, 0.12f)), y * size.height, size.height))
}
