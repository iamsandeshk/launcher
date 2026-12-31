package com.uxlancher.launcher

import android.content.Context
import com.uxlancher.launcher.core.LauncherAction
import com.uxlancher.launcher.search.FileSource
import com.uxlancher.launcher.search.MessageSource
import com.uxlancher.launcher.settings.Access

/** Google Play build: no SMS, no all-files access and no accessibility service. */
object Flavor {
    const val FULL = false
    fun files(@Suppress("UNUSED_PARAMETER") c: Context): FileSource? = null
    fun messages(@Suppress("UNUSED_PARAMETER") c: Context): MessageSource? = null
    fun perform(@Suppress("UNUSED_PARAMETER") a: LauncherAction): Boolean = false
    val access = emptyList<Access>()
}
