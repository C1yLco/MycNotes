package com.philkes.notallyx.presentation.activity.edit

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.EditText
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.ViewHolder
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.GeneralClickAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Tap
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.contrib.RecyclerViewActions.actionOnItemAtPosition
import androidx.test.espresso.contrib.RecyclerViewActions.scrollToPosition
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.espresso.intent.matcher.IntentMatchers.hasType
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withParent
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.Color
import com.philkes.notallyx.data.model.toColorString
import com.philkes.notallyx.presentation.INLINE_FILE_PREFIX
import com.philkes.notallyx.presentation.InlineImageReference
import com.philkes.notallyx.presentation.activity.main.MainActivity
import com.philkes.notallyx.presentation.activity.note.EditListActivity
import com.philkes.notallyx.presentation.activity.note.RecordAudioActivity
import com.philkes.notallyx.presentation.view.misc.StylableEditTextWithHistory
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemAdapter
import com.philkes.notallyx.test.UiTestBase
import com.philkes.notallyx.test.byContentDescription
import com.philkes.notallyx.test.byId
import com.philkes.notallyx.test.byText
import com.philkes.notallyx.test.childAtPosition
import com.philkes.notallyx.test.hasBoldSpan
import com.philkes.notallyx.test.hasItalicSpan
import com.philkes.notallyx.test.hasMonospaceSpan
import com.philkes.notallyx.test.hasNoSpans
import com.philkes.notallyx.test.hasStrikethroughSpan
import com.philkes.notallyx.test.hasUrlSpan
import com.philkes.notallyx.test.onDisplayView
import com.philkes.notallyx.test.onPositionView
import com.philkes.notallyx.test.setSelection
import com.philkes.notallyx.test.swipeItem
import com.philkes.notallyx.test.typeTextAtEnd
import com.philkes.notallyx.test.waitUntil
import com.philkes.notallyx.test.waitUntilSucceeds
import com.philkes.notallyx.utils.getTempAudioFile
import java.io.File
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anything
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@FixMethodOrder
class EditActivityTest : UiTestBase() {

    private fun openNewNoteWhenReady() {
        // Fresh emulator installs can still be finishing oversized-note migration while
        // MainActivity is visible. Let the real screen become interactive before tapping.
        val newNote = R.id.TakeNote.byId()
        waitUntilSucceeds(timeoutMs = 20_000) { newNote.check(matches(isDisplayed())) }
        newNote.perform(tapAboveSystemGestures())
        waitUntilSucceeds(timeoutMs = 20_000) {
            R.id.EnterBody.byId().check(matches(isDisplayed()))
        }
    }

    // Espresso replaceText calls setText(), which intentionally bypasses this editor's
    // change listener. Use the same edit transaction as attachment insertion so the
    // model, span renderer and attachment gallery all see markers being removed.
    private fun replaceBodyAsEdit(replacement: String): ViewAction =
        object : ViewAction {
            override fun getConstraints(): Matcher<View> =
                androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom(StylableEditTextWithHistory::class.java)
            override fun getDescription() = "replace note body through editor history"
            override fun perform(uiController: UiController, view: View) {
                val editor = view as StylableEditTextWithHistory
                editor.changeTextWithHistory { body ->
                    body.replace(0, body.length, replacement)
                }
                uiController.loopMainThreadUntilIdle()
            }
        }

    private fun revealInNoteScroll(): ViewAction =
        object : ViewAction {
            override fun getConstraints(): Matcher<View> = withEffectiveVisibility(Visibility.VISIBLE)
            override fun getDescription() = "scroll the note viewport to the attachment"
            override fun perform(uiController: UiController, view: View) {
                val viewport = view.rootView.findViewById<androidx.core.widget.NestedScrollView>(R.id.ScrollView)
                val bounds = Rect(0, 0, view.width, view.height)
                viewport.offsetDescendantRectToMyCoords(view, bounds)
                viewport.scrollTo(0, (bounds.top - viewport.height / 4).coerceAtLeast(0))
                uiController.loopMainThreadUntilIdle()
            }
        }

    @Test
    fun createAndEditTextNote() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        openNewNoteWhenReady()

