package com.wmods.wppenhacer.toolkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CompatNotifierTest {
    @Test fun fewProblemsAreAllListed() =
        assertEquals("A, B" to 0, CompatNotifier.summarize(listOf("A", "B")))

    @Test fun longListIsTruncated() =
        assertEquals("A, B, C, D, E, F" to 3, CompatNotifier.summarize(listOf("A", "B", "C", "D", "E", "F", "G", "H", "I")))

    @Test fun keyIgnoresOrder() =
        assertEquals(CompatNotifier.key("1", "2", listOf("B", "A")), CompatNotifier.key("1", "2", listOf("A", "B")))

    @Test fun keyChangesWithVersionOrProblems() {
        val base = CompatNotifier.key("1", "2", listOf("A"))
        assertNotEquals(base, CompatNotifier.key("3", "2", listOf("A")))
        assertNotEquals(base, CompatNotifier.key("1", "2", listOf("A", "B")))
    }
}
