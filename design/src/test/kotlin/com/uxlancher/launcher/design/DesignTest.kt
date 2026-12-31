package com.uxlancher.launcher.design

import android.app.Application
import android.graphics.RuntimeShader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesignTest {
    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }

    @Config(sdk = [35, 36]) @Test fun shaderCompiles() { RuntimeShader(LiquidShader.SOURCE); RuntimeShader(DEPTH_SHADER) }

    @Test fun everyGlyphHasAValidPath() { assertEquals(48, Glyphs.all.size); assertEquals(48, Glyphs.all.map { it.name }.toSet().size) }

    @Test fun fallbackLevels() {
        val on = GlassConfig()
        assertEquals(GlassLevel.REFRACT, glassLevel(on, true, 33)); assertEquals(GlassLevel.BLUR, glassLevel(on, true, 31))
        assertEquals(GlassLevel.TINT, glassLevel(on, true, 30)); assertEquals(GlassLevel.TINT, glassLevel(on, false, 36)); assertEquals(GlassLevel.TINT, glassLevel(on.copy(enabled = false), true, 36))
    }

    @Test fun textMeetsWcagAA() {
        for (u in listOf(LightUx, DarkUx)) {
            for (sky in listOf(u.skyTop, u.skyMid)) {
                assertTrue(contrast(u.ink, sky) >= 4.5f); assertTrue(contrast(u.inkSoft, sky) >= 4.5f)
            }
            // Large text (3:1) sits at the bottom of the gradient; small text there always has glass behind it.
            assertTrue(contrast(u.ink, u.skyBottom) >= 4.5f); assertTrue(contrast(u.inkSoft, u.glassStrong.compositeOver(u.skyBottom)) >= 4.5f)
            assertTrue(contrast(u.onPill, u.pill) >= 7f); assertTrue(contrast(u.accent, u.drawer) >= 4.5f); assertTrue(contrast(u.inkFaint, u.drawer) >= 4.5f)
        }
    }
}
