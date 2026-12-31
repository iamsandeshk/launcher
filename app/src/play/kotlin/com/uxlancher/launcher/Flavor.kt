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
    /** Without the service, only what is opened from Home can be held back. */
    fun enforcing() = false
    fun watch(@Suppress("UNUSED_PARAMETER") on: Boolean) = Unit
    fun context(): Context? = null
    fun goHome() = Unit
    fun endInBackground(c: Context, pkg: String) = Unit
    val access = emptyList<Access>()
}
