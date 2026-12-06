package com.philkes.notallyx.presentation.viewmodel.preference

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAppearanceTest {
    @Test
    fun oledOnlyOverridesDark() {
        for (systemDark in listOf(false, true)) {
            assertFalse(Theme.LIGHT.usesOledBlack(true, systemDark))
            assertTrue(Theme.DARK.usesOledBlack(true, systemDark))
            for (theme in Theme.entries) {
                assertFalse(theme.usesOledBlack(false, systemDark))
            }
        }
        assertFalse(Theme.FOLLOW_SYSTEM.usesOledBlack(true, false))
        assertTrue(Theme.FOLLOW_SYSTEM.usesOledBlack(true, true))
    }

    @Test
    fun onlyLegacySuperDarkRequiresMigration() {
        assertTrue(isLegacySuperDark("superDark"))
        assertTrue(isLegacySuperDark("SUPER_DARK"))
        assertFalse(isLegacySuperDark("dark"))
        assertFalse(isLegacySuperDark("followSystem"))
        assertFalse(isLegacySuperDark(null))
    }
}
