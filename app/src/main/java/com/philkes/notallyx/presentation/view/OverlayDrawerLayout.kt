package com.philkes.notallyx.presentation.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.customview.widget.Openable
import com.philkes.notallyx.R
import kotlin.math.abs

/** The existing navigation host now reveals its drawer by moving the page alongside it. */
class OverlayDrawerLayout(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs), Openable {

    private val content
        get() = getChildAt(0)

    private val scrim
        get() = getChildAt(1)

    private val panel
        get() = getChildAt(2)

    private val direction
        get() = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1

    private val configuration = ViewConfiguration.get(context)
    private val density = resources.displayMetrics.density

    var allowContentSwipe = false
    var lockedClosed = false
        set(value) {
            field = value
            if (value) close()
        }

    var onOverlayVisibilityChanged: ((Boolean) -> Unit)? = null
    val shouldRestoreOpen
        get() = if (dragging) fraction >= 0.5f else targetOpen

    private var fraction = 0f
    private var targetOpen = false
    private var animator: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var startFraction = 0f
    private var tracking = false
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private val scrimBounds = Rect()

    override fun onFinishInflate() {
        super.onFinishInflate()
        scrim.setOnClickListener { close() }
        ViewCompat.setAccessibilityPaneTitle(panel, context.getString(R.string.drawer_title))
        render()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        panel.layoutParams.width = compactDrawerWidth(width, density)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val radius = resources.getDimension(R.dimen.design_dialog_radius)
        val start = if (direction == 1) 0f else radius
        val end = if (direction == 1) radius else 0f
        panel.background =
            GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(
                            ContextCompat.getColor(context, R.color.design_drawer_gradient_top),
                            255,
                        ),
                        ColorUtils.setAlphaComponent(
                            ContextCompat.getColor(context, R.color.design_drawer_gradient_bottom),
                            255,
                        ),
                    ),
                )
                .apply {
                    cornerRadii = floatArrayOf(start, start, end, end, end, end, start, start)
                }
        render()
    }

    override fun isOpen() = fraction > 0f || targetOpen || dragging

    override fun open() = openDrawer(animate = true)

    override fun close() {
        tracking = false
        dragging = false
        recycleVelocity()
        settle(open = false)
    }

    fun openDrawer(animate: Boolean) {
        if (!lockedClosed) settle(open = true, animate = animate)
    }

    private fun render() {
        val visible = isOpen()
        val visibilityChanged = (panel.visibility == VISIBLE) != visible
        val frame = drawerPushFrame(fraction, panel.width, width, rtl = direction < 0)
        panel.translationX = frame.panelOffset.toFloat()
        content.translationX = frame.pageOffset.toFloat()
        // Shade only the pushed page. Keep the full scrim hit area to close from any gap.
        scrimBounds.set(frame.scrimLeft, 0, frame.scrimRight, height)
        scrim.clipBounds = scrimBounds
        scrim.alpha = fraction
        panel.visibility = if (visible) VISIBLE else INVISIBLE
        scrim.visibility = panel.visibility
        content.importantForAccessibility =
            if (visible) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        (content as? ViewGroup)?.let {
            it.descendantFocusability =
                if (visible) FOCUS_BLOCK_DESCENDANTS else FOCUS_BEFORE_DESCENDANTS
        }
        if (visibilityChanged) {
            onOverlayVisibilityChanged?.invoke(visible)
        }
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept && !dragging) tracking = false
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                recycleVelocity()
                downX = event.x
                downY = event.y
                tracking = canStartDrag(event.x)
                if (tracking) velocity = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragging) finishDrag(targetOpen, 0f)
                tracking = false
                recycleVelocity()
            }
        }
        velocity?.addMovement(event)
        if (dragging) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> updateDrag(event.x)
                MotionEvent.ACTION_UP -> {
                    updateDrag(event.x)
                    val tracker = requireNotNull(velocity)
                    tracker.computeCurrentVelocity(
                        1000,
                        configuration.scaledMaximumFlingVelocity.toFloat(),
                    )
                    val speed = tracker.xVelocity * direction
                    val open =
                        if (
                            abs(speed) >=
                                maxOf(
                                    400f * density,
                                    configuration.scaledMinimumFlingVelocity.toFloat(),
                                )
                        ) {
                            speed > 0f
                        } else fraction >= 0.5f
                    finishDrag(open, speed)
                }
                MotionEvent.ACTION_CANCEL -> finishDrag(targetOpen, 0f)
            }
            return true
        }

        // Children get the move first so scrolling and ItemTouchHelper can claim the gesture.
        val handled = super.dispatchTouchEvent(event)
        if (tracking && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = (event.x - downX) * direction
            val dy = abs(event.y - downY)
            val slop = configuration.scaledTouchSlop
            if (dy > slop && dy >= abs(dx)) tracking = false
            if (tracking && abs(dx) > slop && abs(dx) > 1.5f * dy) {
                tracking = false
                if ((dx > 0 && !targetOpen) || (dx < 0 && isOpen())) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    animator?.cancel()
                    startFraction = fraction
                    dragging = true
                    updateDrag(event.x)
                    return true
                }
            }
        }
        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            tracking = false
            recycleVelocity()
        }
        return handled
    }

    // Keep receiving moves on empty areas of the notes list.
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    private fun canStartDrag(x: Float): Boolean {
        if (lockedClosed || panel.width == 0) return false
        val gestures =
            ViewCompat.getRootWindowInsets(this)
                ?.getInsets(WindowInsetsCompat.Type.systemGestures())
        val left = gestures?.left ?: 0
        val right = gestures?.right ?: 0
        if (x < left || x >= width - right) return false
        val distanceFromStart = if (direction == 1) x - left else width - right - x
        return isOpen() || allowContentSwipe || distanceFromStart <= 32 * density
    }

    private fun updateDrag(x: Float) {
        fraction = (startFraction + (x - downX) * direction / panel.width).coerceIn(0f, 1f)
        render()
    }

    private fun finishDrag(open: Boolean, speed: Float) {
        dragging = false
        recycleVelocity()
        settle(open, speed)
    }

    private fun recycleVelocity() {
        velocity?.recycle()
        velocity = null
    }

    private fun settle(open: Boolean, speed: Float = 0f, animate: Boolean = true) {
        animator?.cancel()
        targetOpen = open
        val end = if (open) 1f else 0f
        if (!animate || fraction == end || panel.width == 0) {
            fraction = end
            render()
            return
        }
        val distance = abs(end - fraction) * panel.width
        animator =
            ValueAnimator.ofFloat(fraction, end).apply {
                duration =
                    (2000f * distance / maxOf(abs(speed), 1100f * density))
                        .toLong()
                        .coerceIn(120L, 330L)
                interpolator = DecelerateInterpolator(2.5f)
                addUpdateListener {
                    fraction = it.animatedValue as Float
                    render()
                }
                start()
            }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        recycleVelocity()
        super.onDetachedFromWindow()
    }
}
