package com.uxlancher.launcher.widgets

import android.app.Application
import android.appwidget.AppWidgetProviderInfo.RESIZE_BOTH
import android.content.ComponentName
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.AppPref
import com.uxlancher.launcher.core.AppRepository
import com.uxlancher.launcher.core.IconShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParserFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetsTest {
    private fun parse(x: String) = AppFilter.parse(XmlPullParserFactory.newInstance().newPullParser().apply { setInput(x.reader()) })

    @Test fun parsesAppFilter() {
        val f = parse("""<resources><iconback img1="b1" img2="b2"/><iconmask img1="m"/><iconupon img1="u"/><scale factor="0.8"/>
            <item component="ComponentInfo{com.a/com.a.Main}" drawable="a"/><item component="ComponentInfo{com.b/.Main}" drawable="b"/>
            <item component="broken" drawable="x"/><item component="ComponentInfo{com.c/c}"/><calendar component="ComponentInfo{com.cal/c}" prefix="day_"/></resources>""")
        assertEquals("a", f.drawableFor(ComponentName("com.a", "com.a.Main"), 1)); assertEquals("b", f.drawableFor(ComponentName("com.b", "com.b.Main"), 1))
        assertEquals("day_17", f.drawableFor(ComponentName("com.cal", "c"), 17)); assertNull(f.drawableFor(ComponentName("com.c", "c"), 1))
        assertEquals(listOf("b1", "b2"), f.backs); assertEquals("m", f.mask); assertEquals("u", f.upon); assertEquals(0.8f, f.scale); assertEquals(2, f.icons.size)
    }
    @Test fun absurdScaleIsIgnored() = assertEquals(1f, parse("""<r><scale factor="900"/></r>""").scale)

    /** Without a themed layer the dock shows the artwork in white, not a disc. */
    @Test fun dockGlyphFallsBackToTheForeground() {
        val dot = android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLUE), 0.4f)
        val b = IconRenderer.render(android.graphics.drawable.AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.RED), dot), 96, IconShape.CIRCLE, mono = true)
        assertEquals(0, android.graphics.Color.alpha(b.getPixel(12, 48))); val m = b.getPixel(48, 48); assertTrue(android.graphics.Color.alpha(m) > 100); assertTrue(android.graphics.Color.red(m) > 240 && android.graphics.Color.blue(m) > 240)
    }
    @Test fun dockGlyphDropsAWhitePlate() {
        val b = IconRenderer.render(android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLUE), 0.3f), 96, IconShape.CIRCLE, mono = true)
        assertTrue(android.graphics.Color.alpha(b.getPixel(48, 10)) < 8); assertTrue(android.graphics.Color.alpha(b.getPixel(48, 48)) > 150)
    }
    @Test fun shapesMaskTheCorners() {
        val d = AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.TRANSPARENT))
        for (s in IconShape.entries - IconShape.ORIGINAL) {
            val b = IconRenderer.render(d, 96, s)
            assertEquals("$s centre", Color.RED, b.getPixel(48, 48)); assertEquals("$s corner", 0, Color.alpha(b.getPixel(0, 0)))
        }
        // The teardrop keeps one nearly square corner.
        assertEquals(255, Color.alpha(IconRenderer.render(d, 96, IconShape.TEARDROP).getPixel(88, 88)))
    }
    @Test fun spans() {
        val cell = DpSize(80.dp, 90.dp)
        val s = WidgetHost.span(250f, 110f, 110f, 40f, RESIZE_BOTH, 0, 0, cell, 4, 6)
        assertEquals(WidgetSpan(4, 2, 2, 1, true, true), s)
        assertEquals(WidgetSpan(1, 1, 1, 1, false, false), WidgetHost.span(40f, 40f, 0f, 0f, 0, 0, 0, cell, 4, 6))
        val big = WidgetHost.span(900f, 900f, 0f, 0f, 0, 0, 0, cell, 4, 6); assertEquals(4, big.w); assertEquals(6, big.h)
        assertEquals(3, WidgetHost.span(40f, 40f, 0f, 0f, 0, 3, 2, cell, 4, 6).w)
    }

    /** Icons from a pack must not stay on screen after the pack is updated or removed. */
    @Test fun iconsAreDrawnAgainWhenTheirPackChanges() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val l = IconLoader(c, AppRepository(c, CoroutineScope(Dispatchers.Default)), IconPackManager(c))
        l.configure(IconStyle(pack = "a.pack"), listOf(AppPref("x/y#0", iconPack = "b.pack", iconDrawable = "d")))
        val v = l.version.value
        l.packageChanged("other.app"); assertEquals(v, l.version.value)
        l.packageChanged("a.pack"); assertEquals(v + 1, l.version.value)
        l.packageChanged("b.pack"); assertEquals(v + 2, l.version.value)
    }
}
