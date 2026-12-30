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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** Built-in wallpapers are drawn by code: no image files, any screen size, light and dark. */
enum class Preset(val title: String, val light: List<Color>, val dark: List<Color>, val style: Style) {
    FROST("Frost", listOf(Color(0xFFD2D5DE), Color(0xFFC3C7D3), Color(0xFFA5AAC1), Color(0xFF8D9CB9)), listOf(Color(0xFF262932), Color(0xFF1D212D), Color(0xFF171D30), Color(0xFF101A33)), Style.MIST),
    SKY("Clear sky", listOf(Color(0xFFDDF9FF), Color(0xFFD5EDFF), Color(0xFFCFDDFF)), listOf(Color(0xFF0C2230), Color(0xFF11213C), Color(0xFF171B3E)), Style.ORBS),
    DUNES("Dunes", listOf(Color(0xFFF7E9DD), Color(0xFFEBC9B2), Color(0xFFC98F78)), listOf(Color(0xFF2A1E22), Color(0xFF3B2630), Color(0xFF53303A)), Style.HILLS),
    TIDE("Tide", listOf(Color(0xFFE3F4EF), Color(0xFFA9D8D3), Color(0xFF5E9FAE)), listOf(Color(0xFF0B1D22), Color(0xFF10303A), Color(0xFF174755)), Style.HILLS),
    BLOOM("Bloom", listOf(Color(0xFFFBE6F0), Color(0xFFE6D3F7), Color(0xFFC3CBF6)), listOf(Color(0xFF26162A), Color(0xFF231B3D), Color(0xFF192549)), Style.ORBS),
    PLAIN("Paper", listOf(Color(0xFFFFFFFF), Color(0xFFF4F5F8)), listOf(Color(0xFF0C0D11), Color(0xFF14161C)), Style.NONE);

    enum class Style { MIST, ORBS, HILLS, NONE }
    val id get() = "preset:" + name.lowercase()
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

object WallpaperFiles {
    private fun file(c: Context) = File(c.filesDir, "wallpaper.webp")
    fun load(c: Context): ImageBitmap? = runCatching { ImageDecoder28.decodeFile(file(c)) }.getOrNull()

    /** Copies the picked photo in at no more than about 1.3 screens, so a 100 MP picture costs no more than a small one. */
    suspend fun import(c: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val m = c.resources.displayMetrics
        val limit = (max(m.widthPixels, m.heightPixels) * 1.3f).toInt()
        val bmp = try { ImageDecoder28.decode(c, uri, limit) } catch (e: IOException) { null } catch (e: SecurityException) { null } ?: return@withContext false
        val tmp = File(c.filesDir, "wallpaper.tmp")
        val ok = runCatching { tmp.outputStream().use { @Suppress("DEPRECATION") bmp.compress(Bitmap.CompressFormat.WEBP, 92, it) } }.getOrDefault(false)
        ok && tmp.renameTo(file(c))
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
    if (id == "photo") {
        val ctx = LocalContext.current
        val img by produceState<ImageBitmap?>(null, version) { value = withContext(Dispatchers.IO) { WallpaperFiles.load(ctx) } }
        val shader = remember { if (Build.VERSION.SDK_INT >= 33) DepthShader() else null }
        Box(modifier.fillMaxSize()) {
            val i = img
            if (i == null) PresetView(Preset.FROST, dark, scroll, tilt, depth)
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
    } else if (id != "system") PresetView(preset ?: Preset.FROST, dark, scroll, tilt, depth, modifier)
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
    val c = if (dark) p.dark else p.light
    // Frost follows Material You when dynamic colour is on.
    val ux = LocalUx.current
    val colors = if (p == Preset.FROST && ux.skyTop != (if (dark) DarkUx else LightUx).skyTop) listOf(ux.skyTop, ux.skyMid, ux.skyBottom) else c
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(colors))
        val s = scroll() - 0.5f; val t = tilt()
        fun layer(z: Float) = if (depth) Offset((-s * 0.16f + t.x * 0.05f) * z * size.width, t.y * 0.03f * z * size.height) else Offset(-s * 0.08f * size.width + t.x * 0.03f * size.width, 0f)
        when (p.style) {
            Preset.Style.NONE -> Unit
            Preset.Style.MIST -> {
                orb(Offset(0.12f, 0.70f), 0.75f, colors.last().copy(alpha = if (dark) 0.35f else 0.30f), layer(0.5f))
                orb(Offset(0.95f, 0.18f), 0.62f, Color.White.copy(alpha = if (dark) 0.05f else 0.34f), layer(0.8f))
                orb(Offset(0.05f, 0.78f), 0.45f, Color(0xFFC9B8E0).copy(alpha = if (dark) 0.10f else 0.30f), layer(1.3f))
            }
            Preset.Style.ORBS -> {
                orb(Offset(0.2f, 0.2f), 0.7f, Color.White.copy(alpha = if (dark) 0.06f else 0.6f), layer(0.4f))
                orb(Offset(0.85f, 0.55f), 0.6f, lerp(colors.last(), Color(0xFF7FA6FF), 0.4f).copy(alpha = 0.5f), layer(0.9f))
                orb(Offset(0.25f, 0.9f), 0.5f, lerp(colors.first(), Color(0xFFFF9BD0), 0.35f).copy(alpha = 0.45f), layer(1.5f))
            }
            Preset.Style.HILLS -> {
                orb(Offset(0.72f, 0.26f), 0.22f, Color.White.copy(alpha = if (dark) 0.18f else 0.8f), layer(0.3f))
                for (i in 0..3) hill(0.56f + i * 0.11f, 0.05f + i * 0.008f, i * 1.7f, lerp(colors[1], lerp(colors.last(), Color.Black, 0.25f), i / 3f), layer(0.6f + i * 0.55f))
            }
        }
    }
}

private fun DrawScope.orb(c: Offset, r: Float, color: Color, o: Offset) {
    val center = Offset(c.x * size.width, c.y * size.height) + o
    val radius = r * size.width
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
}

private fun DrawScope.hill(y: Float, amp: Float, phase: Float, color: Color, o: Offset) {
    val path = Path()
    val steps = 24
    path.moveTo(-size.width * 0.3f, size.height * 1.2f)
    for (i in 0..steps) {
        val f = -0.3f + 1.6f * i / steps
        path.lineTo(f * size.width + o.x, (y + amp * sin(f * PI.toFloat() * 1.6f + phase)) * size.height + o.y)
    }
    path.lineTo(size.width * 1.3f, size.height * 1.2f); path.close()
    drawPath(path, Brush.verticalGradient(listOf(color, lerp(color, Color.Black, 0.12f)), y * size.height, size.height))
}
