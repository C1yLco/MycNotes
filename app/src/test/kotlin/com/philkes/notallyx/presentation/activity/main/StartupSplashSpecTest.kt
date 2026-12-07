package com.philkes.notallyx.presentation.activity.main

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSplashSpecTest {
    @Test
    fun animationRequiresAnEnabledFreshLauncherEntry() {
        assertTrue(shouldAnimateStartupSplash(true, true, false, true))
        assertFalse(shouldAnimateStartupSplash(false, true, false, true))
        assertFalse(shouldAnimateStartupSplash(true, false, false, true))
        assertFalse(shouldAnimateStartupSplash(true, true, true, true))
        assertFalse(shouldAnimateStartupSplash(true, true, false, false))
    }

    @Test
    fun allStylesStartFromThePlatformIconAndFadeOutWithoutJumping() {
        for (style in StartupSplashStyle.entries) {
            val first = startupSplashFrame(style, 0f)
            assertEquals(0f, first.liftDp, .001f)
            assertEquals(1f, first.scale, .001f)
            assertEquals(0f, first.tiltDegrees, .001f)
            assertEquals(0f, first.turnDegrees, .001f)
            assertEquals(1f, first.iconAlpha, .001f)
            assertEquals(1f, first.surfaceAlpha, .001f)
            val last = startupSplashFrame(style, 1f)
            assertEquals(0f, last.iconAlpha, .001f)
            assertEquals(0f, last.surfaceAlpha, .001f)
        }
    }

    @Test
    fun stylesUseDifferentMotionAndKeepBackdropFadingDuringMostOfTheTransition() {
        val frames = StartupSplashStyle.entries.map { startupSplashFrame(it, .55f) }
        assertEquals(3, frames.toSet().size)
        for (frame in frames) {
            assertTrue(frame.iconAlpha in 0f..1f)
            assertTrue(frame.surfaceAlpha in 0f..1f)
            assertNotEquals(1f, frame.surfaceAlpha)
        }
    }

    @Test
    fun speedLabelsUseExactPresetSecondsAndLocalizedDecimalSeparators() {
        assertEquals(
            listOf("0.23", "0.39", "0.64"),
            StartupSplashPace.entries.map {
                formatStartupSplashSeconds(it.durationMillis, Locale.US)
            },
        )
        assertEquals("0,39", formatStartupSplashSeconds(390L, Locale.FRANCE))
        assertEquals("0", formatStartupSplashSeconds(0L, Locale.US))
    }

    @Test
    fun speedPresetsChangeTheMotionDurationAndKeepItShort() {
        assertTrue(StartupSplashPace.FAST.durationMillis < StartupSplashPace.STANDARD.durationMillis)
        assertTrue(StartupSplashPace.STANDARD.durationMillis < StartupSplashPace.SLOW.durationMillis)
        assertTrue(StartupSplashPace.SLOW.durationMillis < 700L)
    }
}
