package com.uxlancher.launcher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.util.SizeF
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.viewinterop.AndroidView
import com.uxlancher.launcher.core.AppRepository
import kotlin.math.abs
import kotlin.math.ceil

/** Tells widgets apart from scrolling: a long-press is caught even when the widget itself handles touches. */
class LauncherWidgetView(context: Context) : AppWidgetHostView(context) {
    var onLongPress: ((x: Float, y: Float) -> Unit)? = null
    private var downX = 0f; private var downY = 0f; private var fired = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val check = Runnable { fired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLongPress?.invoke(downX, downY) }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fired = false; downX = ev.x; downY = ev.y; removeCallbacks(check); postDelayed(check, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(check)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(check)
        }
        return fired
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Empty parts of a widget do not consume touches; keep the stream so that the long-press can still finish.
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) removeCallbacks(check)
        super.onTouchEvent(ev)
        return true
    }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(check) }
}

private class Host(context: Context, id: Int, val onProviders: () -> Unit) : AppWidgetHost(context, id) {
    override fun onCreateView(c: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = LauncherWidgetView(c)
    override fun onProvidersChanged() = onProviders()
}

data class WidgetSpan(val w: Int, val h: Int, val minW: Int, val minH: Int, val resizeX: Boolean, val resizeY: Boolean)

class WidgetHost(private val context: Context, private val apps: AppRepository, onProviders: () -> Unit = {}) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    private val host = Host(context, HOST_ID, onProviders)
    private var listening = false

    /** Widgets only receive updates while home is visible. */
    fun start() { if (!listening) listening = runCatching { host.startListening() }.onFailure { Log.w(TAG, "Widget updates unavailable", it) }.isSuccess }
    fun stop() { if (listening) { runCatching { host.stopListening() }; listening = false } }

    fun providers(): List<AppWidgetProviderInfo> = apps.apps.value.orEmpty().map { it.userHandle }.plus(Process.myUserHandle()).distinct()
        .flatMap { u -> runCatching { manager.getInstalledProvidersForProfile(u) }.getOrDefault(emptyList()) }
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 && !hidden(it) }

    private fun hidden(i: AppWidgetProviderInfo) = android.os.Build.VERSION.SDK_INT >= 28 && i.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER != 0
    fun info(id: Int): AppWidgetProviderInfo? = if (id == 0) null else manager.getAppWidgetInfo(id)
    fun find(provider: String): AppWidgetProviderInfo? = ComponentName.unflattenFromString(provider)?.let { c -> providers().firstOrNull { it.provider == c } }

    fun allocate() = host.allocateAppWidgetId()
    fun release(id: Int) { if (id != 0) runCatching { host.deleteAppWidgetId(id) } }
    /** Ids which no layout row uses any more, for example after a crash between bind and save. */
    fun releaseOrphans(used: Set<Int>) { runCatching { host.appWidgetIds.filter { it !in used }.forEach(::release) } }

    fun bind(id: Int, info: AppWidgetProviderInfo, size: DpSize): Boolean = manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options(size))
    fun bindIntent(id: Int, info: AppWidgetProviderInfo) = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    fun needsConfiguration(info: AppWidgetProviderInfo) = info.configure != null &&
        !(android.os.Build.VERSION.SDK_INT >= 28 && info.widgetFeatures.let { it and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 && it and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 })
    fun canReconfigure(info: AppWidgetProviderInfo) = info.configure != null && android.os.Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

    /** Goes through the system so that non-exported configuration activities also open. */
    fun configure(activity: Activity, id: Int, requestCode: Int): Boolean = try { host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null); true }
    catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { Log.w(TAG, "Widget configuration refused", e); false }

    fun span(info: AppWidgetProviderInfo, cell: DpSize, cols: Int, rows: Int): WidgetSpan {
        val d = context.resources.displayMetrics.density
        return span(info.minWidth / d, info.minHeight / d, info.minResizeWidth / d, info.minResizeHeight / d, info.resizeMode,
            if (android.os.Build.VERSION.SDK_INT >= 31) info.targetCellWidth else 0, if (android.os.Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0, cell, cols, rows)
    }

    fun createView(id: Int): AppWidgetHostView? = info(id)?.let { host.createView(context, id, it) }

    fun updateSize(v: AppWidgetHostView, size: DpSize) {
        if (android.os.Build.VERSION.SDK_INT >= 31) v.updateAppWidgetSize(Bundle(), listOf(SizeF(size.width.value, size.height.value)))
        else @Suppress("DEPRECATION") v.updateAppWidgetSize(null, size.width.value.toInt(), size.height.value.toInt(), size.width.value.toInt(), size.height.value.toInt())
    }

    private fun options(s: DpSize) = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, s.width.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, s.width.value.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, s.height.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, s.height.value.toInt())
    }

    companion object {
        private const val HOST_ID = 0x5558
        private const val TAG = "WidgetHost"

        fun span(minW: Float, minH: Float, minRW: Float, minRH: Float, mode: Int, targetW: Int, targetH: Int, cell: DpSize, cols: Int, rows: Int): WidgetSpan {
            fun cells(dp: Float, c: Float, max: Int) = ceil(dp / c - 0.05f).toInt().coerceIn(1, max)
            val rx = mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0; val ry = mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0
            val w = maxOf(cells(minW, cell.width.value, cols), targetW.coerceAtMost(cols)); val h = maxOf(cells(minH, cell.height.value, rows), targetH.coerceAtMost(rows))
            // minResize is only honoured when it is smaller than the default size, as the platform documents.
            fun low(r: Float, m: Float, c: Float, max: Int, span: Int) = if (r > 0 && r <= m) cells(r, c, max) else span
            return WidgetSpan(w, h, if (rx) low(minRW, minW, cell.width.value, cols, w) else w, if (ry) low(minRH, minH, cell.height.value, rows, h) else h, rx, ry)
        }
    }
}

val LocalWidgetHost = staticCompositionLocalOf<WidgetHost?> { null }

@Composable
fun WidgetView(id: Int, size: DpSize, modifier: Modifier = Modifier, onLongPress: (x: Float, y: Float) -> Unit) {
    val host = LocalWidgetHost.current ?: return
    key(id) {
        AndroidView(factory = { c -> (host.createView(id) ?: LauncherWidgetView(c)).apply { setPadding(0, 0, 0, 0) } }, modifier = modifier, update = { v ->
            (v as? LauncherWidgetView)?.onLongPress = onLongPress
            if (v.tag != size) { v.tag = size; if (v.appWidgetInfo != null) host.updateSize(v, size) }
        })
    }
}
