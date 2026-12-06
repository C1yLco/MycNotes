package com.philkes.notallyx.presentation.view

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [35])
class OverlayDrawerLayoutTest {

    private lateinit var drawer: OverlayDrawerLayout
    private lateinit var panel: View
    private lateinit var scrim: View
    private lateinit var content: FrameLayout
    private var downTime = 0L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        drawer = OverlayDrawerLayout(context)
        content = FrameLayout(context)
        scrim = View(context)
        panel = View(context)
        drawer.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        drawer.addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        drawer.addView(panel, FrameLayout.LayoutParams(0, MATCH_PARENT, Gravity.START))
        ReflectionHelpers.callInstanceMethod<Void>(drawer, "onFinishInflate")
        layoutDrawer()
        drawer.allowContentSwipe = true
    }

    @Test
    fun centerSwipeMovesPageWithPanelAndScrimClosesDrawer() {
        buildActivity(Activity::class.java).use { controller ->
            // View posts the scrim's click to the window's handler.
            controller.setup().get().setContentView(drawer, FrameLayout.LayoutParams(400, 650))
            layoutDrawer()
            assertTrue(scrim.isAttachedToWindow)

            send(MotionEvent.ACTION_DOWN, 200f, 300f)
            send(MotionEvent.ACTION_MOVE, 280f, 304f, 40)

            assertEquals(compactDrawerWidth(400, drawer.resources.displayMetrics.density), panel.width)
            assertEquals(80f - panel.width, panel.translationX, 0.01f)
            assertEquals(80f / panel.width, scrim.alpha, 0.01f)
            assertEquals(80f, content.translationX, 0f)
            assertEquals(Rect(80, 0, 400, 650), scrim.clipBounds)

            send(MotionEvent.ACTION_UP, 340f, 304f, 75)
            settle()
            assertTrue(drawer.isOpen())
            assertEquals(0f, panel.translationX, 0.01f)
            assertEquals(panel.width.toFloat(), content.translationX, 0f)
            assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, content.descendantFocusability)

            send(MotionEvent.ACTION_DOWN, 370f, 300f)
            send(MotionEvent.ACTION_UP, 370f, 300f, 40)
            settle()
            assertFalse(drawer.isOpen())
            assertEquals(0f, content.translationX, 0f)
            assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, content.descendantFocusability)
        }
    }

    @Test
    fun edgeSwipeWorksWhenContentSwipeIsDisabled() {
        drawer.allowContentSwipe = false
        swipe(200f, 370f)
        assertFalse(drawer.isOpen())

        swipe(12f, 260f)
        assertTrue(drawer.isOpen())

        swipe(290f, 50f)
        assertFalse(drawer.isOpen())
    }

    @Test
    fun rtlSwipesFromTheRightAndMirrorsPanelPosition() {
        drawer.layoutDirection = View.LAYOUT_DIRECTION_RTL
        drawer.allowContentSwipe = false
        layoutDrawer()

        swipe(388f, 140f)
        assertTrue(drawer.isOpen())
        assertEquals(drawer.width, panel.right)
        assertEquals(0f, panel.translationX, 0.01f)
        assertEquals(-panel.width.toFloat(), content.translationX, 0f)
        assertEquals(Rect(0, 0, drawer.width - panel.width, drawer.height), scrim.clipBounds)

        swipe(110f, 350f)
        assertFalse(drawer.isOpen())
    }

    @Test
    fun verticalGestureAndSelectionModeDoNotOpenDrawer() {
        send(MotionEvent.ACTION_DOWN, 120f, 250f)
        send(MotionEvent.ACTION_MOVE, 135f, 370f, 40)
        send(MotionEvent.ACTION_UP, 340f, 450f, 80)
        settle()
        assertFalse(drawer.isOpen())

        drawer.lockedClosed = true
        swipe(120f, 340f)
        assertFalse(drawer.isOpen())
    }

    @Test
    fun childThatClaimsTheMoveKeepsItsGesture() {
        content.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                view.parent.requestDisallowInterceptTouchEvent(true)
            }
            true
        }
        swipe(120f, 340f)
        assertFalse(drawer.isOpen())
    }

    private fun layoutDrawer() {
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(650, View.MeasureSpec.EXACTLY),
        )
        drawer.layout(0, 0, 400, 650)
    }

    private fun swipe(from: Float, to: Float) {
        send(MotionEvent.ACTION_DOWN, from, 300f)
        send(MotionEvent.ACTION_MOVE, (from + to) / 2, 300f, 60)
        send(MotionEvent.ACTION_UP, to, 300f, 110)
        settle()
    }

    private fun send(action: Int, x: Float, y: Float, elapsed: Long = 0) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downTime, downTime + elapsed, action, x, y, 0)
        drawer.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }
}
