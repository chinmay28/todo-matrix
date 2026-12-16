package io.github.chinmay28.todomatrix.core

/** What one probe of a server found ([ServerProbe]); a failure says why in plain words ([Reasons]). */
sealed class ProbeOutcome {
    data object Healthy : ProbeOutcome()

    data class Failed(val reason: String) : ProbeOutcome()
}

/** What to do after a round of probes, or after the page failed to load ([Failover.next], [Failover.loadFailed]). */
sealed class FailoverAction {
    /** All is well: probe again after the step's delay. */
    data object Keep : FailoverAction()

    /** The server in use failed once: probe it again, soon, before deciding anything. */
    data object Reprobe : FailoverAction()

    /** The server in use is unreachable: probe the others now ([Failover.targets]). */
    data object Search : FailoverAction()

    /** Switch to entry [index] — load its start page and make it the one in use — and announce [event]. */
    data class SwitchTo(val index: Int, val event: FailoverEvent) : FailoverAction()

    /**
     * No server answers: stay, say so, keep probing them all. [event] is
     * the announcement — made once, when this starts, and only where there
     * was another server to try (with one there is no failover to report).
     */
    data class NoneReachable(val event: FailoverEvent?) : FailoverAction()

    /** The server in use answers again after none did: reload it where it is. Not a failover. */
    data object Recovered : FailoverAction()

    /** An earlier server answers again and [Failover.FAIL_BACK] is on: go back to it, unannounced. */
    data class FailBack(val index: Int) : FailoverAction()
}

/** The new state, what to do, and how long until the next round (0: now). */
data class FailoverStep(val state: Failover, val action: FailoverAction, val delayMs: Long)

/**
 * Failover between the servers of a [ServerList], as a pure state machine:
 * no threads, no clock of its own, no I/O. The app runs the timer and the
 * probes; this says, each time, which servers to probe ([targets]) and what
 * their answers mean ([next]).
 *
 * - The server in use is probed every [INTERVAL_MS]. It is declared
 *   unreachable after [FAILURES] consecutive failures — one dropped packet
 *   moves nobody mid-edit — and a first failure is re-probed after
 *   [REPROBE_MS] rather than a whole interval.
 * - A page that failed to load counts as a failed probe and is re-probed at
 *   once ([loadFailed]).
 * - Declared unreachable, the others are probed and the first in list
 *   order that answers is switched to. The list is never reordered.
 * - If none answers: stay, announce it once, and probe them all every
 *   interval; the first to answer is switched to (a failover too) — or, if
 *   that is the one in use, it is simply reloaded.
 * - No automatic fail-back ([FAIL_BACK]): a server earlier in the list that
 *   comes back is not switched to by itself, because that would reload the
 *   page under the person using it. They go back by picking it.
 *
 * [active] is an index into the list the caller holds; a list that changes
 * (an edit, a manual switch) starts a new machine at its active entry.
 */
