package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class QuadrantTest {
    @Test
    fun matchesTheWebApp() {
        // The ids are the contract with the page (the #add hash, the counts);
        // read them out of src/types.ts so a change there fails here too.
        val types = File("../../../src/types.ts").readText()
        val list = types.substringAfter("export const QUADRANTS").substringBefore("];")
        val rows = Regex("id: '([a-z]+)', name: '([A-Za-z]+)', hint: '([^']+)', important: (true|false), urgent: (true|false)")
            .findAll(list).map { it.groupValues.drop(1) }.toList()
        assertEquals(Quadrant.entries.map { listOf(it.id, it.label, it.hint, "${it.important}", "${it.urgent}") }, rows)
    }

    @Test
    fun describesItselfAsTheFocusViewDoes() {
        assertEquals("Important · not urgent — decide when", Quadrant.SCHEDULE.describe)
        assertEquals("Not important · urgent — hand it off", Quadrant.DELEGATE.describe)
    }

    @Test
    fun answersMapBackToTheirQuadrant() {
        for (q in Quadrant.entries) assertEquals(q, Quadrant.forAnswers(q.important, q.urgent))
    }

    @Test
    fun lookup() {
        assertEquals(Quadrant.DELEGATE, Quadrant.of("delegate"))
        assertNull(Quadrant.of("Delegate"))
        assertNull(Quadrant.of(null))
    }
}
