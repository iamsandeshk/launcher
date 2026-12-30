package com.uxlancher.launcher.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

fun interface HttpGet { suspend fun get(url: String): String }

/** Small HTTPS GET for the two JSON services. Sends no identifying headers. */
object DefaultHttp : HttpGet {
    private const val MAX = 512 * 1024
    override suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://"))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Android")
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { s ->
                val b = ByteArray(8192)
                while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > MAX) throw IOException("Response too large") }
            }
            out.toString("UTF-8")
        } finally { c.disconnect() }
    }
}
