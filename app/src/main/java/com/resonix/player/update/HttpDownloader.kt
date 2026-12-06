package com.resonix.player.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The two kinds of request the updater makes — a small text answer, and a file — with timeouts, redirects (GitHub sends
 * a release file on to another host), a size limit for text, progress for files, and the SHA-256 of what was
 * downloaded. Plain `HttpURLConnection`, so the app needs no networking library. Only https is accepted unless
 * [requireHttps] is switched off (for tests).
 */
class HttpDownloader(
    private val userAgent: String,
    private val requireHttps: Boolean = true,
) {

    class DownloadException(message: String) : IOException(message)

    /** The body of [url] as text, at most [maxBytes] long. */
    fun getText(url: String, maxBytes: Int = 1_000_000, accept: String = "application/vnd.github+json"): String {
        val c = open(url, accept)
        try {
            check(c)
            val bytes = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw DownloadException("The answer is too big")
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Downloads [url] to [dest] (through a `.part` file, so a half-finished download is never mistaken for a whole one)
     * and returns its SHA-256 in lower case. [onProgress] gets (bytes so far, total or -1); [isActive] is asked between
     * blocks and a false stops the download (the partial file is removed).
     */
    fun download(
        url: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        isActive: () -> Boolean = { true },
    ): String {
        val part = File(dest.parentFile, dest.name + ".part")
        dest.parentFile?.mkdirs()
        val c = open(url, "application/octet-stream")
        try {
            check(c)
            val total = c.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastReport = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (!isActive()) {
                            part.delete()
                            throw DownloadException("Cancelled")
                        }
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val now = System.nanoTime()
                        if (now - lastReport > 100_000_000L) {
                            lastReport = now
                            onProgress(done, total)
                        }
                    }
                }
            }
            if (total >= 0 && done != total) {
                part.delete()
                throw DownloadException("The download stopped early ($done of $total bytes)")
            }
            onProgress(done, total)
            dest.delete()
            if (!part.renameTo(dest)) {
                part.delete()
                throw DownloadException("Could not save the file")
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String, accept: String): HttpURLConnection {
        if (requireHttps && !url.startsWith("https://", ignoreCase = true)) throw DownloadException("Not a secure address")
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept", accept)
        return c
    }

    private fun check(c: HttpURLConnection) {
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            throw DownloadException(
                when (code) {
                    403, 429 -> "GitHub is limiting requests for now — try again in a little while"
                    404 -> "Nothing was found there (no release yet?)"
                    else -> "The server answered $code"
                },
            )
        }
    }
}
