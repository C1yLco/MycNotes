package com.philkes.notallyx.presentation.activity.main.fragment.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FontSizeInputTest {
    @Test
    fun acceptsIntegersWithinTheSliderRange() {
        assertEquals(12, parseFontSizeInput("12", 12, 32))
        assertEquals(24, parseFontSizeInput(" 24 ", 12, 32))
        assertEquals(32, parseFontSizeInput("32", 12, 32))
    }

    @Test
    fun rejectsInvalidInputWithoutChangingTheSetting() {
        for (input in listOf(null, "", "11", "33", "16.5", "default", "2147483648")) {
            assertNull(parseFontSizeInput(input, 12, 32))
        }
    }
}
