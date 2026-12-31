package com.uxlancher.launcher.widgets

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.uxlancher.launcher.core.IconShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

object IconShapes {
    /** Null for [IconShape.ORIGINAL]: the system or the artwork decides. */
    fun path(shape: IconShape, w: Float, h: Float = w): Path? {
        val p = Path()
        when (shape) {
            IconShape.ORIGINAL -> return null
            IconShape.CIRCLE -> p.addOval(RectF(0f, 0f, 100f, 100f), Path.Direction.CW)
            IconShape.SQUARE -> p.addRoundRect(RectF(0f, 0f, 100f, 100f), 8f, 8f, Path.Direction.CW)
            IconShape.ROUNDED -> p.addRoundRect(RectF(0f, 0f, 100f, 100f), 24f, 24f, Path.Direction.CW)
            IconShape.TEARDROP -> p.addRoundRect(RectF(0f, 0f, 100f, 100f), floatArrayOf(50f, 50f, 50f, 50f, 14f, 14f, 50f, 50f), Path.Direction.CW)
            IconShape.SQUIRCLE -> {
                // Superellipse |x|^n + |y|^n = 1 with n = 4.
                for (i in 0 until 72) {
                    val t = 2 * PI * i / 72; val c = cos(t); val s = sin(t)
                    val x = 50 + 50 * sign(c) * abs(c).pow(0.5); val y = 50 + 50 * sign(s) * abs(s).pow(0.5)
                    if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
                }
                p.close()
            }
            IconShape.HEXAGON -> {
                val pts = List(6) { i -> val a = PI / 3 * i - PI / 2; (50 + 50 * cos(a)).toFloat() to (50 + 50 * sin(a)).toFloat() }
                for (i in 0 until 6) {
                    val a = pts[(i + 5) % 6]; val b = pts[i]; val c = pts[(i + 1) % 6]; val k = 0.18f
                    val sx = b.first + (a.first - b.first) * k; val sy = b.second + (a.second - b.second) * k
                    if (i == 0) p.moveTo(sx, sy) else p.lineTo(sx, sy)
                    p.quadTo(b.first, b.second, b.first + (c.first - b.first) * k, b.second + (c.second - b.second) * k)
                }
                p.close()
            }
        }
        p.transform(Matrix().apply { setScale(w / 100f, h / 100f) })
        return p
    }

    fun compose(shape: IconShape) = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
            path(shape, size.width, size.height)?.let { Outline.Generic(it.asComposePath()) } ?: Outline.Generic(path(IconShape.SQUIRCLE, size.width, size.height)!!.asComposePath())
    }
}
