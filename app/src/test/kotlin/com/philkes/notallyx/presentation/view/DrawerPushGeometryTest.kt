package com.philkes.notallyx.presentation.view

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerPushGeometryTest {
    @Test
    fun compactWidthLeavesRoomForPageAndClampsToWindow() {
        assertEquals(180, compactDrawerWidth(400, 1f))
        assertEquals(168, compactDrawerWidth(300, 1f))
        assertEquals(120, compactDrawerWidth(120, 1f))
        assertEquals(280, compactDrawerWidth(1000, 1f))
    }

    @Test
    fun swipeKeepsTheTwoEdgesTogether() {
        assertEquals(DrawerPushFrame(-180, 0, 0, 400), drawerPushFrame(0f, 180, 400, false))
        assertEquals(DrawerPushFrame(-120, 60, 60, 400), drawerPushFrame(1f / 3, 180, 400, false))
        assertEquals(DrawerPushFrame(0, 180, 180, 400), drawerPushFrame(1f, 180, 400, false))
    }

    @Test
    fun rtlMirrorsThePushAndTheScrim() {
        assertEquals(DrawerPushFrame(120, -60, 0, 340), drawerPushFrame(1f / 3, 180, 400, true))
        assertEquals(DrawerPushFrame(0, -180, 0, 220), drawerPushFrame(1f, 180, 400, true))
    }
}