data class Failover(
    val active: Int,
    val failures: Int = 0,
    val phase: Phase = Phase.WATCHING,
    /** Why [active] was declared unreachable (or last failed). */
    val reason: String = "",
) {
    enum class Phase {
        /** Probing the server in use. */
        WATCHING,

        /** The server in use is unreachable; probing the others. */
        SEARCHING,

        /** None answered; probing them all. */
        NONE_REACHABLE,
    }

    /** The entries to probe this round, in list order. */
    fun targets(size: Int, failBack: Boolean = FAIL_BACK): List<Int> = when (phase) {
        Phase.WATCHING -> if (failBack) (0..active).toList() else listOf(active)
        Phase.SEARCHING -> (0 until size).filter { it != active }
        Phase.NONE_REACHABLE -> (0 until size).toList()
    }

    /**
     * What a round's [results] (index → outcome, for [targets]) mean, over
     * [servers] — the list the indices are into. [now] stamps an event.
     */
    fun next(results: Map<Int, ProbeOutcome>, servers: List<ServerEntry>, now: Long, failBack: Boolean = FAIL_BACK): FailoverStep {
        val healthy = { i: Int -> results[i] == ProbeOutcome.Healthy }
        return when (phase) {
            Phase.WATCHING -> {
                if (failBack) {
                    (0 until active).firstOrNull(healthy)?.let { return FailoverStep(Failover(it), FailoverAction.FailBack(it), INTERVAL_MS) }
                }
                when (val r = results[active] ?: ProbeOutcome.Failed(Reasons.NO_ANSWER)) {
                    ProbeOutcome.Healthy -> FailoverStep(Failover(active), FailoverAction.Keep, INTERVAL_MS)
                    is ProbeOutcome.Failed -> failed(r.reason, servers, now)
                }
            }
            Phase.SEARCHING -> {
                val to = targets(servers.size).firstOrNull(healthy)
                if (to != null) switchTo(to, servers, now) else noneReachable(servers, now)
            }
            Phase.NONE_REACHABLE -> {
                val latest = (results[active] as? ProbeOutcome.Failed)?.reason ?: reason
                when (val to = (servers.indices).firstOrNull(healthy)) {
                    null -> FailoverStep(copy(reason = latest), FailoverAction.Keep, INTERVAL_MS)
                    active -> FailoverStep(Failover(active), FailoverAction.Recovered, INTERVAL_MS)
                    else -> copy(reason = latest).switchTo(to, servers, now)
                }
            }
        }
    }

    /**
     * The page's main frame failed to load (a network error — not an HTTP
     * answer from the app itself): a failed probe, re-probed at once. Null
     * when there is nothing to do — a search or a none-reachable round is
     * already under way.
     */
    fun loadFailed(why: String, servers: List<ServerEntry>, now: Long): FailoverStep? {
        if (phase != Phase.WATCHING) return null
        val step = failed(why, servers, now)
        return if (step.action == FailoverAction.Reprobe) step.copy(delayMs = 0) else step
    }

    private fun failed(why: String, servers: List<ServerEntry>, now: Long): FailoverStep {
        val n = failures + 1
        if (n < FAILURES) return FailoverStep(copy(failures = n, reason = why), FailoverAction.Reprobe, REPROBE_MS)
        val declared = copy(failures = n, reason = why, phase = Phase.SEARCHING)
        // Nobody else to try: straight to "none reachable".
        if (servers.size <= 1) return declared.noneReachable(servers, now)
        return FailoverStep(declared, FailoverAction.Search, 0)
    }

    private fun switchTo(to: Int, servers: List<ServerEntry>, now: Long): FailoverStep {
        val event = FailoverEvent(now, FailoverKind.FAILOVER, servers[active], servers[to], reason)
        return FailoverStep(Failover(to), FailoverAction.SwitchTo(to, event), INTERVAL_MS)
    }

    private fun noneReachable(servers: List<ServerEntry>, now: Long): FailoverStep {
        val event = if (servers.size >= 2) FailoverEvent(now, FailoverKind.NONE_REACHABLE, servers[active], null, reason) else null
        return FailoverStep(copy(phase = Phase.NONE_REACHABLE), FailoverAction.NoneReachable(event), INTERVAL_MS)
    }

    companion object {
        /** How often the server in use is probed while its page is on screen, and every server while none answers. */
        const val INTERVAL_MS = 15_000L

        /** How soon a first failure is probed again. */
        const val REPROBE_MS = 3_000L

        /** Consecutive failures that declare a server unreachable. */
        const val FAILURES = 2

        /** A probe's limits. */
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 5_000

        /**
         * Whether an earlier server that answers again is switched back to
         * by itself. Off: that would reload the page under whoever is using
         * it; they go back by picking it in the list.
         */
        const val FAIL_BACK = false
    }
}

/**
 * Why a server was declared unreachable, in the plain words the journal
 * shows. The probe ([ServerProbe]) and the web view's load errors are both
 * worded here.
 */
object Reasons {
    const val TIMED_OUT = "timed out"
    const val REFUSED = "connection refused"
    const val NAME_NOT_FOUND = "name not found"
    const val NO_ROUTE = "no route to the server"
    const val CERTIFICATE = "certificate not trusted"
    const val SECURE_FAILED = "secure connection failed"
    const val NOT_THE_APP = "not a To Do Matrix server"
    const val NO_ANSWER = "no answer"
    const val FAILED = "connection failed"
    const val PAGE_FAILED = "the page did not load"

    fun http(status: Int): String = "HTTP $status"

    /**
     * A web view's main-frame load error (`WebViewClient.ERROR_*`), in the
     * same words a probe would use. The codes are Android's, which never
     * change: HOST_LOOKUP -2, CONNECT -6, TIMEOUT -8, FAILED_SSL_HANDSHAKE -11.
     */
    fun webViewError(code: Int): String = when (code) {
        -2 -> NAME_NOT_FOUND
        -6 -> REFUSED
        -8 -> TIMED_OUT
        -11 -> SECURE_FAILED
        else -> PAGE_FAILED
    }
}
