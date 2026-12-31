package com.uxlancher.launcher.widgets

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.AppKey
import com.uxlancher.launcher.core.AppPref
import com.uxlancher.launcher.core.AppRepository
import com.uxlancher.launcher.core.IconShape
import com.uxlancher.launcher.design.LocalUx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class IconStyle(val pack: String = "", val shape: IconShape = IconShape.CIRCLE)

/** Turns any icon into one bitmap with the chosen shape. Runs on a worker thread. */
object IconRenderer {
    fun render(d: Drawable, px: Int, shape: IconShape, mono: Boolean = false): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (mono) { drawMono(c, d, px); return out }
        val path = IconShapes.path(shape, px.toFloat())
        if (path == null) { d.setBounds(0, 0, px, px); d.draw(c); return out }
        // clipPath is not anti-aliased on a software canvas, so the shape is applied as a mask.
        if (d is AdaptiveIconDrawable) layers(d, c, px, 1f)
        else {
            c.drawColor(if (looksFull(d)) Color.TRANSPARENT else Color.WHITE)
            val inset = if (looksFull(d)) 0 else (px * 0.17f).toInt()
            d.setBounds(inset, inset, px - inset, px - inset); d.draw(c)
        }
        mask(c, path, px)
        return out
    }

    private fun mask(c: Canvas, path: android.graphics.Path, px: Int) {
        val m = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(m).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
        c.drawBitmap(m, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        m.recycle()
    }

    // Adaptive layers are 108 units wide with a 72-unit viewport.
    private fun layers(d: AdaptiveIconDrawable, c: Canvas, px: Int, zoom: Float) {
        val e = (px * 0.25f * zoom).toInt()
        listOfNotNull(d.background, d.foreground).forEach { it.setBounds(-e, -e, px + e, px + e); it.draw(c) }
    }

    /** White glyph for the frosted dock: the app's own monochrome layer if it has one, else its foreground in white, else a bright greyscale icon. */
    private fun drawMono(c: Canvas, d: Drawable, px: Int) {
        val m = if (Build.VERSION.SDK_INT >= 33) (d as? AdaptiveIconDrawable)?.monochrome else null
        if (m != null) {
            val e = (px * 0.12f).toInt()
            val g = m.mutate(); g.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            g.setBounds(-e, -e, px + e, px + e); g.draw(c)
            return
        }
        val art = (d as? AdaptiveIconDrawable)?.foreground
        if (art != null) {
            val e = (px * 0.10f).toInt(); val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            art.setBounds(-e, -e, px + e, px + e); art.draw(Canvas(b))
            val used = coverage(b)
            if (used in 0.05f..0.62f) {
                // White, and a little fainter where the artwork is dark, so inner details stay visible.
                val white = ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0.10f, 0.34f, 0.05f, 0.50f, 0f))
                c.drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(white) }); b.recycle(); return
            }
            b.recycle()
        }
        val src = render(d, px, IconShape.CIRCLE)
        // Artwork on a white plate: drop the plate and draw what is on it in white.
        val edge = listOf(src.getPixel(px / 2, px / 12), src.getPixel(px / 12, px / 2), src.getPixel(px - 1 - px / 12, px / 2))
        if (edge.all { Color.alpha(it) > 200 && minOf(Color.red(it), Color.green(it), Color.blue(it)) > 225 }) {
            val inverse = ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, -0.9f, -0.9f, -0.4f, 2.2f, 0f))
            c.drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(inverse) }); src.recycle(); return
        }
        val grey = ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix(floatArrayOf(.7f, 0f, 0f, 0f, 76f, 0f, .7f, 0f, 0f, 76f, 0f, 0f, .7f, 0f, 76f, 0f, 0f, 0f, .85f, 0f))) }
        val i = px * 0.16f
        c.drawBitmap(src, null, android.graphics.RectF(i, i, px - i, px - i), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(grey) })
        src.recycle()
    }

    /** How much of the picture is painted, from 0 to 1. A full-bleed layer would only make a white disc. */
    private fun coverage(b: Bitmap): Float { var n = 0; for (y in 0 until 24) for (x in 0 until 24) if (Color.alpha(b.getPixel(x * b.width / 24, y * b.height / 24)) > 128) n++; return n / 576f }

    /** Legacy icons which already fill their square need no plate behind them. */
    private fun looksFull(d: Drawable): Boolean {
        val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 16, 16); d.draw(Canvas(b))
        val full = listOf(1 to 1, 14 to 1, 1 to 14, 14 to 14).all { (x, y) -> Color.alpha(b.getPixel(x, y)) > 200 }
        b.recycle()
        return full
    }

    fun fromPack(pack: IconPack, original: Drawable, px: Int): Bitmap? {
        val f = pack.filter
        val back = f.backs.takeIf { it.isNotEmpty() }?.random(kotlin.random.Random(original.hashCode()))?.let(pack::drawable)
        if (back == null && f.mask == null && f.upon == null) return null
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val layer = c.saveLayer(0f, 0f, px.toFloat(), px.toFloat(), null)
        val inset = ((1 - f.scale) / 2 * px).toInt()
        original.setBounds(inset, inset, px - inset, px - inset); original.draw(c)
        f.mask?.let(pack::drawable)?.let { m ->
            val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); m.setBounds(0, 0, px, px); m.draw(Canvas(b))
            c.drawBitmap(b, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }); b.recycle()
        }
        c.restoreToCount(layer)
        back?.let { b ->
            val under = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); b.setBounds(0, 0, px, px); b.draw(Canvas(under))
            c.drawBitmap(under, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER) }); under.recycle()
        }
        f.upon?.let(pack::drawable)?.let { it.setBounds(0, 0, px, px); it.draw(c) }
        return out
    }
}

