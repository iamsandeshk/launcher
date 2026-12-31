package com.uxlancher.launcher.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.roundToInt

/** The wallpaper as frosted glass for whole screens, or null when Android draws the wallpaper and the launcher cannot see it. */
val LocalFrost = compositionLocalOf<ImageBitmap?> { null }

/**
 * A tiny blurred copy of the wallpaper [id]. Stretching it over the screen costs no more than a plain picture, unlike a live
 * blur, so a drawer full of icons still scrolls smoothly, and it works on every Android version. It is painted from the
 * wallpaper itself in ordinary memory; nothing is read back from the graphics chip.
 */
@Composable
fun rememberFrost(id: String, version: Int = 0): ImageBitmap? {
    val ctx = LocalContext.current; val dark = LocalUx.current.dark
    return produceState<ImageBitmap?>(null, id, version, dark) { value = if (id == "system") null else withContext(Dispatchers.Default) { runCatching { Frost.of(ctx, id, dark) }.getOrNull() } }.value
}

object Frost {
    const val W = 36; const val H = 72
    fun of(c: Context, id: String, dark: Boolean): ImageBitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val photo = if (WallpaperFiles.isPhoto(id)) WallpaperFiles.small(c, id, W * 2) else null
        if (photo != null) {
            // The middle of the photo, as the screen shows it.
            val k = maxOf(W / photo.width.toFloat(), H / photo.height.toFloat()); val w = photo.width * k; val h = photo.height * k
            android.graphics.Canvas(out).drawBitmap(photo, null, RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        } else CanvasDrawScope().draw(Density(0.1f), LayoutDirection.Ltr, Canvas(out.asImageBitmap()), Size(W.toFloat(), H.toFloat())) { paint(Preset.of(id) ?: Preset.SILK, dark) }
        val px = IntArray(W * H); out.getPixels(px, 0, W, 0, 0, W, H); out.setPixels(soften(px, dark), 0, W, 0, 0, W, H); return out.asImageBitmap()
    }
    private fun lin(c: Int) = (c / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    fun luminance(p: Int) = 0.2126 * lin(p shr 16 and 255) + 0.7152 * lin(p shr 8 and 255) + 0.0722 * lin(p and 255)
    private fun mix(p: Int, to: Int, t: Float): Int { fun ch(s: Int): Int = ((p shr s and 255) * (1 - t) + (to shr s and 255) * t).roundToInt()
        return (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0) }

    /** Blurs, then mixes with white or near-black until text is readable on it, whatever the picture is. */
    fun soften(px: IntArray, dark: Boolean): IntArray {
        var a = px; repeat(3) { a = blur(a, 4) }
        val to = if (dark) 0x0E1016 else 0xFFFFFF
        return IntArray(a.size) { i -> var p = mix(a[i], to, if (dark) 0.62f else 0.5f); while (if (dark) luminance(p) > 0.045 else luminance(p) < 0.80) p = mix(p, to, 0.12f); p }
    }
    private fun blur(p: IntArray, r: Int): IntArray {
        fun pass(s: IntArray, dx: Int, dy: Int) = IntArray(s.size) { i ->
            val x = i % W; val y = i / W; var red = 0; var g = 0; var b = 0
            for (k in -r..r) { val c = s[(y + k * dy).coerceIn(0, H - 1) * W + (x + k * dx).coerceIn(0, W - 1)]; red += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
            val n = 2 * r + 1; (255 shl 24) or (red / n shl 16) or (g / n shl 8) or b / n
        }
        return pass(pass(p, 1, 0), 0, 1)
    }
}

/** Background of a full screen on top of Home: the frosted wallpaper, else a plain colour. */
@Composable
fun Modifier.frostScreen(): Modifier {
    val f = LocalFrost.current; val plain = LocalUx.current.drawer
    return if (f == null) background(plain) else drawBehind { drawImage(f, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.High) }
}

/** Colour of a field or card on [frostScreen]. */
@Composable
fun frostCard(): Color { val ux = LocalUx.current; return if (LocalFrost.current == null) ux.drawerField else if (ux.dark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.6f) }
