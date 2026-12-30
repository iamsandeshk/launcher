package com.uxlancher.launcher.widgets

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.Calendar

data class IconPackInfo(val pkg: String, val label: String)

/** What an `appfilter.xml` says. This is the de-facto format shared by third-party icon packs. */
class AppFilter(val icons: Map<String, String>, val calendars: Map<String, String>, val backs: List<String>, val mask: String?, val upon: String?, val scale: Float) {
    fun drawableFor(c: ComponentName, dayOfMonth: Int): String? {
        val k = c.flattenToString()
        return calendars[k]?.let { it + dayOfMonth } ?: icons[k]
    }

    companion object {
        /** Component entries look like `ComponentInfo{pkg/cls}`. Unknown tags and broken entries are skipped. */
        fun parse(p: XmlPullParser): AppFilter {
            val icons = HashMap<String, String>(); val cal = HashMap<String, String>(); val backs = ArrayList<String>()
            var mask: String? = null; var upon: String? = null; var scale = 1f
            var t = p.eventType
            while (t != XmlPullParser.END_DOCUMENT) {
                if (t == XmlPullParser.START_TAG) when (p.name) {
                    "item" -> component(p.getAttributeValue(null, "component"))?.let { c -> p.getAttributeValue(null, "drawable")?.takeIf(String::isNotBlank)?.let { icons.putIfAbsent(c, it) } }
                    "calendar" -> component(p.getAttributeValue(null, "component"))?.let { c -> p.getAttributeValue(null, "prefix")?.let { cal[c] = it } }
                    "iconback" -> for (i in 0 until p.attributeCount) if (p.getAttributeName(i).startsWith("img")) backs += p.getAttributeValue(i)
                    "iconmask" -> mask = first(p)
                    "iconupon" -> upon = first(p)
                    "scale" -> scale = p.getAttributeValue(null, "factor")?.toFloatOrNull()?.takeIf { it in 0.3f..2f } ?: 1f
                }
                t = p.next()
            }
            return AppFilter(icons, cal, backs, mask, upon, scale)
        }
        private fun first(p: XmlPullParser) = if (p.attributeCount > 0) p.getAttributeValue(0) else null
        private fun component(s: String?): String? {
            val body = s?.substringAfter("ComponentInfo{", "")?.substringBefore('}')?.takeIf { '/' in it } ?: return null
            return ComponentName.unflattenFromString(body)?.flattenToString()
        }
    }
}

class IconPack(val pkg: String, private val res: Resources, val filter: AppFilter) {
    fun drawable(name: String): Drawable? = id(name).takeIf { it != 0 }?.let { runCatching { res.getDrawable(it, null) }.getOrNull() }
    fun icon(c: ComponentName) = filter.drawableFor(c, Calendar.getInstance().get(Calendar.DAY_OF_MONTH))?.let(::drawable)
    /** Every distinct picture in the pack, for the per-icon picker. */
    val names: List<String> by lazy { filter.icons.values.toSortedSet().filter { id(it) != 0 } }
    @SuppressLint("DiscouragedApi") private fun id(name: String) = res.getIdentifier(name, "drawable", pkg)
}

class IconPackManager(private val context: Context) {
    private val lock = Mutex()
    private var cached: IconPack? = null

    suspend fun installed(): List<IconPackInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        ACTIONS.flatMap { a -> pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }
            .map { IconPackInfo(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(pm).toString()) }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    suspend fun load(pkg: String): IconPack? = lock.withLock {
        cached?.takeIf { it.pkg == pkg }?.let { return it }
        withContext(Dispatchers.IO) {
            try {
                val res = context.packageManager.getResourcesForApplication(pkg)
                IconPack(pkg, res, filter(res, pkg)).also { cached = it }
            } catch (e: PackageManager.NameNotFoundException) { null }
            catch (e: java.io.IOException) { Log.w("IconPacks", "$pkg has no readable appfilter", e); null }
            catch (e: org.xmlpull.v1.XmlPullParserException) { Log.w("IconPacks", "$pkg has a broken appfilter", e); null }
        }
    }

    fun invalidate(pkg: String) { if (cached?.pkg == pkg) cached = null }

    @SuppressLint("DiscouragedApi")
    private fun filter(res: Resources, pkg: String): AppFilter {
        val id = res.getIdentifier("appfilter", "xml", pkg)
        if (id != 0) return res.getXml(id).use(AppFilter::parse)
        return res.assets.open("appfilter.xml").use { s -> AppFilter.parse(XmlPullParserFactory.newInstance().newPullParser().apply { setInput(s, null) }) }
    }

    companion object { val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME") }
}
