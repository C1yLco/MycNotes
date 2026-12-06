package com.philkes.notallyx.presentation.activity.main

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.view.View
import android.widget.CheckedTextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.navigation.NavigationView
import com.philkes.notallyx.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [35])
class DrawerLabelRowsTest {
    @Test
    fun tagGetsInsetSelectionAndSmallerTextWhileManagerStaysUnchanged() {
        buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val drawer = createDrawer(activity)
            var opened = false
            val tag = drawer.menu.add(1, R.id.DisplayLabel, 1, "笔记本")
                .setIcon(R.drawable.label)
                .setCheckable(true)
                .setChecked(true)
                .setOnMenuItemClickListener {
                    opened = true
                    true
                }
            layout(drawer)
            val manager = checkNotNull(drawer.findViewById<View>(R.id.Labels))
            val child = checkNotNull(drawer.findViewById<View>(R.id.DisplayLabel))
            val managerPadding = manager.paddingStart
            val managerTextSize = rowText(manager).textSize
            val managerInsets = Rect().also { manager.background.getPadding(it) }

            assertTrue(drawer.styleVisibleDrawerLabelRows())
            layout(drawer)
            assertFalse(drawer.styleVisibleDrawerLabelRows())
            val indent = drawer.resources.getDimensionPixelSize(R.dimen.drawer_label_child_indent)
            val childInsets = Rect().also { child.background.getPadding(it) }
            assertEquals(managerPadding + indent, child.paddingStart)
            assertEquals(manager.paddingEnd, child.paddingEnd)
            assertEquals(managerInsets.left + indent, childInsets.left)
            assertEquals(managerInsets.right, childInsets.right)
            assertTrue(rowText(child).textSize < managerTextSize)
            assertEquals(managerPadding, manager.paddingStart)
            assertTrue(tag.isChecked)
            assertTrue(drawer.menu.performIdentifierAction(R.id.DisplayLabel, 0))
            assertTrue(opened)
        }
    }

    @Test
    fun noLabelsLeavesOnlyTheExistingManagerActionWithoutAnEmptyChildRow() {
        buildActivity(Activity::class.java).use { controller ->
            val drawer = createDrawer(controller.setup().get())
            layout(drawer)
            assertFalse(drawer.styleVisibleDrawerLabelRows())
            assertNull(drawer.findViewById<View>(R.id.DisplayLabel))
            assertEquals(1, drawer.menu.size())
        }
    }

    private fun createDrawer(activity: Activity): NavigationView {
        val drawer = NavigationView(ContextThemeWrapper(activity, R.style.AppTheme))
        activity.setContentView(drawer)
        drawer.menu.add(1, R.id.Labels, 0, R.string.labels)
            .setIcon(R.drawable.label_more)
            .setCheckable(true)
        return drawer
    }

    private fun layout(drawer: NavigationView) {
        val width = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST)
        drawer.measure(width, height)
        drawer.layout(0, 0, drawer.measuredWidth, drawer.measuredHeight)
    }

    private fun rowText(row: View): CheckedTextView =
        row.findViewById(com.google.android.material.R.id.design_menu_item_text)
}
