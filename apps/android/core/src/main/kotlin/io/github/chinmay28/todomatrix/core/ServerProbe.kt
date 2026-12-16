package io.github.chinmay28.todomatrix.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ExecutorService
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * What a healthy To Do Matrix server answers. Its only health endpoint
 * that says *To Do Matrix* is the page itself: `/healthz` answers a bare
 * `{"ok":true}` that any server could, and `/api/sync` answers only when
 * sync is turned on there (404 from an older server or with it off) — and
 * failover must not depend on sync. So a server is healthy when `GET /`
 * answers 200 with the app shell: index.html, which names the app in its
 * `<title>` and its `apple-mobile-web-app-title`. That is also exactly what
 * the web view is about to load. `ServerHealthTest` reads the repository's
 * index.html, so a change to the shell that would hide the marker fails
 * there.
 */
object ServerHealth {
    /** Where the probe asks: the start page the web view loads. */
    const val PATH = "/"

    /** How much of the answer is read: the shell is about 1.5 kB. */
    const val MAX_BYTES = 256 * 1024

    private val marker = Regex(
        """<title>\s*To Do Matrix\s*</title>|<meta\s+name=["']apple-mobile-web-app-title["']\s+content=["']To Do Matrix["']""",
        RegexOption.IGNORE_CASE,
    )

    /** An answer's verdict: [status] and the start of its [body]. */
    fun judge(status: Int, body: String): ProbeOutcome = when {
        status != 200 -> ProbeOutcome.Failed(Reasons.http(status))
        marker.containsMatchIn(body) -> ProbeOutcome.Healthy
        else -> ProbeOutcome.Failed(Reasons.NOT_THE_APP)
    }
}

/**
 * One probe of a server: `GET /` with short limits (5 s to connect, 5 s per
 * read), judged by [ServerHealth]. Plain `java.net`, so it runs — and is
 * tested against real local servers — on any JVM. Blocking: the app calls it
 * off the main thread.
 */
class ServerProbe(
    private val connectTimeoutMs: Int = Failover.CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = Failover.READ_TIMEOUT_MS,
    private val userAgent: String = "TodoMatrixApp",
) {
    fun probe(origin: ServerOrigin): ProbeOutcome = try {
        val c = URI("$origin${ServerHealth.PATH}").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = connectTimeoutMs
            c.readTimeout = readTimeoutMs
            // A redirect leads off the origin the web view is locked to.
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("Accept", "text/html")
            c.setRequestProperty("Cache-Control", "no-cache")
            c.setRequestProperty("User-Agent", userAgent)
            val status = c.responseCode
            val body = if (status == 200) read(c) else ""
            ServerHealth.judge(status, body)
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        ProbeOutcome.Failed(reasonOf(e))
    } catch (e: RuntimeException) {
        // A URL the platform will not open, or cleartext it refuses.
        ProbeOutcome.Failed(Reasons.FAILED)
    }

    /**
     * Probes [targets] (index → server) all at once on [pool], and waits for
     * every answer: a round takes as long as its slowest server, never the
     * sum of them. Blocking.
     */
    fun probeAll(targets: Map<Int, ServerOrigin>, pool: ExecutorService): Map<Int, ProbeOutcome> {
        val pending = targets.mapValues { (_, origin) -> pool.submit<ProbeOutcome> { probe(origin) } }
        return pending.mapValues { (_, f) ->
            try {
                f.get()
            } catch (_: Exception) {
                ProbeOutcome.Failed(Reasons.FAILED)
            }
        }
    }

    private fun read(c: HttpURLConnection): String {
        val out = ByteArrayOutputStream()
        c.inputStream.use { input ->
            val buf = ByteArray(8 * 1024)
            while (out.size() < ServerHealth.MAX_BYTES) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        }
        return out.toString("UTF-8")
    }

    companion object {
        /** A failed connection, in the journal's words. */
        fun reasonOf(e: IOException): String = when (e) {
            is SocketTimeoutException -> Reasons.TIMED_OUT
            is UnknownHostException -> Reasons.NAME_NOT_FOUND
            is NoRouteToHostException -> Reasons.NO_ROUTE
            is ConnectException -> if (e.message?.contains("timed out", ignoreCase = true) == true) Reasons.TIMED_OUT else Reasons.REFUSED
            is SSLHandshakeException, is SSLPeerUnverifiedException -> Reasons.CERTIFICATE
            is SSLException -> Reasons.SECURE_FAILED
            else -> Reasons.FAILED
        }
    }
}
