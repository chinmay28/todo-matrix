package io.github.chinmay28.todomatrix

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.chinmay28.todomatrix.core.Failover
import io.github.chinmay28.todomatrix.core.FailoverAction
import io.github.chinmay28.todomatrix.core.FailoverEvent
import io.github.chinmay28.todomatrix.core.FailoverStep
import io.github.chinmay28.todomatrix.core.ServerEntry
import io.github.chinmay28.todomatrix.core.ServerList
import io.github.chinmay28.todomatrix.core.ServerProbe
import java.util.concurrent.Executors

/**
 * Carries the server mode's failover: the clock and the probes around
 * [Failover], which decides everything (when a server is unreachable, which
 * one to move to, what is announced). Runs only while a server's page is on
 * screen and the app is in front ([start]/[stop]); never in the phone mode.
 *
 * Every probe runs off the main thread, all of a round's at once; the answer
 * comes back to the main thread, where it is dropped if anything changed in
 * the meantime (a manual switch, a page that failed, the app leaving the
 * front) — [epoch] counts those.
 */
class ServerWatch(private val probe: ServerProbe, private val listener: Listener) {
    interface Listener {
        /** Load [index]'s start page and make it the one in use; announce [event]. */
        fun switchTo(index: Int, event: FailoverEvent)

        /** An earlier server, gone back to by itself (only with [Failover.FAIL_BACK] on). */
        fun failBack(index: Int)

        /** None answered: [event] is the announcement, made once (null: nothing to announce). */
        fun noneReachable(event: FailoverEvent?)

        /** The server in use answers again after none did: reload it. */
        fun recovered()
    }

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "probe").apply { isDaemon = true } }

    private var servers: List<ServerEntry> = emptyList()
    private var state = Failover(0)
    private var epoch = 0
    private var running = false

    /** While no server answers: the page bar says so, with Retry. */
    var noneReachable by mutableStateOf(false)
        private set

    private val tick = Runnable { round() }

    /**
     * The list or the server in use is now [list]. Anything but the move
     * this watch made itself starts over at the server in use.
     */
    fun follow(list: ServerList) {
        if (list.entries == servers && list.activeIndex == state.active) return
        servers = list.entries
        state = Failover(list.activeIndex)
        noneReachable = false
        epoch++
        if (running) schedule(Failover.INTERVAL_MS)
    }

    /** The page is on screen and the app in front: probe now, then on the policy's clock. */
    fun start() {
        if (running) return
        running = true
        epoch++
        main.removeCallbacks(tick)
        round()
    }

    fun stop() {
        running = false
        epoch++
        main.removeCallbacks(tick)
    }

    /** The page's main frame failed to load: a failed probe, re-probed at once. */
    fun loadFailed(why: String) {
        if (!running) return
        val step = state.loadFailed(why, servers, System.currentTimeMillis()) ?: return
        epoch++
        apply(step)
    }

    /** Retry, from the page bar or the cannot-reach screen: a round now. */
    fun retry() {
        if (!running) return
        epoch++
        main.removeCallbacks(tick)
        round()
    }

    private fun schedule(ms: Long) {
        main.removeCallbacks(tick)
        main.postDelayed(tick, ms)
    }

    private fun round() {
        if (!running || servers.isEmpty()) return
        val at = epoch
        val list = servers
        val targets = state.targets(list.size).associateWith { list[it].origin }
        pool.execute {
            val results = probe.probeAll(targets, pool)
            main.post {
                if (at == epoch && running) apply(state.next(results, list, System.currentTimeMillis()))
            }
        }
    }

    private fun apply(step: FailoverStep) {
        state = step.state
        noneReachable = state.phase == Failover.Phase.NONE_REACHABLE
        when (val a = step.action) {
            is FailoverAction.SwitchTo -> listener.switchTo(a.index, a.event)
            is FailoverAction.FailBack -> listener.failBack(a.index)
            is FailoverAction.NoneReachable -> listener.noneReachable(a.event)
            FailoverAction.Recovered -> listener.recovered()
            FailoverAction.Keep, FailoverAction.Reprobe, FailoverAction.Search -> Unit
        }
        if (!running) return
        if (step.delayMs <= 0L) {
            main.removeCallbacks(tick)
            round()
        } else {
            schedule(step.delayMs)
        }
    }
}
