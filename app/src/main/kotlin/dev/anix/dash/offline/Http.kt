package dev.anix.dash.offline

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Small blocking HTTP helpers. Call from a background thread. */
object Http {
    private const val AGENT = "RideDash/0.2 (personal motorcycle dashboard)"

    fun get(url: String, timeoutMs: Int = 12_000): String {
        val c = open(url, timeoutMs)
        try {
            val code = c.responseCode
            if (code !in 200..299 && code != 400) throw IOException("HTTP $code")
            return (if (code == 400) c.errorStream else c.inputStream).bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun bytes(url: String): ByteArray? {
        val c = open(url, 15_000)
        try {
            if (c.responseCode == 204 || c.responseCode == 404) return null
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /** Downloads to [dest] through a `.part` file. [progress] gets (bytes so far, total or -1). */
    fun download(url: String, dest: File, progress: (Long, Long) -> Unit) {
        val part = File(dest.parentFile, dest.name + ".part")
        val c = open(url, 20_000)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode} for ${dest.name}")
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("${dest.name} was cut off")
            if (!part.renameTo(dest)) throw IOException("couldn't save ${dest.name}")
        } finally {
            c.disconnect()
            part.delete()
        }
    }

    /** Follows a short link's redirects and returns the final URL (or the last one seen). */
    fun expand(url: String): String {
        var current = url
        repeat(6) {
            val c = open(current, 8_000).apply { instanceFollowRedirects = false }
            try {
                val next = c.getHeaderField("Location") ?: return current
                current = URL(URL(current), next).toString()
            } finally {
                c.disconnect()
            }
        }
        return current
    }

    private fun open(url: String, timeoutMs: Int) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        setRequestProperty("User-Agent", AGENT)
    }
}