        R.id.EditorFormatBar.byId(checkDisplayed = false)
            .check(matches(isDescendantOfA(withId(R.id.BottomAppBar))))
        R.id.EditorFormatButtons.byId(checkDisplayed = false).check { view, error ->
            if (error != null) throw error
            val buttons = view as android.view.ViewGroup
            assertEquals(4, buttons.childCount)
            for (index in 0 until buttons.childCount) {
                val button = buttons.getChildAt(index) as com.google.android.material.button.MaterialButton
                val surface = requireNotNull(button.backgroundTintList)
                // This must survive the actual editor's note-color tint pass.
                assertEquals(android.graphics.Color.TRANSPARENT, surface.defaultColor)
                val icon = requireNotNull(button.iconTint)
                val iconColor = icon.getColorForState(button.drawableState, icon.defaultColor)
                assertTrue("Formatting glyph must stay visible even if disabled", android.graphics.Color.alpha(iconColor) > 0)
                val selected = surface.getColorForState(
                    intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected),
                    surface.defaultColor,
                )
                assertTrue("Selected state has its own fill", selected != surface.defaultColor)
                assertTrue("Selected fill is not the glyph color", selected != icon.defaultColor)
            }
        }
        R.id.EnterBody.byId().perform(typeText("Body"), closeSoftKeyboard())
        R.id.EnterTitle.byId().perform(typeText("Test"), closeSoftKeyboard())

        R.string.pin.byContentDescription().perform(click())

        R.string.tap_for_more_options.byContentDescription().perform(click())
        R.string.change_color.byText().perform(click())
        R.id.CardView.byId(withContentDescription(BaseNote.COLOR_NEW)).perform(click())
        R.id.CardView.byId(withContentDescription(Color.CORAL.toColorString())).perform(click())
        R.string.save.byText(withId(android.R.id.button1)).perform(scrollTo(), click())

        R.string.tap_for_more_options.byContentDescription().perform(click())
        onDisplayView(withText(R.string.labels)).perform(click())
        R.string.add_label.byContentDescription().perform(click())
        R.id.EditText.byId().perform(replaceText("label"), closeSoftKeyboard())
        R.string.save.byText(withId(android.R.id.button1)).perform(activateDialogButton())
        val createdLabel =
            onDisplayView(allOf(withText("label"), isDescendantOfA(withId(R.id.MainListView))))
        waitUntilSucceeds(timeoutMs = 15_000) { createdLabel.check(matches(isDisplayed())) }
        createdLabel.perform(click())

        val labelToolbarBackButton =
            onDisplayView(
                childAtPosition(
                    allOf(withId(R.id.Toolbar), childAtPosition(withId(R.id.root_layout), 0)),
                    1,
                )
            )
        labelToolbarBackButton.perform(click())
        val labelChip =
            onDisplayView(
                allOf(
                    withText("label"),
                    withParent(
                        allOf(withId(R.id.LabelGroup), withParent(withId(R.id.ContentLayout)))
                    ),
                )
            )
        labelChip.check(matches(withText("label")))

        R.string.read_only.byContentDescription().perform(tapAboveSystemGestures())
        val enterEdit = R.string.edit.byContentDescription()
        waitUntilSucceeds { enterEdit.check(matches(isDisplayed())) }
        R.id.EnterBody.byId(withText("Body")).check(matches(isDisplayed()))
        enterEdit.perform(tapAboveSystemGestures())
        R.string.add_item.byContentDescription().perform(click())
        R.string.add_images.byText().check(matches(isDisplayed()))

        Espresso.pressBack()
        toolbarBackButton.perform(click())
        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(1, withId(R.id.Title))
                .check(matches(withText("Test")))
        }

        scenario.close()
    }

    // The Android 14 fixture can draw the button's center into the gesture navigation area.
    // Inject a real touch in the upper part of the visible button rather than in the system bar.
    private fun tapAboveSystemGestures(): ViewAction =
        GeneralClickAction(
            Tap.SINGLE,
            { view ->
                val point = IntArray(2)
                view.getLocationOnScreen(point)
                floatArrayOf(point[0] + view.width / 2f, point[1] + view.height / 4f)
            },
            Press.FINGER,
            InputDevice.SOURCE_TOUCHSCREEN,
            MotionEvent.BUTTON_PRIMARY,
        )

    // Activate the labeled dialog control via accessibility so keyboard-inset motion
    // cannot send the touch to another window. Keep checking the resulting label in the UI.
    private fun activateDialogButton(): ViewAction =
        object : ViewAction {
            override fun getConstraints(): Matcher<View> = allOf(isDisplayed(), isEnabled())

            override fun getDescription() = "activate the dialog button via accessibility"

            override fun perform(uiController: UiController, view: View) {
                assertTrue(
                    "The visible dialog button must accept its accessibility click",
                    view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null),
                )
                uiController.loopMainThreadUntilIdle()
            }
        }

    private fun formatMenuItem(button: Int, index: Int): androidx.test.espresso.DataInteraction {
        button.byContentDescription().perform(click())
        return onData(anything()).inRoot(isPlatformPopup()).atPosition(index)
    }

    private fun checkHistoryTool(index: Int, enabled: Boolean) {
        // Disabled ListView entries cannot be selected through Espresso's AdapterView.perform.
        val moreTools = R.string.editor_more_tools.byContentDescription()
        waitUntilSucceeds { moreTools.check(matches(isDisplayed())) }
        moreTools.perform(click())
        val label = if (index == 0) R.string.undo else R.string.redo
        onView(withText(label)).inRoot(isPlatformPopup())
            .check(matches(if (enabled) isEnabled() else not(isEnabled())))
        Espresso.pressBack()
    }

    @Test
    fun pressAndSlideSelectsForegroundColorOnRelease() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var down = 0L
        fun sendPointer(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
        var fingerDown = false
        val button = FloatArray(3)
        try {
            openNewNoteWhenReady()
            R.id.EnterBody.byId().perform(typeText("Color"), closeSoftKeyboard(), setSelection(0, 5))
            R.string.editor_foreground.byContentDescription().check { view, error ->
                if (error != null) throw error
                requireNotNull(view)
                val xy = IntArray(2)
                view.getLocationOnScreen(xy)
                button[0] = xy[0] + view.width / 2f
                button[1] = xy[1] + view.height / 2f
                button[2] = xy[1] - 24f * view.resources.displayMetrics.density
            }
            down = SystemClock.uptimeMillis()
            sendPointer(MotionEvent.ACTION_DOWN, button[0], button[1])
            fingerDown = true
            sendPointer(MotionEvent.ACTION_MOVE, button[0], button[2])

            // Use system-visible coordinates, matching the screen-coordinate input
            // injector, not the popup window's local visible rectangle.
            val redLabel = instrumentation.targetContext.getString(R.string.editor_color_red)
            val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
            val red = requireNotNull(device.wait(
                androidx.test.uiautomator.Until.findObject(By.text(redLabel)), 5_000
            )) { "Red swatch was not visible after sliding open the palette" }
            val coords = red.visibleBounds
            assertTrue(!coords.isEmpty)
            sendPointer(MotionEvent.ACTION_MOVE, coords.exactCenterX(), coords.exactCenterY())
            sendPointer(MotionEvent.ACTION_UP, coords.exactCenterX(), coords.exactCenterY())
            fingerDown = false

            R.id.EnterBody.byId().check { view, error ->
                if (error != null) throw error
                val text = (view as EditText).text
                val span = text.getSpans(0, 5, ForegroundColorSpan::class.java).single()
                assertEquals(0xFFBD282F.toInt(), span.foregroundColor)
                assertEquals(0 to 5, text.getSpanStart(span) to text.getSpanEnd(span))
            }
        } finally {
            if (fingerDown) sendPointer(MotionEvent.ACTION_CANCEL, button[0], button[1])
            scenario.close()
        }
    }

    @Test
    fun foregroundColorAndSizeApplyOnlyToSelectedText() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            openNewNoteWhenReady()
            val body = R.id.EnterBody.byId()
            body.perform(typeText("abcdef"), closeSoftKeyboard(), setSelection(0, 6))
            formatMenuItem(R.string.editor_foreground, 4).perform(click())
            body.perform(setSelection(2, 4))
            formatMenuItem(R.string.editor_character_size, 7).perform(click())
            body.perform(setSelection(2, 4))
            formatMenuItem(R.string.editor_foreground, 0).perform(click())

            body.check { view, error ->
                if (error != null) throw error
                val text = (view as EditText).text
                val colors = text.getSpans(0, text.length, ForegroundColorSpan::class.java)
                assertEquals(listOf(0 to 2, 4 to 6), colors.map {
                    assertEquals(0xFFBD282F.toInt(), it.foregroundColor)
                    text.getSpanStart(it) to text.getSpanEnd(it)
                }.sortedBy { it.first })
                val size = text.getSpans(0, text.length, AbsoluteSizeSpan::class.java).single()
                assertEquals(28, size.size)
                assertEquals(2 to 4, text.getSpanStart(size) to text.getSpanEnd(size))
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun textFormatting() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        openNewNoteWhenReady()

        val text = "Lorem ipsum dolor sit amet, consectetur adipiscing."
        val word1 = "Lorem"
        val word2 = "ipsum"
        val word3 = "dolor"
        val word4 = "sit"
        val word5 = "amet"

        R.id.EnterBody.byId().perform(typeText(text), closeSoftKeyboard())

        // 1. Bold on "Lorem" (0..5)
        R.id.EnterBody.byId().perform(setSelection(0, word1.length))
        R.string.bold.byContentDescription().perform(click())
        R.id.EnterBody.byId().check(matches(hasBoldSpan(0, word1.length)))

        // 2. Italic on "ipsum" (6..11)
        val start2 = text.indexOf(word2)
        val end2 = start2 + word2.length
        R.id.EnterBody.byId().perform(setSelection(start2, end2))
        formatMenuItem(R.string.editor_more_tools, 4).perform(click())
        R.id.EnterBody.byId().check(matches(hasItalicSpan(start2, end2)))

        // 3. Strikethrough on "dolor" (12..17)
        val start3 = text.indexOf(word3)
        val end3 = start3 + word3.length
        R.id.EnterBody.byId().perform(setSelection(start3, end3))
        formatMenuItem(R.string.editor_more_tools, 7).perform(click())
        R.id.EnterBody.byId().check(matches(hasStrikethroughSpan(start3, end3)))

        // 4. Monospace on "sit" (18..21)
        val start4 = text.indexOf(word4)
        val end4 = start4 + word4.length
        R.id.EnterBody.byId().perform(setSelection(start4, end4))
        formatMenuItem(R.string.editor_more_tools, 8).perform(click())
        R.id.EnterBody.byId().check(matches(hasMonospaceSpan(start4, end4)))

        // 5. Link on "amet" (22..26)
        val start5 = text.indexOf(word5)
        val end5 = start5 + word5.length
        val url = "https://example.com"
        R.id.EnterBody.byId().perform(setSelection(start5, end5))
        formatMenuItem(R.string.editor_more_tools, 9).perform(click())
        R.id.InputText2.byId().perform(replaceText(url))
        R.string.save.byText(withId(android.R.id.button1)).perform(click())
        R.id.EnterBody.byId().check(matches(hasUrlSpan(start5, end5, url)))

        // Verify full text remains intact
        R.id.EnterBody.byId().check(matches(withText(text)))

        // 6. Clear formatting across all text
        R.id.EnterBody.byId().perform(setSelection(0, text.length))
        formatMenuItem(R.string.editor_more_tools, 10).perform(click())
        R.id.EnterBody.byId().check(matches(withText(text)))
        R.id.EnterBody.byId().check(matches(hasNoSpans()))

        scenario.close()
    }

    @Test
    fun listItems() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        R.id.MakeList.byId().perform(click())

        // 1. Create list items (Parent and 2 Children)
        R.id.MainListView.byId()
            .onPositionView(0, withId(R.id.EditText))
            .perform(click(), typeText("Parent Item"), closeSoftKeyboard())

        R.id.AddItem.byId().perform(click())
        R.id.MainListView.byId()
            .onPositionView(1, withId(R.id.EditText))
            .perform(click(), typeText("Child Item 1"), closeSoftKeyboard())

        R.id.AddItem.byId().perform(click())
        R.id.MainListView.byId()
            .onPositionView(2, withId(R.id.EditText))
            .perform(click(), typeText("Child Item 2"), closeSoftKeyboard())

        R.id.MainListView.byId()
            .onPositionView(0, withId(R.id.EditText))
            .check(matches(withText("Parent Item")))
        R.id.MainListView.byId()
            .onPositionView(1, withId(R.id.EditText))
            .check(matches(withText("Child Item 1")))
        R.id.MainListView.byId()
            .onPositionView(2, withId(R.id.EditText))
            .check(matches(withText("Child Item 2")))

        // 2. Swipe Child Item 1 and Child Item 2 right to make them child items
        swipeItem(By.text("Child Item 1"), Direction.RIGHT)
        swipeItem(By.text("Child Item 2"), Direction.RIGHT)

        // 3. Verify in the RecyclerView's adapter list that items have correct isChild values
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val currentActivity =
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull() as EditListActivity
            val recyclerView = currentActivity.findViewById<RecyclerView>(R.id.MainListView)
            val adapter = recyclerView.adapter as ListItemAdapter
            val items = adapter.currentList
            assertEquals(3, items.size)
            assertFalse("Parent Item should not be a child", items[0].isChild)
            assertTrue("Child Item 1 should be a child", items[1].isChild)
            assertTrue("Child Item 2 should be a child", items[2].isChild)
        }

        // 4. Check "Child Item 1"
        R.id.MainListView.byId().onPositionView(1, withId(R.id.CheckBox)).perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(0, withId(R.id.EditText))
                .check(matches(withText("Parent Item")))
            R.id.MainListView.byId()
                .onPositionView(1, withId(R.id.EditText))
                .check(matches(withText("Child Item 1")))
            R.id.MainListView.byId()
                .onPositionView(2, withId(R.id.EditText))
                .check(matches(withText("Child Item 2")))
        }

        // 5. Delete "Child Item 2" and assert it is gone
        R.id.MainListView.byId().onPositionView(2, withId(R.id.EditText)).perform(click())
        R.id.MainListView.byId().onPositionView(2, withId(R.id.Delete)).perform(click())

        waitUntilSucceeds { "Child Item 2".byText(checkDisplayed = false).check(doesNotExist()) }

        // With Child Item 1 checked and Child Item 2 deleted, Parent Item automatically moves to
        // CheckedListView
        waitUntilSucceeds {
            R.id.CheckedListView.byId()
                .onPositionView(0, withId(R.id.EditText))
                .check(matches(withText("Parent Item")))
        }

        // 6. Change "Parent Item" text and assert correct text change
        R.id.CheckedListView.byId()
            .onPositionView(0, withId(R.id.EditText))
            .perform(click(), replaceText("Updated Parent Item"), closeSoftKeyboard())

        R.id.CheckedListView.byId()
            .onPositionView(0, withId(R.id.EditText))
            .check(matches(withText("Updated Parent Item")))

        scenario.close()
    }

    @Test
    fun reminders() {
        fun confirmDateAndTime() {
            onView(withId(com.google.android.material.R.id.confirm_button)).perform(click())
            onView(withId(com.google.android.material.R.id.material_timepicker_ok_button))
                .perform(click())
        }
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        openNewNoteWhenReady()
        R.id.EnterTitle.byId().perform(typeText("Reminder Note"), closeSoftKeyboard())

        // Click Reminders button on top toolbar (opens RemindersActivity)
        R.string.reminders.byContentDescription().perform(click())

        // 1. Reminder 1: None repetition
        confirmDateAndTime()
        android.R.id.button1.byId().perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(0, withId(R.id.Repetition))
                .check(matches(withText(R.string.reminder_no_repetition)))
        }

        // 2. Reminder 2: Daily repetition
        R.string.add_reminder.byContentDescription().perform(click())
        confirmDateAndTime()
        R.id.Daily.byId().perform(click())
        android.R.id.button1.byId().perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(1, withId(R.id.Repetition))
                .check(matches(withText(R.string.daily)))
        }

        // 3. Reminder 3: Weekly repetition
        R.string.add_reminder.byContentDescription().perform(click())
        confirmDateAndTime()
        R.id.Weekly.byId().perform(click())
        android.R.id.button1.byId().perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(2, withId(R.id.Repetition))
                .check(matches(withText(R.string.weekly)))
        }

        // 4. Reminder 4: Monthly repetition
        R.string.add_reminder.byContentDescription().perform(click())
        confirmDateAndTime()
        R.id.Monthly.byId().perform(click())
        onData(anything()).atPosition(0).perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(3, withId(R.id.Repetition))
                .check(
                    matches(withText(containsString(context.getString(R.string.of_the_month, ""))))
                )
        }

        // 5. Reminder 5: Yearly repetition
        R.string.add_reminder.byContentDescription().perform(click())
        confirmDateAndTime()
        R.id.Yearly.byId().perform(click())
        android.R.id.button1.byId().perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(4, withId(R.id.Repetition))
                .check(matches(withText(R.string.yearly)))
        }

        // 6. Reminder 6: Custom repetition (every 3rd week)
        R.string.add_reminder.byContentDescription().perform(click())
        confirmDateAndTime()
        R.id.Custom.byId().perform(click())
        R.id.Value.byId().perform(click(), typeText("3"))
        R.id.Weeks.byId().perform(click())
        android.R.id.button1.byId().perform(click())

        waitUntilSucceeds {
            R.id.MainListView.byId()
                .onPositionView(5, withId(R.id.Repetition))
                .check(matches(isDisplayed()))
        }

        // Go back from RemindersActivity to EditActivity
        Espresso.pressBack()

        // Verify reminder chip is visible and displays reminder time
        waitUntilSucceeds { R.id.EditNoteReminderChip.byId().check(matches(isDisplayed())) }

        scenario.close()
    }

    @Test
    fun undoAndRedo() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        openNewNoteWhenReady()

        // Initially undo and redo should be disabled
        checkHistoryTool(0, false)
        checkHistoryTool(1, false)

        // Step 1: Perform first edit
        R.id.EnterBody.byId().typeTextAtEnd("A")
        R.id.EnterBody.byId().check(matches(withText("A")))
        checkHistoryTool(0, true)
        checkHistoryTool(1, false)

        // Alternate fields to create distinct undo steps regardless of typing speed.
        R.id.EnterTitle.byId().typeTextAtEnd("B")
        R.id.EnterBody.byId().typeTextAtEnd("C")
        R.id.EnterBody.byId().check(matches(withText("AC")))

        formatMenuItem(R.string.editor_more_tools, 0).perform(click())
        R.id.EnterBody.byId().check(matches(withText("A")))
        checkHistoryTool(1, true)

        formatMenuItem(R.string.editor_more_tools, 0).perform(click())
        R.id.EnterTitle.byId().check(matches(withText("")))

        formatMenuItem(R.string.editor_more_tools, 1).perform(click())
        R.id.EnterTitle.byId().check(matches(withText("B")))

        formatMenuItem(R.string.editor_more_tools, 0).perform(longClick())
        R.id.EnterBody.byId().check(matches(withText("")))
        R.id.EnterTitle.byId().check(matches(withText("")))
        checkHistoryTool(0, false)
        checkHistoryTool(1, true)

        formatMenuItem(R.string.editor_more_tools, 1).perform(longClick())
        R.id.EnterBody.byId().check(matches(withText("AC")))
        R.id.EnterTitle.byId().check(matches(withText("B")))
        checkHistoryTool(0, true)
        checkHistoryTool(1, false)

        scenario.close()
    }

    @Test
    fun addAttachments() {
        val packageName = context.packageName
        InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .grantRuntimePermission(
                packageName,
                Manifest.permission.RECORD_AUDIO,
            )

        val testContext = InstrumentationRegistry.getInstrumentation().context
        val catFile = File(context.cacheDir, "cat.jpg")
        val dogFile = File(context.cacheDir, "dog.jpg")
        val textFile = File(context.cacheDir, "text.txt")

        // Use a tall image to check both cursor insertion and older unpositioned attachments.
        val longImage = Bitmap.createBitmap(120, 1200, Bitmap.Config.ARGB_8888)
        try {
            catFile.outputStream().use { output ->
                longImage.compress(Bitmap.CompressFormat.JPEG, 90, output)
            }
        } finally {
            longImage.recycle()
        }
        testContext.classLoader.getResourceAsStream("attachments/dog.jpg")!!.use { input ->
            dogFile.outputStream().use { output -> input.copyTo(output) }
        }
        testContext.classLoader.getResourceAsStream("attachments/text.txt")!!.use { input ->
            textFile.outputStream().use { output -> input.copyTo(output) }
        }

        val tempAudioFile = context.getTempAudioFile()
        createSampleAudioFile(tempAudioFile)

        val catUri = Uri.fromFile(catFile)
        val dogUri = Uri.fromFile(dogFile)
        val textUri = Uri.fromFile(textFile)

        val savedFile = File(context.cacheDir, "saved_cat.jpg").apply { if (exists()) delete() }
        val savedUri = Uri.fromFile(savedFile)

        Intents.init()
        try {
            val addImagesClipData =
                ClipData.newUri(context.contentResolver, "image", catUri).apply {
                    addItem(ClipData.Item(dogUri))
                }
            val addImagesResultIntent = Intent().apply { this.clipData = addImagesClipData }
            val addImagesResult =
                Instrumentation.ActivityResult(Activity.RESULT_OK, addImagesResultIntent)

            intending(
                    allOf(
                        hasAction(Intent.ACTION_CHOOSER),
                        hasExtra(
                            Intent.EXTRA_INTENT,
                            allOf(hasAction(Intent.ACTION_GET_CONTENT), hasType("image/*")),
                        ),
                    )
                )
                .respondWith(addImagesResult)

            val attachFileResultIntent = Intent().apply { data = textUri }
            val attachFileResult =
                Instrumentation.ActivityResult(Activity.RESULT_OK, attachFileResultIntent)

            intending(
                    allOf(
                        hasAction(Intent.ACTION_CHOOSER),
                        hasExtra(
                            Intent.EXTRA_INTENT,
                            allOf(hasAction(Intent.ACTION_GET_CONTENT), hasType("*/*")),
                        ),
                    )
                )
                .respondWith(attachFileResult)

            val saveImageResultIntent = Intent().apply { data = savedUri }
            val saveImageResult =
                Instrumentation.ActivityResult(Activity.RESULT_OK, saveImageResultIntent)

            intending(
                    allOf(
                        hasAction(Intent.ACTION_CHOOSER),
                        hasExtra(Intent.EXTRA_INTENT, hasAction(Intent.ACTION_CREATE_DOCUMENT)),
                    )
                )
                .respondWith(saveImageResult)

            val openFileResult = Instrumentation.ActivityResult(Activity.RESULT_OK, null)

            intending(
                    allOf(
                        hasAction(Intent.ACTION_CHOOSER),
                        hasExtra(Intent.EXTRA_INTENT, hasAction(Intent.ACTION_VIEW)),
                    )
                )
                .respondWith(openFileResult)

            val recordAudioResult = Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            intending(hasComponent(RecordAudioActivity::class.java.name))
                .respondWith(recordAudioResult)

            val scenario = ActivityScenario.launch(MainActivity::class.java)

            openNewNoteWhenReady()

            R.string.add_item.byContentDescription().perform(click())
            R.string.add_images.byText().perform(click())

            val editor = R.id.EnterBody.byId(checkDisplayed = false)
            waitUntilSucceeds(timeoutMs = 15_000) {
                editor.check { view, error ->
                    if (error != null) throw error
                    val body = (view as EditText).text
                    val references = body.getSpans(0, body.length, InlineImageReference::class.java)
                    assertEquals(2, references.size)
                    val images = body.getSpans(0, body.length, ImageSpan::class.java)
                    assertEquals(2, images.size)
                    assertTrue("Inline 1:10 image retains all rows",
                        images.any { it.drawable.bounds.height() >= 9 * it.drawable.bounds.width() })
                }
            }
            R.id.NoteBodyImages.byId(checkDisplayed = false)
                .check(matches(withEffectiveVisibility(Visibility.GONE)))

            // Keep the files but remove the inline markers, matching notes made before
            // cursor insertion existed. The original attachments must now appear after the body.
            editor.perform(replaceBodyAsEdit("Legacy body"), closeSoftKeyboard())

            waitUntilSucceeds(timeoutMs = 15_000) {
                R.id.ImageLayout.byId(checkDisplayed = false)
                    .check(matches(withEffectiveVisibility(Visibility.GONE)))
                R.id.NoteBodyImages.byId(checkDisplayed = false).check { view, error ->
                    if (error != null) throw error
                    val images = view as RecyclerView
                    assertEquals(2, images.adapter?.itemCount)
                    val image = images.findViewHolderForAdapterPosition(0)
                        ?.itemView?.findViewById<ImageView>(R.id.ImageView)
                    val drawable = image?.drawable
                    assertTrue(
                        "Expected a decoded 1:10 image at position 0; " +
                            "drawable=${drawable?.intrinsicWidth}x${drawable?.intrinsicHeight}, " +
                            "view=${image?.width}x${image?.height}, scale=${image?.scaleType}",
                        image != null && drawable != null && drawable.intrinsicWidth > 0 &&
                            drawable.intrinsicHeight >= 9 * drawable.intrinsicWidth &&
                            image.width > 0 && image.height > 3 * image.width &&
                            image.scaleType == ImageView.ScaleType.FIT_CENTER,
                    )
                }
            }

            // The first attachment is taller than the viewport; invoke the visible item's
            // existing click handler instead of scrolling a midpoint into view.
            R.id.NoteBodyImages.byId(checkDisplayed = false).check { view, error ->
                if (error != null) throw error
                val first = (view as RecyclerView).findViewHolderForAdapterPosition(0)
                assertTrue(first?.itemView?.performClick() == true)
            }
            waitUntilSucceeds { onDisplayView(withText("1 / 2")).check(matches(isDisplayed())) }

            // Test save image button in ViewImageActivity
            val saveDescription = R.string.save_to_device.byContentDescription()
            try {
                saveDescription.check(matches(isDisplayed()))
                saveDescription.perform(click())
            } catch (_: androidx.test.espresso.NoMatchingViewException) {
                // On narrow screens only Share fits directly in the toolbar.
                // This viewer uses a standalone MaterialToolbar rather than the Activity
                // action bar. Open that toolbar's actual overflow and wait for its popup.
                onView(allOf(
                    withContentDescription(androidx.appcompat.R.string.abc_action_menu_overflow_description),
                    isDescendantOfA(withId(R.id.Toolbar)),
                )).perform(click())
                val saveMenuItem = onView(withText(R.string.save_to_device)).inRoot(isPlatformPopup())
                waitUntilSucceeds { saveMenuItem.check(matches(isDisplayed())) }
                saveMenuItem.perform(click())
            }
            waitUntil { savedFile.exists() && (savedFile.length() > 0) }
            assertTrue(
                "Saved image file should exist and not be empty",
                savedFile.exists() && (savedFile.length() > 0),
            )

            R.id.MainListView.byId().perform(scrollToPosition<ViewHolder>(1))

            waitUntilSucceeds { onDisplayView(withText("2 / 2")).check(matches(isDisplayed())) }

            Espresso.pressBack()

            // Attach text file
            R.string.add_item.byContentDescription().perform(click())
            R.string.attach_file.byText().perform(click())

            waitUntilSucceeds {
                editor.check { view, error ->
                    if (error != null) throw error
                    val body = (view as EditText).text
                    val refs = body.getSpans(0, body.length, InlineImageReference::class.java)
                    assertTrue(refs.any { it.name.startsWith(INLINE_FILE_PREFIX) })
                }
            }
            R.id.FilesPreview.byId(checkDisplayed = false)
                .check(matches(withEffectiveVisibility(Visibility.GONE)))
            editor.perform(replaceBodyAsEdit("Legacy file body"), closeSoftKeyboard())

            waitUntilSucceeds {
                R.id.FilesPreview.byId(checkDisplayed = false)
                    .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
                "text.txt".byText(checkDisplayed = false).check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            }

            // Click text file attachment to open it
            val fileChip = "text.txt".byText(checkDisplayed = false)
            waitUntilSucceeds {
                fileChip.perform(revealInNoteScroll())
                fileChip.check(matches(isDisplayed()))
            }
            fileChip.perform(click())

            // Verify intent to open file was launched
            intended(
                allOf(
                    hasAction(Intent.ACTION_CHOOSER),
                    hasExtra(Intent.EXTRA_INTENT, hasAction(Intent.ACTION_VIEW)),
                )
            )

            // Record audio
            createSampleAudioFile(tempAudioFile)
            R.string.add_item.byContentDescription().perform(click())
            R.string.record_audio.byText().perform(click())

            // Wait until AudioRecyclerView becomes VISIBLE in layout
            waitUntilSucceeds {
                onView(withId(R.id.AudioRecyclerView))
                    .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            }

            // Scroll down to AudioRecyclerView in ScrollView
            R.id.AudioRecyclerView.byId(checkDisplayed = false).perform(revealInNoteScroll())

            // Verify AudioRecyclerView is now displayed
            waitUntilSucceeds { R.id.AudioRecyclerView.byId().check(matches(isDisplayed())) }

            // Click recorded audio to play it
            R.id.AudioRecyclerView.byId().perform(actionOnItemAtPosition<ViewHolder>(0, click()))

            // Verify PlayAudioActivity opens and play button is visible
            waitUntilSucceeds { R.id.Play.byId().check(matches(isDisplayed())) }

            // Click play button
            R.id.Play.byId().perform(click())

            Espresso.pressBack()

            scenario.close()
        } finally {
            Intents.release()
            catFile.delete()
            dogFile.delete()
            textFile.delete()
            tempAudioFile.delete()
            if (savedFile.exists()) savedFile.delete()
        }
    }

    private fun createSampleAudioFile(file: File) {
        file.parentFile?.mkdirs()
        val pcmDataSize = 1600
        val totalDataLen = pcmDataSize + 36

        val header =
            byteArrayOf(
                'R'.code.toByte(),
                'I'.code.toByte(),
                'F'.code.toByte(),
                'F'.code.toByte(),
                (totalDataLen and 0xff).toByte(),
                ((totalDataLen ushr 8) and 0xff).toByte(),
                0,
                0,
                'W'.code.toByte(),
                'A'.code.toByte(),
                'V'.code.toByte(),
                'E'.code.toByte(),
                'f'.code.toByte(),
                'm'.code.toByte(),
                't'.code.toByte(),
                ' '.code.toByte(),
                16,
                0,
                0,
                0,
                1,
                0,
                1,
                0,
                0x40,
                0x1f,
                0,
                0,
                0x80.toByte(),
                0x3e,
                0,
                0,
                2,
                0,
                16,
                0,
                'd'.code.toByte(),
                'a'.code.toByte(),
                't'.code.toByte(),
                'a'.code.toByte(),
                (pcmDataSize and 0xff).toByte(),
                ((pcmDataSize ushr 8) and 0xff).toByte(),
                0,
                0,
            )

        file.outputStream().use { out ->
            out.write(header)
            out.write(ByteArray(pcmDataSize))
        }
    }
}
