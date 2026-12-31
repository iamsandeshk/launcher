package com.uxlancher.launcher.design

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Original line and solid glyphs drawn for this app on a 24-unit grid. */
object Glyphs {
    private fun v(name: String, fill: String = "", line: String = "", w: Float = 1.9f) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        if (fill.isNotEmpty()) addPath(addPathNodes(fill), PathFillType.EvenOdd, fill = SolidColor(Color.Black))
        if (line.isNotEmpty()) addPath(addPathNodes(line), stroke = SolidColor(Color.Black), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()

    val Search by lazy { v("search", line = "M10.5,4a6.5,6.5 0 1,0 0.01,0zM15.4,15.4L20,20", w = 2.4f) }
    val Mic by lazy { v("mic", fill = "M12,3a3,3 0 0,1 3,3v5a3,3 0 0,1 -6,0v-5a3,3 0 0,1 3,-3z", line = "M6,11a6,6 0 0,0 12,0M12,17v4") }
    val Send by lazy { v("send", line = "M12,20V5M6,11L12,5L18,11", w = 2.3f) }
    val Close by lazy { v("close", line = "M6,6L18,18M18,6L6,18", w = 2.1f) }
    val Back by lazy { v("back", line = "M14.5,5L7.5,12L14.5,19", w = 2.2f) }
    val Forward by lazy { v("forward", line = "M9.5,5L16.5,12L9.5,19", w = 2.2f) }
    val Check by lazy { v("check", line = "M5,12.5L10,17.5L19,7", w = 2.4f) }
    val Plus by lazy { v("plus", line = "M12,5V19M5,12H19", w = 2.2f) }
    val Settings by lazy { v("settings", line = "M4,7H11M17,7H20M4,17H7M13,17H20M14,4.5a2.5,2.5 0 1,0 0.01,0zM10,14.5a2.5,2.5 0 1,0 0.01,0z") }
    val Image by lazy { v("image", line = "M6,4H18a2,2 0 0,1 2,2V18a2,2 0 0,1 -2,2H6a2,2 0 0,1 -2,-2V6a2,2 0 0,1 2,-2zM4,16L9,11L13,15L15.5,12.5L20,17M15,7.5a1,1 0 1,0 0.01,0z") }
    val Widgets by lazy { v("widgets", line = "M5,4H10a1,1 0 0,1 1,1V10a1,1 0 0,1 -1,1H5a1,1 0 0,1 -1,-1V5a1,1 0 0,1 1,-1zM5,14H19a1,1 0 0,1 1,1V19a1,1 0 0,1 -1,1H5a1,1 0 0,1 -1,-1V15a1,1 0 0,1 1,-1zM17.5,4a3.5,3.5 0 1,0 0.01,0z") }
    val Pages by lazy { v("pages", line = "M8,4H16a1.5,1.5 0 0,1 1.5,1.5V18.5a1.5,1.5 0 0,1 -1.5,1.5H8a1.5,1.5 0 0,1 -1.5,-1.5V5.5a1.5,1.5 0 0,1 1.5,-1.5zM3,7V17M21,7V17") }
    val Info by lazy { v("info", line = "M12,3.5a8.5,8.5 0 1,0 0.01,0zM12,11V16.5M12,7.6V7.7", w = 2f) }
    val Trash by lazy { v("trash", line = "M4.5,7H19.5M9,7V4.5H15V7M6.5,7L7.5,20H16.5L17.5,7M10.2,11V16M13.8,11V16") }
    val Edit by lazy { v("edit", line = "M5,19L6,15L16,5L19,8L9,18L5,19zM14,7L17,10") }
    val Select by lazy { v("select", line = "M12,3.5a8.5,8.5 0 1,0 0.01,0zM8,12.3L11,15.2L16.2,9.4") }
    val Remove by lazy { v("remove", line = "M12,3.5a8.5,8.5 0 1,0 0.01,0zM8,12H16") }
    val Lock by lazy { v("lock", line = "M7,11H17a1.5,1.5 0 0,1 1.5,1.5V18.5a1.5,1.5 0 0,1 -1.5,1.5H7a1.5,1.5 0 0,1 -1.5,-1.5V12.5a1.5,1.5 0 0,1 1.5,-1.5zM8,11V8a4,4 0 0,1 8,0V11") }
    val Phone by lazy { v("phone", fill = "M7.2,3.6c0.8,-0.5 1.8,-0.3 2.3,0.5l1.5,2.6c0.4,0.7 0.3,1.5 -0.3,2.1l-1.1,1.1c0.9,1.9 2.4,3.5 4.4,4.5l1.2,-1.2c0.5,-0.5 1.4,-0.6 2,-0.2l2.6,1.6c0.8,0.5 1,1.5 0.5,2.3c-1.1,1.8 -2.9,2.9 -5,2.5C9.500,18.500 4.900,13.700 4.700,8.400C4.600,6.300 5.500,4.600 7.200,3.600z") }
    val Mail by lazy { v("mail", line = "M5,5.500H19a1.500,1.500 0 0,1 1.500,1.500V17a1.500,1.500 0 0,1 -1.500,1.500H5a1.500,1.500 0 0,1 -1.500,-1.500V7a1.500,1.500 0 0,1 1.500,-1.500zM4,7L12,13L20,7") }
    val Link by lazy { v("link", line = "M10,14a4,4 0 0,0 5.700,0l3,-3a4,4 0 0,0 -5.700,-5.700l-1,1M14,10a4,4 0 0,0 -5.700,0l-3,3a4,4 0 0,0 5.700,5.700l1,-1") }
    val Pin by lazy { v("pin", fill = "M12,2.800c-4,0 -7,3 -7,6.900c0,4.900 7,11.500 7,11.500s7,-6.600 7,-11.500c0,-3.900 -3,-6.900 -7,-6.900zM12,7a2.700,2.700 0 1,1 -0.010,0z") }
    val Calendar by lazy { v("calendar", line = "M6,5H18a2,2 0 0,1 2,2V18a2,2 0 0,1 -2,2H6a2,2 0 0,1 -2,-2V7a2,2 0 0,1 2,-2zM4,10H20M8.500,3V6.500M15.500,3V6.500") }
    val Clock by lazy { v("clock", line = "M12,3.500a8.500,8.500 0 1,0 0.010,0zM12,7.500V12L15,14") }
    val Alarm by lazy { v("alarm", line = "M12,5.500a7.500,7.500 0 1,0 0.010,0zM12,9V13L14.500,14.500M3.500,6.500L6.500,3.500M20.500,6.500L17.500,3.500") }
    val Timer by lazy { v("timer", line = "M12,6a7.500,7.500 0 1,0 0.010,0zM12,10V13.500M9.500,2.800H14.500") }
    val Bell by lazy { v("bell", line = "M6,16.500V11a6,6 0 0,1 12,0V16.500L19.500,18H4.500L6,16.500zM10,21H14") }
    val Contact by lazy { v("contact", line = "M12,4a4,4 0 1,0 0.010,0zM4.500,20c0.600,-4 3.700,-6 7.500,-6s6.900,2 7.500,6") }
    val File by lazy { v("file", line = "M7,3.500H14L18.500,8V19a1.500,1.500 0 0,1 -1.500,1.500H7a1.500,1.500 0 0,1 -1.500,-1.500V5a1.500,1.500 0 0,1 1.500,-1.500zM14,3.500V8H18.500") }
    val Message by lazy { v("message", line = "M6,4.500H18a2,2 0 0,1 2,2V14a2,2 0 0,1 -2,2H11L6.500,20V16H6a2,2 0 0,1 -2,-2V6.500a2,2 0 0,1 2,-2z") }
    val Calculator by lazy { v("calculator", line = "M7,3.500H17a1.500,1.500 0 0,1 1.500,1.500V19a1.500,1.500 0 0,1 -1.500,1.500H7a1.500,1.500 0 0,1 -1.500,-1.500V5a1.500,1.500 0 0,1 1.500,-1.500zM8.500,7.500H15.500M9,12V12.100M12,12V12.100M15,12V12.100M9,16.500V16.600M12,16.500V16.600M15,16.500V16.600") }
    val Exchange by lazy { v("exchange", line = "M4,8.500H19L15,4.500M20,15.500H5L9,19.500") }
    val Globe by lazy { v("globe", line = "M12,3.500a8.500,8.500 0 1,0 0.010,0zM3.500,12H20.500M12,3.500c3,2.500 3.500,5.500 3.500,8.500s-0.500,6 -3.500,8.500c-3,-2.500 -3.500,-5.500 -3.500,-8.500s0.500,-6 3.500,-8.500") }
    val Spark by lazy { v("spark", fill = "M12,2.500c0.900,5.600 3.900,8.600 9.500,9.500c-5.600,0.900 -8.600,3.900 -9.500,9.500c-0.900,-5.600 -3.900,-8.600 -9.500,-9.500c5.600,-0.900 8.600,-3.900 9.500,-9.500z") }
    val Cloud by lazy { v("cloud", line = "M7.500,18.500a4,4 0 0,1 -0.300,-8a5.200,5.200 0 0,1 10,1.200a3.500,3.500 0 0,1 -0.700,6.800z") }
    val Shield by lazy { v("shield", line = "M12,3L19.500,5.800V11.500c0,4.600 -3,7.900 -7.500,9.500c-4.500,-1.600 -7.500,-4.900 -7.500,-9.500V5.800zM12,8.500V15.500M8.500,12H15.500") }
    val Ticket by lazy { v("ticket", line = "M4,6H20V10a2,2 0 0,0 0,4V18H4V14a2,2 0 0,0 0,-4zM14,6V8.500M14,10.800V13.200M14,15.500V18") }
    val Bolt by lazy { v("bolt", fill = "M13.500,2.500L5,13.500H11L10,21.500L19,10H12.800z") }
    val Headphones by lazy { v("headphones", line = "M4.500,15V12a7.500,7.500 0 0,1 15,0V15M4.500,14.500H7.500V19.500H6a1.500,1.500 0 0,1 -1.500,-1.500zM19.500,14.500H16.500V19.500H18a1.500,1.500 0 0,0 1.500,-1.500z") }
    val Sun by lazy { v("sun", line = "M12,8a4,4 0 1,0 0.010,0zM12,2.500V4.500M12,19.500V21.500M2.500,12H4.500M19.500,12H21.500M5.300,5.300L6.700,6.700M17.300,17.300L18.700,18.700M18.700,5.300L17.300,6.700M6.700,17.300L5.300,18.700") }
    val Moon by lazy { v("moon", fill = "M20,14.200A8.500,8.500 0 1,1 9.800,4A7,7 0 0,0 20,14.200z") }
    val Work by lazy { v("work", line = "M5,8H19a1.500,1.500 0 0,1 1.500,1.500V18a1.500,1.500 0 0,1 -1.500,1.500H5a1.500,1.500 0 0,1 -1.500,-1.500V9.500a1.500,1.500 0 0,1 1.500,-1.500zM9,8V5H15V8M3.500,13H20.500") }
    val Eye by lazy { v("eye", line = "M2.500,12c2.500,-4.500 5.700,-6.500 9.500,-6.500s7,2 9.500,6.500c-2.500,4.500 -5.700,6.500 -9.500,6.500s-7,-2 -9.500,-6.500zM12,9.300a2.700,2.700 0 1,0 0.010,0z") }
    val Folder by lazy { v("folder", line = "M5,5.500H9.500L11.500,8H19a1.500,1.500 0 0,1 1.500,1.500V17.500a1.500,1.500 0 0,1 -1.500,1.500H5a1.500,1.500 0 0,1 -1.500,-1.500V7a1.500,1.500 0 0,1 1.500,-1.500z") }
    val Apps by lazy { v("apps", fill = "M7.500,5a2.300,2.300 0 1,0 0.010,0zM16.500,5a2.300,2.300 0 1,0 0.010,0zM7.500,14.400a2.300,2.300 0 1,0 0.010,0zM16.500,14.400a2.300,2.300 0 1,0 0.010,0z") }
    val Download by lazy { v("download", line = "M12,4V15M7,10.500L12,15.500L17,10.500M5,20H19", w = 2.1f) }
    val Shortcut by lazy { v("shortcut", line = "M8,16L16,8M9.500,8H16V14.500", w = 2.1f) }
    val Copy by lazy { v("copy", line = "M9,8H18a1,1 0 0,1 1,1V19a1,1 0 0,1 -1,1H9a1,1 0 0,1 -1,-1V9a1,1 0 0,1 1,-1zM5,15.500V5a1,1 0 0,1 1,-1H15") }
    val Hand by lazy { v("hand", line = "M8,13V6.500a1.500,1.500 0 0,1 3,0V11M11,10.500V5a1.500,1.500 0 0,1 3,0V11M14,11V6.500a1.500,1.500 0 0,1 3,0V14c0,4 -2,6.500 -5.500,6.500c-3,0 -4.300,-1.500 -5.500,-4L4.500,13.500a1.400,1.400 0 0,1 2.400,-1.500L8,13.500") }
    val More by lazy { v("more", fill = "M8,10.700a1.300,1.300 0 1,0 0.010,0zM16,10.700a1.300,1.300 0 1,0 0.010,0z") }

    val Plane by lazy { v("plane", fill = "M21.500,12c0,-0.800 -0.900,-1.500 -2,-1.500h-4.600L10,3H8.200l2.300,7.500H6.300L4.700,8.500H3.200L4.300,12l-1.100,3.500h1.500l1.600,-2h4.200L8.200,21H10l4.900,-7.500h4.600c1.100,0 2,-0.700 2,-1.500z") }

    val Pause by lazy { v("pause", line = "M9,6V18M15,6V18", w = 3f) }
    val Play by lazy { v("play", fill = "M8,5.200c0,-0.800 0.900,-1.300 1.600,-0.900l10.300,6.800c0.700,0.400 0.700,1.400 0,1.800L9.600,19.700c-0.700,0.400 -1.600,-0.100 -1.600,-0.900z") }
    val Skip by lazy { v("skip", fill = "M5,6c0,-0.700 0.800,-1.200 1.400,-0.800l8.600,6c0.500,0.400 0.500,1.200 0,1.600l-8.600,6c-0.600,0.400 -1.400,0 -1.400,-0.800z", line = "M18.500,6V18", w = 2.4f) }
    val Stop by lazy { v("stop", fill = "M8,6H16a2,2 0 0,1 2,2V16a2,2 0 0,1 -2,2H8a2,2 0 0,1 -2,-2V8a2,2 0 0,1 2,-2z") }
    val Torch by lazy { v("torch", line = "M8,3.500H16V7L14,10V20.500H10V10L8,7zM12,13V15") }
    val Volume by lazy { v("volume", fill = "M4,9.500H7.500L12,5.500V18.500L7.500,14.500H4z", line = "M15.500,9a4.500,4.500 0 0,1 0,6M18,6.500a8,8 0 0,1 0,11") }
    val Focus by lazy { v("focus", line = "M12,4a8,8 0 1,0 0.010,0zM12,9a3,3 0 1,0 0.010,0z") }
    val Hourglass by lazy { v("hourglass", line = "M7,3.500H17M7,20.500H17M8,3.500c0,4 1.500,6 4,8.500c2.500,-2.500 4,-4.500 4,-8.500M8,20.500c0,-4 1.500,-6 4,-8.500c2.500,2.500 4,4.500 4,8.500") }
    val Heart by lazy { v("heart", line = "M12,19.500c-5,-3.700 -8,-6.500 -8,-10a4.200,4.200 0 0,1 8,-2a4.200,4.200 0 0,1 8,2c0,3.500 -3,6.300 -8,10z") }

    /** Pictures for a focus mode, by the name that is saved with it. */
    val forModes by lazy { listOf(Work, Edit, Contact, File, Moon, Spark, Focus, Heart, Bolt, Headphones, Sun, Plane, Image, Calculator) }
    fun mode(name: String) = forModes.firstOrNull { it.name == name } ?: Spark

    val all by lazy { listOf(Cloud, Shield, Ticket, Pause, Play, Skip, Stop, Torch, Volume, Focus, Hourglass, Heart, Search, Mic, Send, Close, Back, Forward, Check, Plus, Settings, Image, Widgets, Pages, Info, Trash, Edit, Select, Remove, Lock, Phone, Mail, Link, Pin, Calendar, Clock, Alarm, Timer, Bell,
        Contact, File, Message, Calculator, Exchange, Globe, Spark, Bolt, Headphones, Sun, Moon, Work, Eye, Folder, Apps, Download, Shortcut, Copy, Hand, More, Plane) }
}

/** [label] is what TalkBack says; pass null when neighbouring text already says it. */
@Composable
fun Glyph(v: ImageVector, label: String?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = LocalContentColor.current) =
    Icon(v, label, modifier.size(size), tint)
