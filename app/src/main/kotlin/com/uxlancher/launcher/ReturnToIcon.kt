package com.uxlancher.launcher

import android.content.Intent
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcelable
import android.os.RemoteException
import android.os.UserHandle
import android.content.ComponentName

/**
 * With gesture navigation, phones built on AOSP's Launcher3 attach a small message to the HOME intent which asks a
 * third-party launcher where the closing window should land. Only public classes are used; the keys come from AOSP.
 * Phones without it get the launcher's own settle animation instead.
 */
class ReturnContract private constructor(val component: ComponentName, val user: UserHandle, private val reply: Message) {
    fun answer(position: RectF?, onFinished: () -> Unit) {
        val data = Bundle()
        if (position != null) data.putParcelable("gesture_nav_contract_icon_position", position)
        data.putParcelable("gesture_nav_contract_finish_callback", Message.obtain().apply { replyTo = Messenger(Handler(Looper.getMainLooper()) { onFinished(); true }) })
        val m = Message.obtain().apply { copyFrom(reply); this.data = data }
        try { m.replyTo.send(m) } catch (e: RemoteException) { onFinished() }
    }

    companion object {
        private const val KEY = "gesture_nav_contract_v1"
        fun from(i: Intent): ReturnContract? = runCatching {
            if (Build.VERSION.SDK_INT < 30) return null
            val b = i.getBundleExtra(KEY) ?: return null
            i.removeExtra(KEY)
            val c = b.get<ComponentName>(Intent.EXTRA_COMPONENT_NAME); val u = b.get<UserHandle>(Intent.EXTRA_USER); val m = b.get<Message>("android.intent.extra.REMOTE_CALLBACK")
            if (c == null || u == null || m?.replyTo == null) null else ReturnContract(c, u, m)
        }.getOrNull()

        @Suppress("DEPRECATION") private inline fun <reified T : Parcelable> Bundle.get(k: String): T? = getParcelable(k) as? T
    }
}
