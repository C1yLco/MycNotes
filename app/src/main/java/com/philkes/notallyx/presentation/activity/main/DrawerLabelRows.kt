package com.philkes.notallyx.presentation.activity.main

import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewTreeObserver
import android.widget.CheckedTextView
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.navigation.NavigationView
import com.philkes.notallyx.R

/**
 * NavigationView has one appearance for all clickable rows. Apply the child-only visual treatment
 * after its presenter binds visible rows so recycled rows still follow the proper menu item.
 */
internal fun NavigationView.styleNestedDrawerLabels() {
    val listener = ViewTreeObserver.OnPreDrawListener { !styleVisibleDrawerLabelRows() }
    fun register() {
        viewTreeObserver.addOnPreDrawListener(listener)
    }
    addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = register()

            override fun onViewDetachedFromWindow(view: View) {
                viewTreeObserver.removeOnPreDrawListener(listener)
            }
        }
    )
    if (isAttachedToWindow) register()
}

internal fun NavigationView.styleVisibleDrawerLabelRows(): Boolean {
    if (visibility != View.VISIBLE || !isShown) return false
    val rows = children.filterIsInstance<RecyclerView>().firstOrNull() ?: return false
    val indent = resources.getDimensionPixelSize(R.dimen.drawer_label_child_indent)
    val textSize = resources.getDimension(R.dimen.drawer_label_child_text_size)
    var needsLayout = false
    for (row in rows.children) {
        if (row.id != R.id.DisplayLabel) continue
        val title = row.findViewById<CheckedTextView>(
            com.google.android.material.R.id.design_menu_item_text
        ) ?: continue
        if (title.textSize != textSize) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
            needsLayout = true
        }
        val rtl = row.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val background = row.background
        if (background !is LabelInsetBackground || background.rtl != rtl) {
            itemBackground?.constantState?.newDrawable(resources, context.theme)?.mutate()?.let {
                row.background = LabelInsetBackground(it, indent, rtl)
                needsLayout = true
            }
        }
        val start = itemHorizontalPadding + indent
        if (row.paddingStart != start || row.paddingEnd != itemHorizontalPadding) {
            row.setPaddingRelative(start, row.paddingTop, itemHorizontalPadding, row.paddingBottom)
            needsLayout = true
        }
    }
    return needsLayout
}

private class LabelInsetBackground(background: Drawable, indent: Int, val rtl: Boolean) :
    InsetDrawable(background, if (rtl) 0 else indent, 0, if (rtl) indent else 0, 0)
