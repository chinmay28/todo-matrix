package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailoverTest {
    private val a = ServerEntry(ServerOrigin("http", "a.local", 8688), "A")
    private val b = ServerEntry(ServerOrigin("http", "b.local", 8688), "B")
    private val c = ServerEntry(ServerOrigin("http", "c.local", 8688))
    private val three = listOf(a, b, c)
    private val ok = ProbeOutcome.Healthy
    private fun down(why: String = Reasons.REFUSED) = ProbeOutcome.Failed(why)
    private val now = 1_000L

    /** Runs rounds from [start], answering each target from [answer], until [rounds] are done. */
    private fun run(start: Failover, servers: List<ServerEntry>, rounds: Int, answer: (Int) -> ProbeOutcome): List<FailoverStep> {
        var s = start
        return (1..rounds).map {
            val step = s.next(s.targets(servers.size).associateWith(answer), servers, now)
            s = step.state
            step
        }
    }

    @Test
    fun aHealthyServerIsProbedAloneEveryInterval() {
        val f = Failover(0)
        assertEquals(listOf(0), f.targets(3))
        val step = f.next(mapOf(0 to ok), three, now)
        assertEquals(FailoverStep(Failover(0), FailoverAction.Keep, Failover.INTERVAL_MS), step)
        assertEquals(15_000L, Failover.INTERVAL_MS)
    }

    @Test
    fun oneFailedProbeMovesNobody() {
        val step = Failover(0).next(mapOf(0 to down(Reasons.TIMED_OUT)), three, now)
        assertEquals(FailoverAction.Reprobe, step.action)
        assertEquals(Failover.REPROBE_MS, step.delayMs)
        assertEquals(1, step.state.failures)
        assertEquals(Failover.Phase.WATCHING, step.state.phase)
        // And an answer after it forgets it: failures must be consecutive.
        val back = step.state.next(mapOf(0 to ok), three, now)
        assertEquals(Failover(0), back.state)
        assertEquals(FailoverAction.Keep, back.action)
        assertEquals(FailoverAction.Reprobe, back.state.next(mapOf(0 to down()), three, now).action)
    }

    @Test
    fun twoConsecutiveFailuresDeclareItUnreachableAndTheOthersAreProbed() {
        val steps = run(Failover(0), three, 2) { down(Reasons.TIMED_OUT) }
        assertEquals(FailoverAction.Search, steps[1].action)
        assertEquals(0L, steps[1].delayMs)
        val s = steps[1].state
        assertEquals(Failover.Phase.SEARCHING, s.phase)
        assertEquals(Reasons.TIMED_OUT, s.reason)
        // The others, in list order, skipping the one in use.
        assertEquals(listOf(1, 2), s.targets(3))
        assertEquals(listOf(0, 2), Failover(1, phase = Failover.Phase.SEARCHING).targets(3))
    }

    @Test
    fun theFirstToAnswerInListOrderIsSwitchedTo() {
        val searching = Failover(0, 2, Failover.Phase.SEARCHING, Reasons.http(503))
        val step = searching.next(mapOf(1 to ok, 2 to ok), three, now)
        val event = FailoverEvent(now, FailoverKind.FAILOVER, a, b, "HTTP 503")
        assertEquals(FailoverAction.SwitchTo(1, event), step.action)
        assertEquals(Failover(1), step.state)
        assertEquals(Failover.INTERVAL_MS, step.delayMs)
        // Not the first in the list: the next one after it that answers.
        val later = searching.next(mapOf(1 to down(), 2 to ok), three, now)
        assertEquals(2, (later.action as FailoverAction.SwitchTo).index)
        // From the middle of the list, an earlier one is just as good.
        val mid = Failover(1, 2, Failover.Phase.SEARCHING, "x").next(mapOf(0 to ok, 2 to ok), three, now)
        assertEquals(0, (mid.action as FailoverAction.SwitchTo).index)
    }

    @Test
    fun noneAnsweringIsAnnouncedOnceAndAllAreProbedFromThenOn() {
        val searching = Failover(0, 2, Failover.Phase.SEARCHING, Reasons.REFUSED)
        val step = searching.next(mapOf(1 to down(), 2 to down()), three, now)
        val event = FailoverEvent(now, FailoverKind.NONE_REACHABLE, a, null, Reasons.REFUSED)
        assertEquals(FailoverAction.NoneReachable(event), step.action)
        assertEquals(Failover.Phase.NONE_REACHABLE, step.state.phase)
        assertEquals(Failover.INTERVAL_MS, step.delayMs)
        assertEquals(listOf(0, 1, 2), step.state.targets(3))
        // Later rounds where still nobody answers: nothing more is announced.
        val more = run(step.state, three, 5) { down() }
        assertTrue(more.all { it.action == FailoverAction.Keep && it.delayMs == Failover.INTERVAL_MS })
    }

    @Test
    fun recoveringFromNoneReachableIsAFailover() {
        val none = Failover(0, 2, Failover.Phase.NONE_REACHABLE, Reasons.REFUSED)
        val step = none.next(mapOf(0 to down(Reasons.TIMED_OUT), 1 to down(), 2 to ok), three, now)
        assertEquals(FailoverAction.SwitchTo(2, FailoverEvent(now, FailoverKind.FAILOVER, a, c, Reasons.TIMED_OUT)), step.action)
        assertEquals(Failover(2), step.state)
    }

    @Test
    fun theServerInUseComingBackFirstIsReloadedNotAnnounced() {
        val none = Failover(1, 2, Failover.Phase.NONE_REACHABLE, Reasons.REFUSED)
        // b is in use; a (earlier) is still down, b answers.
        val step = none.next(mapOf(0 to down(), 1 to ok, 2 to ok), three, now)
        assertEquals(FailoverAction.Recovered, step.action)
        assertEquals(Failover(1), step.state)
        // An earlier server answering wins over the one in use: list order.
        val earlier = none.next(mapOf(0 to ok, 1 to ok, 2 to ok), three, now)
        assertEquals(0, (earlier.action as FailoverAction.SwitchTo).index)
    }

    @Test
    fun noAutomaticFailBack() {
        assertEquals(false, Failover.FAIL_BACK)
        // On b after a failover, a comes back: b alone is probed, and nothing moves.
        val onB = Failover(1)
        assertEquals(listOf(1), onB.targets(3))
        assertEquals(FailoverAction.Keep, onB.next(mapOf(0 to ok, 1 to ok), three, now).action)
    }

    @Test
    fun failBackIsOneSwitchAway() {
        // With it on, the earlier servers are probed too, and the first to answer is gone back to.
        val onC = Failover(2)
        assertEquals(listOf(0, 1, 2), onC.targets(3, failBack = true))
        val step = onC.next(mapOf(0 to down(), 1 to ok, 2 to ok), three, now, failBack = true)
        assertEquals(FailoverAction.FailBack(1), step.action)
        assertEquals(Failover(1), step.state)
        assertEquals(FailoverAction.Keep, onC.next(mapOf(0 to down(), 1 to down(), 2 to ok), three, now, failBack = true).action)
    }

    @Test
    fun withOneServerThereIsNoFailoverToAnnounce() {
        val one = listOf(a)
        val steps = run(Failover(0), one, 2) { down() }
        assertEquals(FailoverAction.Reprobe, steps[0].action)
        // Declared unreachable with nobody else to try: "none reachable", unannounced.
        assertEquals(FailoverAction.NoneReachable(null), steps[1].action)
        assertEquals(Failover.Phase.NONE_REACHABLE, steps[1].state.phase)
        // And when it answers again, it is reloaded.
        assertEquals(FailoverAction.Recovered, steps[1].state.next(mapOf(0 to ok), one, now).action)
    }

    @Test
    fun aPageThatFailedToLoadIsAFailedProbeReprobedAtOnce() {
        val step = Failover(0).loadFailed(Reasons.NAME_NOT_FOUND, three, now)!!
        assertEquals(FailoverAction.Reprobe, step.action)
        assertEquals(0L, step.delayMs)
        assertEquals(1, step.state.failures)
        // A second one in a row declares it.
        val second = step.state.loadFailed(Reasons.NAME_NOT_FOUND, three, now)!!
        assertEquals(FailoverAction.Search, second.action)
        assertEquals(Reasons.NAME_NOT_FOUND, second.state.reason)
        // While searching or with none reachable, it changes nothing.
        assertNull(second.state.loadFailed("x", three, now))
        assertNull(Failover(0, 2, Failover.Phase.NONE_REACHABLE).loadFailed("x", three, now))
    }

    @Test
    fun aMissingAnswerForTheServerInUseIsAFailure() {
        val step = Failover(0).next(emptyMap(), three, now)
        assertEquals(FailoverAction.Reprobe, step.action)
        assertEquals(Reasons.NO_ANSWER, step.state.reason)
    }

    @Test
    fun theListIsNeverReorderedAndTheWholeStoryReadsRight() {
        // a fails twice, b is down too, c answers: switch to c.
        var s = Failover(0)
        val answers = mapOf(0 to down(Reasons.TIMED_OUT), 1 to down(), 2 to ok)
        val actions = mutableListOf<FailoverAction>()
        repeat(3) {
            val step = s.next(s.targets(3).associateWith { answers.getValue(it) }, three, now)
            actions += step.action
            s = step.state
        }
        assertEquals(FailoverAction.Reprobe, actions[0])
        assertEquals(FailoverAction.Search, actions[1])
        assertEquals(FailoverAction.SwitchTo(2, FailoverEvent(now, FailoverKind.FAILOVER, a, c, Reasons.TIMED_OUT)), actions[2])
        assertEquals(Failover(2), s)
    }

    @Test
    fun reasonsForTheWebViewsErrors() {
        assertEquals("name not found", Reasons.webViewError(-2))
        assertEquals("connection refused", Reasons.webViewError(-6))
        assertEquals("timed out", Reasons.webViewError(-8))
        assertEquals("secure connection failed", Reasons.webViewError(-11))
        assertEquals("the page did not load", Reasons.webViewError(-1))
        assertEquals("HTTP 503", Reasons.http(503))
    }
}
