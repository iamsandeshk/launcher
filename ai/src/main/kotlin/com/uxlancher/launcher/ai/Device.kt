package com.uxlancher.launcher.ai

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

data class DeviceContext(val charging: Boolean = false, val battery: Int = 100, val headphones: String? = null)

object DeviceSignals {
    /** Listens only while collected, which is while home is on screen. */
    fun flow(c: Context): Flow<DeviceContext> = callbackFlow {
        var now = DeviceContext()
        val audio = c.getSystemService(AudioManager::class.java)
        fun headphones() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { d ->
            d.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET) || Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }?.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL } ?: if (audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }) "Headphones" else null
        fun battery(i: Intent?) { i ?: return
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            now = now.copy(charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0, battery = if (l >= 0 && s > 0) l * 100 / s else now.battery); trySend(now) }
        val r = object : BroadcastReceiver() { override fun onReceive(x: Context?, i: Intent?) = battery(i) }
        battery(c.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(a: Array<out AudioDeviceInfo>?) { now = now.copy(headphones = headphones()); trySend(now) }
            override fun onAudioDevicesRemoved(a: Array<out AudioDeviceInfo>?) { now = now.copy(headphones = headphones()); trySend(now) }
        }
        audio.registerAudioDeviceCallback(cb, null)
        awaitClose { c.unregisterReceiver(r); audio.unregisterAudioDeviceCallback(cb) }
    }.conflate().distinctUntilChanged()
}

object CalendarReader {
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    suspend fun upcoming(c: Context, hours: Long = 36): List<Event> = withContext(Dispatchers.IO) {
        if (!allowed(c)) return@withContext emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, now + hours * 3600_000) }.build()
        val out = ArrayList<Event>()
        runCatching {
            c.contentResolver.query(uri, arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.CALENDAR_COLOR), "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}", null, CalendarContract.Instances.BEGIN)?.use { q ->
                while (q.moveToNext() && out.size < 20) {
                    val allDay = q.getInt(4) == 1
                    // All-day events are stored in UTC; shift them to local midnight.
                    val shift = if (allDay) -java.util.TimeZone.getDefault().getOffset(q.getLong(2)).toLong() else 0L
                    out += Event(q.getLong(0), q.getString(1).orEmpty().ifBlank { "Event" }, q.getLong(2) + shift, q.getLong(3) + shift, allDay, q.getString(5).orEmpty(), q.getString(6).orEmpty(), q.getInt(7))
                }
            }
        }
        out.filter { it.end > now }.sortedWith(compareBy({ it.allDay }, { it.start }))
    }
}

/** Copied text. The content is read only on request, only by a focused window, and is never written anywhere. */
object ClipReader {
    /** A stamp of the current clip without reading its content (this does not trigger the "pasted" notice). */
    fun stamp(c: Context): Long? {
        val d = c.getSystemService(ClipboardManager::class.java).primaryClipDescription ?: return null
        if (!d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !d.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return null
        // Password managers mark secrets as sensitive; those are never touched.
        if (d.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return null
        return d.timestamp
    }
    fun read(c: Context, focused: Boolean): String? = if (!focused || stamp(c) == null) null else
        runCatching { c.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.take(4000)?.takeIf { it.isNotBlank() } }.getOrNull()
}

data class SpeechState(val listening: Boolean = false, val text: String = "", val final: Boolean = false, val level: Float = 0f, val error: String? = null)

object Voice {
    fun available(c: Context) = SpeechRecognizer.isRecognitionAvailable(c) || onDevice(c)
    fun onDevice(c: Context) = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c)

    /** Uses the on-device recogniser where the phone has one. Collect on the main thread; cancelling stops the microphone. */
    fun listen(c: Context): Flow<SpeechState> = callbackFlow {
        val r = if (Build.VERSION.SDK_INT >= 31 && onDevice(c)) SpeechRecognizer.createOnDeviceSpeechRecognizer(c) else SpeechRecognizer.createSpeechRecognizer(c)
        var s = SpeechState(listening = true)
        fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { trySend(s) }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(v: Float) { s = s.copy(level = ((v + 2) / 12).coerceIn(0f, 1f)); trySend(s) }
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(b: Bundle?) { text(b).takeIf { it.isNotEmpty() }?.let { s = s.copy(text = it); trySend(s) } }
            override fun onEvent(t: Int, b: Bundle?) = Unit
            override fun onResults(b: Bundle?) { trySend(SpeechState(false, text(b), final = true)); close() }
            override fun onError(e: Int) {
                trySend(SpeechState(error = when (e) { SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I did not hear anything."; SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone access is off."; SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech needs a connection on this phone."; else -> "Speech is not available right now." })); close()
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        awaitClose { r.destroy() }
    }.conflate()
}

/** Turns a confirmed action into an intent. The dialler, mail app and calendar show the result; the user finishes there. */
object ActionIntents {
    fun dial(number: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    fun email(to: String, subject: String, body: String) = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to, "@"))).putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)
    fun maps(place: String, directions: Boolean) = Intent(Intent.ACTION_VIEW, if (directions) Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(place)) else Uri.parse("geo:0,0?q=" + Uri.encode(place)))
    fun link(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(if (url.startsWith("http", true)) url else "https://$url"))
    fun event(title: String, start: LocalDateTime, minutes: Int, location: String): Intent {
        val ms = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, title).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + minutes * 60_000L).putExtra(CalendarContract.Events.EVENT_LOCATION, location)
    }

    /** [resolve] turns a contact name into a number or address. Reminder, search, open and layout actions are handled by the launcher. */
    fun of(a: AssistantAction, resolve: (String) -> String?): Intent? = when (a) {
        is AssistantAction.Call -> if (a.who.count(Char::isDigit) >= 3) dial(a.who) else resolve(a.who)?.let(::dial) ?: Intent(Intent.ACTION_DIAL)
        is AssistantAction.Email -> email(if ('@' in a.to) a.to else resolve(a.to).orEmpty(), a.subject, a.body)
        is AssistantAction.Maps -> maps(a.place, a.directions)
        is AssistantAction.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, a.seconds).putExtra(AlarmClock.EXTRA_MESSAGE, a.label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        is AssistantAction.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.time.hour).putExtra(AlarmClock.EXTRA_MINUTES, a.time.minute).putExtra(AlarmClock.EXTRA_MESSAGE, a.label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        is AssistantAction.CalendarEvent -> event(a.title, a.start, a.minutes, a.location)
        is AssistantAction.Focus, is AssistantAction.Note, is AssistantAction.Reminder, is AssistantAction.Search, is AssistantAction.OpenApp, is AssistantAction.ToggleLayout -> null
    }

    fun lookup(c: Context, name: String, email: Boolean): String? {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val base = if (email) ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI else ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI
        val col = if (email) ContactsContract.CommonDataKinds.Email.ADDRESS else ContactsContract.CommonDataKinds.Phone.NUMBER
        return runCatching { c.contentResolver.query(base.buildUpon().appendPath(name).build(), arrayOf(col), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
    }
}
