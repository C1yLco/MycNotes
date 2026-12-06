package com.philkes.notallyx.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateDiagnosticsTest {
    @Test
    fun removesMessagesFromEveryCauseWithoutLosingTheErrorTypes() {
        val outer = IllegalStateException("note title", SecurityException("reflected credential"))
        val trace = outer.toPrivateDiagnosticTrace()
        assertTrue(trace.contains("IllegalStateException"))
        assertTrue(trace.contains("SecurityException"))
        assertFalse(trace.contains("note title"))
        assertFalse(trace.contains("reflected credential"))
    }
}
