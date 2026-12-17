package io.github.chinmay28.todomatrix.core

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The probe against real HTTP servers on this machine (an ephemeral port
 * each): the only way the network half of failover is exercised without a
 * phone.
 */
class ServerProbeTest {
    /** The web app's own shell: what serve.mjs answers for `/`. */
    private val shell = File("../../../index.html").readText()

    private val servers = mutableListOf<HttpServer>()
    private val release = CountDownLatch(1)

    private fun serve(status: Int, body: String, delayMs: Long = 0): ServerOrigin {
        val s = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        s.executor = Executors.newCachedThreadPool()
        s.createContext("/") { ex ->
            if (delayMs > 0) release.await(delayMs, TimeUnit.MILLISECONDS)
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
            ex.close()
        }
        s.start()
        servers += s
        return ServerOrigin("http", "127.0.0.1", s.address.port)
    }

    @After
    fun stop() {
        release.countDown()
        servers.forEach { it.stop(0) }
    }

    private val probe = ServerProbe(connectTimeoutMs = 1_000, readTimeoutMs = 400)

    @Test
    fun theWebAppsOwnShellIsHealthy() {
        assertEquals(ProbeOutcome.Healthy, ServerHealth.judge(200, shell))
        assertEquals(ProbeOutcome.Healthy, probe.probe(serve(200, shell)))
    }

    @Test
    fun eitherMarkerIsEnough() {
        assertEquals(ProbeOutcome.Healthy, ServerHealth.judge(200, "<html><head><title>To Do Matrix</title>"))
        assertEquals(ProbeOutcome.Healthy, ServerHealth.judge(200, """<meta name="apple-mobile-web-app-title" content="To Do Matrix" />"""))
    }

    @Test
    fun anotherAppIsNotAToDoMatrixServer() {
        val other = "<!doctype html><title>HostMan</title><div id=root></div>"
        assertEquals(ProbeOutcome.Failed("not a To Do Matrix server"), probe.probe(serve(200, other)))
        // /healthz's answer, which any server could give, is not enough.
        assertEquals(ProbeOutcome.Failed("not a To Do Matrix server"), ServerHealth.judge(200, """{"ok":true}"""))
    }

    @Test
    fun aServerErrorIsItsStatus() {
        assertEquals(ProbeOutcome.Failed("HTTP 503"), probe.probe(serve(503, "busy")))
        assertEquals(ProbeOutcome.Failed("HTTP 404"), probe.probe(serve(404, "")))
        // A redirect leads off the origin the web view is locked to: not followed.
        assertEquals(ProbeOutcome.Failed("HTTP 302"), probe.probe(serve(302, "")))
    }

    @Test
    fun aClosedPortIsRefused() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertEquals(ProbeOutcome.Failed("connection refused"), probe.probe(ServerOrigin("http", "127.0.0.1", port)))
    }

    @Test
    fun aServerThatNeverAnswersTimesOut() {
        val started = System.nanoTime()
        assertEquals(ProbeOutcome.Failed("timed out"), probe.probe(serve(200, shell, delayMs = 10_000)))
        // Within the limits, not the server's ten seconds.
        val ms = (System.nanoTime() - started) / 1_000_000
        assert(ms < 5_000) { "took $ms ms" }
    }

    @Test
    fun aListenerThatNeverSpeaksTimesOut() {
        // Accepts the connection (the backlog does) and never reads or answers.
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { s ->
            assertEquals(ProbeOutcome.Failed("timed out"), probe.probe(ServerOrigin("http", "127.0.0.1", s.localPort)))
        }
    }

    @Test
    fun aRoundProbesEveryTargetAtOnce() {
        val pool = Executors.newCachedThreadPool()
        try {
            val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
            val started = System.nanoTime()
            val slow = ServerProbe(connectTimeoutMs = 1_000, readTimeoutMs = 1_500)
            val results = slow.probeAll(
                mapOf(
                    0 to serve(200, shell, delayMs = 10_000),
                    1 to serve(200, shell, delayMs = 10_000),
                    2 to ServerOrigin("http", "127.0.0.1", closed),
                    3 to serve(200, shell),
                ),
                pool,
            )
            assertEquals(
                mapOf(
                    0 to ProbeOutcome.Failed("timed out"),
                    1 to ProbeOutcome.Failed("timed out"),
                    2 to ProbeOutcome.Failed("connection refused"),
                    3 to ProbeOutcome.Healthy,
                ),
                results,
            )
            // Two read timeouts side by side, not one after the other.
            val ms = (System.nanoTime() - started) / 1_000_000
            assert(ms < 2_700) { "took $ms ms" }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun failuresAreWordedPlainly() {
        assertEquals("timed out", ServerProbe.reasonOf(SocketTimeoutException()))
        assertEquals("name not found", ServerProbe.reasonOf(UnknownHostException("pi.local")))
        assertEquals("connection refused", ServerProbe.reasonOf(ConnectException("Connection refused")))
        assertEquals("timed out", ServerProbe.reasonOf(ConnectException("connect timed out")))
        assertEquals("no route to the server", ServerProbe.reasonOf(NoRouteToHostException()))
        assertEquals("certificate not trusted", ServerProbe.reasonOf(SSLHandshakeException("bad cert")))
        assertEquals("secure connection failed", ServerProbe.reasonOf(SSLException("eh")))
        assertEquals("connection failed", ServerProbe.reasonOf(IOException("eh")))
    }

    @Test
    fun theProbesLimitsAreTheSpecs() {
        assertEquals(5_000, Failover.CONNECT_TIMEOUT_MS)
        assertEquals(5_000, Failover.READ_TIMEOUT_MS)
        assertEquals("/", ServerHealth.PATH)
    }
}
