package com.philkes.notallyx.presentation.appearance

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RandomAccentSessionTest {
    @Test
    fun paletteRemainsStableWithinTheSameProcess() {
        val session = RandomAccentSession(Random(42))
        val writes = mutableListOf<Int>()
        val first = session.resolve(6, { 2 }, { writes.add(it) })
        val next = session.resolve(6, { 4 }, { writes.add(it) })
        assertEquals(first, next)
        assertNotEquals(2, first)
        assertEquals(listOf(first), writes)
    }

    @Test
    fun freshProcessSkipsThePreviousPalette() {
        for (previous in 0 until 6) {
            for (seed in 0..20) {
                val value = selectRandomAccent(6, previous, Random(seed))
                assertTrue(value in 0 until 6)
                assertNotEquals(previous, value)
            }
        }
    }

    @Test
    fun invalidStoredPaletteRecovers() {
        assertTrue(selectRandomAccent(6, -123, Random(42)) in 0 until 6)
        assertEquals(0, selectRandomAccent(1, 0, Random(42)))
    }
}