class IconLoader(private val context: Context, private val apps: AppRepository, val packs: IconPackManager,
    private val original: (AppInfo) -> Drawable? = { apps.activityInfo(it.key)?.getIcon(context.resources.displayMetrics.densityDpi) }) {
    private data class Key(val id: String, val px: Int, val mono: Boolean, val generation: Int, val updated: Long)

    // One sixteenth of the app's memory class: about 12 to 32 MB, or a few hundred icons.
    private val cache = object : LruCache<Key, Bitmap>(context.getSystemService(ActivityManager::class.java).memoryClass * 1024 * 1024 / 16) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    private val gate = Semaphore(4)
    private val generation = AtomicInteger()
    /** Bumped when every visible icon must be drawn again. */
    val version = MutableStateFlow(0)
    @Volatile private var style = IconStyle()
    @Volatile private var overrides: Map<String, AppPref> = emptyMap()

    fun configure(style: IconStyle, prefs: List<AppPref>) {
        val o = prefs.filter { it.iconDrawable != null }.associateBy { it.app }
        if (style == this.style && o == overrides) return
        if (style.pack != this.style.pack) packs.invalidate(style.pack)
        this.style = style; overrides = o
        clear()
    }
    /** Draws everything again if [pkg] is an icon pack in use. The choice is kept, so a pack that comes back is used again. */
    fun packageChanged(pkg: String) {
        if (pkg != style.pack && overrides.values.none { it.iconPack == pkg }) return
        packs.invalidate(pkg); clear()
    }
    fun clear() { version.value = generation.incrementAndGet(); cache.evictAll() }
    fun trim(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) cache.evictAll()
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) cache.trimToSize(cache.maxSize() / 2)
    }
    val memoryBytes get() = cache.size()

    fun peek(key: AppKey, px: Int, mono: Boolean, updated: Long): Bitmap? = cache.get(Key(key.toString(), px, mono, generation.get(), updated))

    suspend fun load(app: AppInfo, px: Int, mono: Boolean = false): Bitmap? {
        val k = Key(app.key.toString(), px, mono, generation.get(), app.updatedAt)
        cache.get(k)?.let { return it }
        return withContext(Dispatchers.Default) { gate.withPermit { cache.get(k) ?: draw(app, px, mono)?.also { if (k.generation == generation.get()) cache.put(k, it) } } }
    }

    private suspend fun draw(app: AppInfo, px: Int, mono: Boolean): Bitmap? = runCatching {
        val original = original(app) ?: context.packageManager.defaultActivityIcon
        if (mono) return@runCatching IconRenderer.render(original, px, IconShape.CIRCLE, mono = true)
        val o = overrides[app.key.toString()]
        val chosen = o?.iconPack?.let { packs.load(it) }?.drawable(o.iconDrawable!!)
        val bmp = if (chosen != null) IconRenderer.render(chosen, px, if (chosen is AdaptiveIconDrawable) style.shape else IconShape.ORIGINAL)
        else {
            val pack = style.pack.takeIf { it.isNotEmpty() }?.let { packs.load(it) }
            val themed = pack?.icon(app.key.component)
            when {
                themed != null -> IconRenderer.render(themed, px, if (themed is AdaptiveIconDrawable) style.shape else IconShape.ORIGINAL)
                pack != null -> IconRenderer.fromPack(pack, original, px) ?: IconRenderer.render(original, px, style.shape)
                else -> IconRenderer.render(original, px, style.shape)
            }
        }
        if (!app.isWork) bmp else badge(bmp, app)
    }.getOrNull()

    /** The system draws the briefcase badge, so it matches the rest of the device. */
    private fun badge(b: Bitmap, app: AppInfo): Bitmap {
        val d = context.packageManager.getUserBadgedIcon(android.graphics.drawable.BitmapDrawable(context.resources, b), app.userHandle)
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, b.width, b.height); d.draw(Canvas(out))
        return out
    }
}

val LocalIcons = staticCompositionLocalOf<IconLoader?> { null }
val LocalIconShape = staticCompositionLocalOf { IconShape.CIRCLE }

@Composable
fun AppIcon(app: AppInfo?, size: Dp, modifier: Modifier = Modifier, mono: Boolean = false) {
    val loader = LocalIcons.current
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceIn(1, 512)
    val shape = LocalIconShape.current
    val version = loader?.version?.collectAsState()?.value ?: 0
    // Seeded from the cache, so scrolling back never flashes a placeholder.
    val bmp by produceState<ImageBitmap?>(app?.let { loader?.peek(it.key, px, mono, it.updatedAt)?.asImageBitmap() }, app?.key, app?.updatedAt, px, mono, version) {
        value = if (app == null || loader == null) null else loader.load(app, px, mono)?.asImageBitmap()
    }
    Box(modifier.size(size)) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.Medium, alpha = if (app?.isSuspended == true) 0.45f else 1f)
        else Box(Modifier.fillMaxSize().clip(IconShapes.compose(shape)).background(LocalUx.current.glassStrong))
    }
}
