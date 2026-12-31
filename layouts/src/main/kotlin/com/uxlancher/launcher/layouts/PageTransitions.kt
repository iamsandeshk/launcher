package com.uxlancher.launcher.layouts

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import com.uxlancher.launcher.core.PageTransition
import kotlin.math.abs

data class PageTransform(val tx: Float = 0f, val scale: Float = 1f, val alpha: Float = 1f, val rotY: Float = 0f, val pivotX: Float = 0.5f)

/** [offset] is 0 for the settled page, +1 when the page has moved one screen to the left, -1 one screen to the right. */
object PageTransitions {
    fun of(t: PageTransition, offset: Float, reduceMotion: Boolean = false): PageTransform {
        val o = offset.coerceIn(-1f, 1f); val a = abs(o)
        if (reduceMotion && t != PageTransition.SLIDE) return PageTransform(tx = o, alpha = 1 - a)
        return when (t) {
            PageTransition.SLIDE -> PageTransform()
            PageTransition.CUBE -> PageTransform(rotY = -o * 90f, pivotX = if (o > 0) 1f else 0f, alpha = if (a >= 0.995f) 0f else 1f)
            // The page on top slides away; the next one waits underneath and grows.
            PageTransition.STACK -> if (o >= 0) PageTransform() else PageTransform(tx = o, scale = 1 - 0.18f * a, alpha = 1 - a)
            PageTransition.DEPTH -> if (o <= 0) PageTransform() else PageTransform(tx = o, scale = 1 - 0.25f * o, alpha = 1 - o)
            PageTransition.ZOOM -> PageTransform(scale = 1 - 0.15f * minOf(1f, a * 2), alpha = 1 - 0.5f * a)
            PageTransition.FLIP -> PageTransform(tx = o, rotY = -o * 180f, alpha = if (a < 0.5f) 1f else 0f)
            PageTransition.CAROUSEL -> PageTransform(tx = o * 0.18f, scale = 1 - 0.12f * a, rotY = -o * 32f, alpha = 1 - 0.35f * a)
            PageTransition.FADE -> PageTransform(tx = o, alpha = 1 - a)
        }
    }

    fun GraphicsLayerScope.apply(p: PageTransform) {
        translationX = p.tx * size.width; scaleX = p.scale; scaleY = p.scale; alpha = p.alpha.coerceIn(0f, 1f); rotationY = p.rotY
        transformOrigin = TransformOrigin(p.pivotX, 0.5f)
        cameraDistance = 14f * density
    }
}
