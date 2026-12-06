package com.philkes.notallyx.presentation.activity.main.fragment.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SliderValueInputTest {
    @Test
    fun acceptsIntegersWithinTheSliderRange() {
        assertEquals(12, parseSliderValueInput("12", 12, 32))
        assertEquals(24, parseSliderValueInput(" 24 ", 12, 32))
        assertEquals(32, parseSliderValueInput("32", 12, 32))
    }

    @Test
    fun rejectsInvalidInputWithoutChangingTheSetting() {
        for (input in listOf(null, "", "11", "33", "16.5", "default", "2147483648")) {
            assertNull(parseSliderValueInput(input, 12, 32))
        }
    }
}
