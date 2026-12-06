package com.philkes.notallyx.utils

import android.graphics.RectF
import android.text.Selection
import android.text.Spannable
import android.text.method.ArrowKeyMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView

/**
 * Inspired by https://github.com/saket/Better-Link-Movement-Method Intercepts touch events on links
 * and dispatches them accordingly
 */
class LinkMovementMethod(
    private val attachmentClick: ((text: Spannable, offset: Int) -> Boolean)? = null,
    private val onClick: (span: URLSpan) -> Unit,
) : ArrowKeyMovementMethod() {

    private val touchedLineBounds = RectF()
    private var isUrlHighlighted = false

    private var clickableSpanUnderTouchOnActionDown: ClickableSpan? = null
    private var downX = 0f
    private var downY = 0f
    private var down = false

    override fun onTouchEvent(textView: TextView, text: Spannable, event: MotionEvent): Boolean {
        textView.autoLinkMask = 0

        val linkSpanUnderTouch = findLinkSpanUnderTouch(textView, text, event)

        if (event.action == MotionEvent.ACTION_DOWN) {
            clickableSpanUnderTouchOnActionDown = linkSpanUnderTouch
            downX = event.x
            downY = event.y
            down = true
        }

        val touchStartedOverALinkSpan = clickableSpanUnderTouchOnActionDown != null

        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (linkSpanUnderTouch != null) {
                    highlightUrl(linkSpanUnderTouch, text)
                }
                touchStartedOverALinkSpan
            }
            MotionEvent.ACTION_UP -> {
                if (
                    touchStartedOverALinkSpan &&
                        linkSpanUnderTouch === clickableSpanUnderTouchOnActionDown
                ) {
                    dispatchUrlClick(linkSpanUnderTouch)
                }
                val touchSlop = ViewConfiguration.get(textView.context).scaledTouchSlop
                val attachmentHandled = down &&
                    kotlin.math.abs(event.x - downX) <= touchSlop &&
                    kotlin.math.abs(event.y - downY) <= touchSlop &&
                    !touchStartedOverALinkSpan &&
                    linkSpanUnderTouch == null &&
                    touchedLineBounds.contains(
                        event.x - textView.totalPaddingLeft + textView.scrollX,
                        event.y - textView.totalPaddingTop + textView.scrollY,
                    ) && attachmentClick?.invoke(text, touchOffset) == true
                cleanupOnTouchUp(textView)
                touchStartedOverALinkSpan || attachmentHandled
            }
            MotionEvent.ACTION_CANCEL -> {
                cleanupOnTouchUp(textView)
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (linkSpanUnderTouch != null) {
                    highlightUrl(linkSpanUnderTouch, text)
                } else removeUrlHighlightColor(textView)
                touchStartedOverALinkSpan
            }
            else -> false
        }
    }

    private fun cleanupOnTouchUp(textView: TextView) {
        clickableSpanUnderTouchOnActionDown = null
        down = false
        removeUrlHighlightColor(textView)
    }

    private var touchOffset = 0

    private fun findLinkSpanUnderTouch(
        textView: TextView,
        text: Spannable,
        event: MotionEvent,
    ): URLSpan? {
        var touchX = event.x.toInt()
        var touchY = event.y.toInt()

        touchX -= textView.totalPaddingLeft
        touchY -= textView.totalPaddingTop

        touchX += textView.scrollX
        touchY += textView.scrollY

        val touchedLine = textView.layout.getLineForVertical(touchY)
        touchOffset = textView.layout.getOffsetForHorizontal(touchedLine, touchX.toFloat())

        touchedLineBounds.left = textView.layout.getLineLeft(touchedLine)
        touchedLineBounds.top = textView.layout.getLineTop(touchedLine).toFloat()
        touchedLineBounds.right = textView.layout.getLineWidth(touchedLine) + touchedLineBounds.left
        touchedLineBounds.bottom = textView.layout.getLineBottom(touchedLine).toFloat()

        return if (touchedLineBounds.contains(touchX.toFloat(), touchY.toFloat())) {
            val spans = text.getSpans(touchOffset, touchOffset, URLSpan::class.java)
            return spans.firstOrNull()
        } else null
    }

    private fun removeUrlHighlightColor(textView: TextView) {
        if (isUrlHighlighted) {
            isUrlHighlighted = false
            Selection.removeSelection(textView.text as Spannable)
        }
    }

    private fun highlightUrl(span: URLSpan?, text: Spannable) {
        if (!isUrlHighlighted) {
            isUrlHighlighted = true
            val spanStart = text.getSpanStart(span)
            val spanEnd = text.getSpanEnd(span)
            Selection.setSelection(text, spanStart, spanEnd)
        }
    }

    private fun dispatchUrlClick(urlSpan: URLSpan?) {
        if (urlSpan != null) {
            onClick.invoke(urlSpan)
        }
    }
}
