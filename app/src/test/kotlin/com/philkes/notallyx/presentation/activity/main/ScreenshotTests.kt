package com.philkes.notallyx.presentation.activity.main

import android.content.DialogInterface
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import androidx.annotation.IdRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView
import com.philkes.notallyx.R
import com.philkes.notallyx.data.ShadowContextImplMedia
import com.philkes.notallyx.data.imports.google.GoogleKeepImporterTest.Companion.createBaseNote
import com.philkes.notallyx.data.model.Label
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.Reminder
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.databinding.DialogDatabaseRecoveryPasswordBinding
import com.philkes.notallyx.databinding.DialogRemoteBackupBinding
import com.philkes.notallyx.presentation.activity.main.MainActivity.Companion.EXTRA_FRAGMENT_TO_OPEN
import com.philkes.notallyx.presentation.activity.main.fragment.settings.createRemoteBackupDialog
import com.philkes.notallyx.presentation.activity.main.fragment.settings.showRestorePasswordDialog
import com.philkes.notallyx.presentation.activity.note.EditActivity.Companion.EXTRA_SELECTED_BASE_NOTE
import com.philkes.notallyx.presentation.activity.note.EditListActivity
import com.philkes.notallyx.presentation.activity.note.EditNoteActivity
import com.philkes.notallyx.presentation.view.OverlayDrawerLayout
import com.philkes.notallyx.presentation.view.misc.StylableEditTextWithHistory
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSort
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSortBy
import com.philkes.notallyx.presentation.viewmodel.preference.SortDirection
import com.philkes.notallyx.test.FakeAndroidKeyStore
import com.philkes.notallyx.test.byContentDescription
import com.philkes.notallyx.test.byId
import com.philkes.notallyx.test.byText
import com.philkes.notallyx.test.context
import com.philkes.notallyx.test.database
import com.philkes.notallyx.test.generateNotes
import com.philkes.notallyx.test.onPositionView
import com.philkes.notallyx.test.preferences
import com.philkes.notallyx.test.toMillis
import com.philkes.notallyx.test.waitUntil
import com.philkes.notallyx.test.waitUntilSucceeds
import io.mockk.clearStaticMockk
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    manifest = Config.NONE,
    sdk = [35],
    shadows = [ShadowContextImplMedia::class],
    qualifiers = RobolectricDeviceQualifiers.Pixel5,
)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ScreenshotTests {
    @get:Rule
    val roborazziRule =
        RoborazziRule(
            options =
                RoborazziRule.Options(
                    roborazziOptions =
                        RoborazziOptions(
                            compareOptions =
                                RoborazziOptions.CompareOptions(
                                    changeThreshold = 0.05f // For 1% accepted difference
                                    //                    imageComparator = SimpleImageComparator(
                                    //                        maxDistance = 0.007F, // 0.001F is
                                    // default value from Differ
                                    //                        vShift = 2, // Increasing the shift
                                    // can help resolve antialiasing issues
                                    //                        hShift = 2 // Increasing the shift can
                                    // help resolve antialiasing issues
                                    //                    )
                                )
                        )
                )
        )

    private val fixedTime = Date("2026-01-02 12:00".toMillis())

    companion object {
        @JvmStatic
        @BeforeClass
        fun beforeClass() {
            FakeAndroidKeyStore.setup
        }
    }

    @After
    fun tearDown() {
        // Clean up static mocks after each test
        clearStaticMockk(EncryptedSharedPreferences::class)
    }

    @Test
    @Config(qualifiers = "zh-rTW-w393dp-h851dp")
    fun editorToolbarLabelsAndTooltipsAreLocalized() {
        ActivityScenario.launch(EditNoteActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val buttons = activity.findViewById<ViewGroup>(R.id.EditorFormatButtons)
                assertEquals(
                    listOf(
                        "撤銷",
                        "重做",
                        "表格",
                        "段落樣式",
                        "粗體",
                        "斜體",
                        "底線",
                        "醒目提示",
                        "刪除線",
                        "等寬",
                        "連結",
                        "清除格式",
                    ),
                    buttons.children.map { it.contentDescription.toString() }.toList(),
                )
                assertTrue(buttons.children.all { it.contentDescription == it.tooltipText })
                val add = activity.findViewById<ViewGroup>(R.id.BottomAppBarLeft).getChildAt(0)
                assertEquals("新增項目", add.contentDescription.toString())
                assertEquals(add.contentDescription, add.tooltipText)
            }
        }
    }

    @Test
    fun editNote() = runTest {
        val noteId =
            withContext(Dispatchers.IO) {
                    database.getBaseNoteDao().insert(generateNotes(1, fixedTime))
                }
                .first()
        val intent =
            Intent(context, EditNoteActivity::class.java).apply {
                putExtra(EXTRA_SELECTED_BASE_NOTE, noteId)
            }
        ActivityScenario.launch<EditNoteActivity>(intent).use { scenario ->
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/editNote/00_initial.png"
                )
            onView(withId(R.id.EnterTitle)).perform(typeText("Test Title"))
            onView(withId(R.id.EnterBody)).perform(typeText("Test Body"))
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/editNote/01_title_and_body.png"
                )
            scenario.onActivity { activity ->
                val body = activity.findViewById<StylableEditTextWithHistory>(R.id.EnterBody)
                body.requestFocus()
                body.setSelection(0, body.length())
            }
            R.string.editor_underline.byContentDescription(checkDisplayed = false)
                .perform(scrollTo(), click())
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/editNote/02_underline.png"
                )
        }
    }

    @Test
    fun checklistSubtasks() = runTest {
        val noteId = withContext(Dispatchers.IO) {
            database.getBaseNoteDao().insert(
                createBaseNote(
                    type = Type.LIST,
                    title = "Weekend errands",
                    timestamp = fixedTime.time,
                    modifiedTimestamp = fixedTime.time,
                    items = listOf(
                        ListItem("Groceries", false, false, 0, mutableListOf()),
                        ListItem("Vegetables", true, true, 1, mutableListOf()),
                        ListItem("Bread", false, true, 2, mutableListOf()),
                    ),
                )
            )
        }
        val intent = Intent(context, EditListActivity::class.java)
            .putExtra(EXTRA_SELECTED_BASE_NOTE, noteId)
        ActivityScenario.launch<EditListActivity>(intent).use {
            val collapse = onView(allOf(withId(R.id.Collapse), isDisplayed()))
            val subtask = onView(allOf(withText("Vegetables"), isDisplayed()))

            subtask.check(matches(isDisplayed()))
            collapse.check(matches(withContentDescription(R.string.todo_collapse)))
            collapse.perform(click())
            collapse.check(matches(withContentDescription(R.string.todo_expand)))
            subtask.check(doesNotExist())
            onView(isRoot()).captureRoboImage(
                "${ScreenshotTests::class.java.simpleName}/checklist/collapsed.png"
            )
            collapse.perform(click())
            collapse.check(matches(withContentDescription(R.string.todo_collapse)))
            subtask.check(matches(isDisplayed()))
            onView(isRoot()).captureRoboImage(
                "${ScreenshotTests::class.java.simpleName}/checklist/expanded.png"
            )
        }
    }

    @Test
    fun alertActionsUseFullWidth() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var dialog: AlertDialog
            scenario.onActivity { activity ->
                dialog =
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.appearance)
                        .setMessage(R.string.theme)
                        .setPositiveButton(R.string.save, null)
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                val actions =
                    listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE)
                for (which in actions) {
                    assertEquals(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dialog.getButton(which).layoutParams.width,
                    )
                }
            }

            try {
                onView(isRoot())
                    .inRoot(isDialog())
                    .captureRoboImage("${ScreenshotTests::class.java.simpleName}/design/alert.png")
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun backupRecoveryPasswordDialog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var dialog: AlertDialog
            scenario.onActivity { activity ->
                val binding = DialogDatabaseRecoveryPasswordBinding.inflate(activity.layoutInflater)
                dialog =
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.backup_password)
                        .setMessage(R.string.backup_authentication_failed)
                        .setView(binding.root)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNegativeButton(R.string.cancel, null)
                        .show()
            }

            try {
                onView(isRoot())
                    .inRoot(isDialog())
                    .captureRoboImage(
                        "${ScreenshotTests::class.java.simpleName}/design/backup_password.png"
                    )
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun remoteBackupConfigurationUsesGroupedSettingsStyle() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var dialog: AlertDialog
            scenario.onActivity { activity ->
                val fields = DialogRemoteBackupBinding.inflate(activity.layoutInflater)
                fields.Protocol.check(R.id.S3)
                fields.Region.setText("us-east-1")
                fields.Keep.setText("7")
                fields.PathStyle.isChecked = true
                dialog = createRemoteBackupDialog(activity, fields).apply { show() }
            }
            try {
                for (action in listOf(R.string.remote_test, R.string.save, R.string.cancel)) {
                    onView(withText(action)).inRoot(isDialog()).check(matches(isDisplayed()))
                }
                onView(isRoot())
                    .inRoot(isDialog())
                    .captureRoboImage(
                        "${ScreenshotTests::class.java.simpleName}/design/remote_backup.png"
                    )
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun noteSortAccessibleFromListAndSharedWithSettings() = runTest {
        val oldSort = preferences.notesSorting.value
        try {
            withContext(Dispatchers.IO) { preferences.notesSorting.save(NotesSort()) }
            val newSort = NotesSort(NotesSortBy.TITLE, SortDirection.ASC)
            val intent =
                Intent(context, MainActivity::class.java).apply {
                    putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Notes)
                }
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                R.string.notes_sorted_by.byContentDescription().perform(click())
                onView(withText(R.string.creation_date)).inRoot(isDialog()).check(matches(isChecked()))
                onView(withText(R.string.descending)).inRoot(isDialog()).check(matches(isChecked()))
                onView(withText(R.string.title)).inRoot(isDialog()).perform(click())
                onView(withText(R.string.ascending)).inRoot(isDialog()).perform(click())
                onView(withText(R.string.save)).inRoot(isDialog()).perform(click())
                waitUntil { preferences.notesSorting.value == newSort }

                scenario.onActivity { it.navigateWithAnimation(R.id.Settings) }
                onView(withContentDescription(R.string.notes_sorted_by)).check(doesNotExist())
                onView(withId(R.id.OpenNotesSettings)).perform(scrollTo(), click())
                onView(withId(R.id.NotesSortOrder)).perform(scrollTo(), click())
                onView(withText(R.string.title)).inRoot(isDialog()).check(matches(isChecked()))
                onView(withText(R.string.ascending)).inRoot(isDialog()).check(matches(isChecked()))
                onView(withText(R.string.color)).inRoot(isDialog()).perform(click())
                onView(withText(R.string.cancel)).inRoot(isDialog()).perform(click())
                assertEquals(newSort, preferences.notesSorting.value)

                scenario.onActivity { it.navigateWithAnimation(R.id.Archived) }
                R.string.notes_sorted_by.byContentDescription().check(matches(isDisplayed()))
                scenario.onActivity { it.navigateWithAnimation(R.id.Reminders) }
                onView(withContentDescription(R.string.notes_sorted_by)).check(doesNotExist())
            }
        } finally {
            withContext(Dispatchers.IO) { preferences.notesSorting.save(oldSort) }
        }
    }

    @Test
    fun settings() = runTest {
        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Settings)
            }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            onView(withId(R.id.OpenAppearanceSettings)).perform(scrollTo(), click())
            onView(withId(R.id.OledBlack)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.RandomAccent)).perform(scrollTo()).check(matches(isDisplayed()))
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.OpenNotesSettings)).perform(scrollTo(), click())
            onView(withId(R.id.MaxTitle)).perform(scrollTo()).check(matches(isDisplayed()))
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.OpenPrivacySettings)).perform(scrollTo(), click())
            onView(withId(R.id.BackupNetwork))
                .check(matches(hasDescendant(withText(R.string.network_backup_access))))
            onView(withId(R.id.NetworkActivity))
                .check(matches(hasDescendant(withText(R.string.network_activity))))
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.OpenDataSettings)).perform(scrollTo(), click())
            onView(withId(R.id.AttachmentEncryption))
                .check(matches(hasDescendant(withText(R.string.attachment_encryption))))
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.OpenAboutSettings)).perform(scrollTo(), click())
            onView(withId(R.id.ViewLogs)).check(matches(withText(R.string.settings_diagnostics)))
            onView(withId(R.id.SourceCode)).check(matches(withText(R.string.source_code)))
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.RemoteDestination)).check(doesNotExist())
            onView(withId(R.id.BackupVerificationStatus)).check(doesNotExist())
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/settings/00_initial.png"
                )
            scenario.scrollAndScreenshotScrollView(
                R.id.NestedScrollView,
                {
                    "${ScreenshotTests::class.java.simpleName}/settings/${"%02d".format(it)}_settings_scroll.png"
                },
            )
            onView(withId(R.id.OpenBackupSettings)).perform(scrollTo(), click())
            onView(withId(R.id.RemoteDestination))
                .check(matches(hasDescendant(withText(R.string.remote_destination))))
            onView(withId(R.id.BackupPassword))
                .check(matches(hasDescendant(withText(R.string.backup_password))))
            onView(withId(R.id.BackupVerificationStatus))
                .check(
                    matches(
                        withText(containsString(context.getString(R.string.backup_verification_pending)))
                    )
                )

        }
    }

    @Test
    fun backupRestoreCanUsePresetOrSeparateManualPassword() {
        val preset = "Preset used to create later backups"
        val earlierPassword = "Original password from an older backup"
        val credentials = mutableListOf<Pair<String, Boolean>>()
        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.BackupSettings)
            }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                fun prompt(requirePassword: Boolean) =
                    showRestorePasswordDialog(
                        activity,
                        activity.layoutInflater,
                        preset,
                        requirePassword,
                    ) { password, checkDuplicates ->
                        credentials.add(password to checkDuplicates)
                    }

                val presetDialog = prompt(requirePassword = false)
                assertTrue(presetDialog.findViewById<CheckBox>(R.id.UseBackupPreset)!!.isChecked)
                assertTrue(presetDialog.findViewById<EditText>(R.id.InputText)!!.text.isEmpty())
                presetDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()

                val manualDialog = prompt(requirePassword = true)
                manualDialog.findViewById<CheckBox>(R.id.UseBackupPreset)!!.isChecked = false
                val input = manualDialog.findViewById<EditText>(R.id.InputText)!!
                assertFalse(input.isSaveEnabled)
                manualDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                assertTrue(manualDialog.isShowing)
                input.setText(earlierPassword)
                manualDialog.findViewById<CheckBox>(R.id.CheckDuplicates)!!.isChecked = false
                manualDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                assertTrue(input.text.isEmpty())

                val plaintextDialog = prompt(requirePassword = false)
                plaintextDialog.findViewById<CheckBox>(R.id.UseBackupPreset)!!.isChecked = false
                plaintextDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
        }
        assertEquals(
            listOf(preset to true, earlierPassword to false, "" to true),
            credentials,
        )
    }

    @Test
    fun overviewGlassFilterSitsBelowTheListAndAwayFromCreateButtons() {
        val intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Notes)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            onView(withId(R.id.OverviewTypeFilter)).check(matches(isDisplayed()))
            onView(withId(R.id.overview_filter_all)).check(matches(isChecked()))
            onView(withId(R.id.TakeNote)).check(matches(isDisplayed()))
            onView(withId(R.id.MakeList)).check(matches(isDisplayed()))
            var normalFabBottom = 0
            scenario.onActivity { activity ->
                val selector = activity.findViewById<ViewGroup>(R.id.OverviewTypeFilter)
                val notes = activity.findViewById<View>(R.id.MainListView)
                normalFabBottom = activity.findViewById<View>(R.id.TakeNote).bottom
                assertTrue(notes.height > 0)
                assertTrue(notes.bottom <= selector.top)
                assertEquals(
                    listOf(
                        R.id.overview_filter_tasks,
                        R.id.overview_filter_notes,
                        R.id.overview_filter_all,
                    ),
                    selector.children.map { it.id }.toList(),
                )
                val selectorBounds = Rect()
                assertTrue(selector.getGlobalVisibleRect(selectorBounds))
                for (id in listOf(R.id.TakeNote, R.id.MakeList)) {
                    val bounds = Rect()
                    if (activity.findViewById<View>(id).getGlobalVisibleRect(bounds)) {
                        assertFalse(Rect.intersects(selectorBounds, bounds))
                    }
                }
            }
            onView(withId(R.id.overview_filter_tasks)).perform(click()).check(matches(isChecked()))
            onView(withId(R.id.TakeNote)).check(matches(not(isDisplayed())))
            onView(withId(R.id.MakeList)).check(matches(isDisplayed()))
            scenario.onActivity { activity ->
                assertEquals(normalFabBottom, activity.findViewById<View>(R.id.MakeList).bottom)
            }

            scenario.recreate()
            onView(withId(R.id.overview_filter_tasks)).check(matches(isChecked()))
            onView(withId(R.id.TakeNote)).check(matches(not(isDisplayed())))
            onView(withId(R.id.MakeList)).check(matches(isDisplayed()))

            scenario.onActivity { it.navigateWithAnimation(R.id.Unlabeled) }
            onView(withId(R.id.TakeNote)).check(matches(isDisplayed()))
            onView(withId(R.id.MakeList)).check(matches(isDisplayed()))
            scenario.onActivity { it.navigateWithAnimation(R.id.Notes) }
            onView(withId(R.id.overview_filter_tasks)).check(matches(isChecked()))

            onView(withId(R.id.overview_filter_notes)).perform(click()).check(matches(isChecked()))
            onView(withId(R.id.TakeNote)).check(matches(isDisplayed()))
            onView(withId(R.id.MakeList)).check(matches(not(isDisplayed())))
            onView(withId(R.id.overview_filter_all)).perform(click()).check(matches(isChecked()))
            onView(withId(R.id.TakeNote)).check(matches(isDisplayed()))
            onView(withId(R.id.MakeList)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun navigationDrawer() = runTest {
        withContext(Dispatchers.IO) {
            database.getLabelDao().apply { insert((1..5).map { Label("Label$it", it) }) }
            preferences.labelsHidden.save(setOf("Label1", "Label4"))
        }
        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Labels)
            }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<OverlayDrawerLayout>(R.id.DrawerLayout)
                drawer.openDrawer(animate = false)
                assertTrue(drawer.isOpen())
                assertTrue(activity.findViewById<View>(R.id.DrawerPanel).width < drawer.width)
                val navigation = activity.findViewById<NavigationView>(R.id.NavigationView)
                assertEquals(1, navigation.headerCount)
                assertEquals(
                    listOf(
                        R.id.Notes,
                        R.id.Unlabeled,
                        R.id.Labels,
                        R.id.Deleted,
                        R.id.Archived,
                        R.id.Reminders,
                        R.id.Settings,
                    ),
                    navigation.menu.children
                        .map { it.itemId }
                        .filter { it != R.id.DisplayLabel }
                        .distinct()
                        .toList(),
                )
            }
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/navigationDrawer/00_initial.png"
                )
            scenario.recreate()
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<OverlayDrawerLayout>(R.id.DrawerLayout)
                assertTrue(drawer.isOpen())
                activity.onBackPressedDispatcher.onBackPressed()
                assertFalse(drawer.shouldRestoreOpen)
                assertFalse(activity.isFinishing)
            }
        }
    }

    @Test
    fun labels() = runTest {
        withContext(Dispatchers.IO) {
            database.getLabelDao().apply { insert((1..5).map { Label("Label$it", it) }) }
            preferences.labelsHidden.save(setOf("Label1", "Label4"))
        }
        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Labels)
            }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            onView(isRoot())
                .captureRoboImage("${ScreenshotTests::class.java.simpleName}/labels/00_initial.png")

            // Edit Label
            R.id.MainListView.byId().onPositionView(1, withId(R.id.EditButton)).perform(click())
            R.id.EditText.byId()
                .inRoot(isDialog())
                .perform(replaceText(""), typeText("Label Foo"), closeSoftKeyboard())
            onView(isRoot())
                .inRoot(isDialog())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/01_edit_label_dialog.png"
                )
            R.string.save
                .byText(withId(android.R.id.button1))
                .inRoot(isDialog())
                .perform(scrollTo(), click())
            waitUntilSucceeds {
                R.id.MainListView.byId()
                    .onPositionView(1, withId(R.id.LabelText))
                    .check(matches(withText("Label Foo")))
            }
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/02_edit_label_saved.png"
                )

            // Toggle Visibilities
            R.id.MainListView.byId()
                .onPositionView(1, withId(R.id.VisibilityButton))
                .perform(click())
            R.id.MainListView.byId()
                .onPositionView(0, withId(R.id.VisibilityButton))
                .perform(click())
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/03_label_visibility_toggled.png"
                )

            // Delete Label
            R.id.MainListView.byId().onPositionView(2, withId(R.id.DeleteButton)).perform(click())
            onView(isRoot())
                .inRoot(isDialog())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/04_delete_label_dialog.png"
                )
            R.string.delete
                .byText(withId(android.R.id.button1))
                .inRoot(isDialog())
                .perform(scrollTo(), click())
            waitUntilSucceeds {
                R.id.MainListView.byId()
                    .onPositionView(2, withId(R.id.LabelText))
                    .check(matches(withText("Label2")))
            }
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/05_deleted_label.png"
                )

            // Add Label
            R.string.add_label.byContentDescription().perform(click())
            R.id.EditText.byId()
                .inRoot(isDialog())
                .perform(typeText("Label New"), closeSoftKeyboard())
            onView(isRoot())
                .inRoot(isDialog())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/06_new_label_dialog.png"
                )
            R.string.save
                .byText(withId(android.R.id.button1))
                .inRoot(isDialog())
                .perform(scrollTo(), click())
            waitUntilSucceeds {
                R.id.MainListView.byId()
                    .onPositionView(0, withId(R.id.LabelText))
                    .check(matches(withText("Label New")))
            }
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/labels/07_label_added.png"
                )
        }
    }

    @Test
    fun reminders() {
        SystemClock.setCurrentTimeMillis(fixedTime.time)
        // 1. Insert notes with reminders: one elapsed (past, no repetition), one upcoming (future)
        runBlocking {
            val now = fixedTime.time
            database
                .getBaseNoteDao()
                .insert(
                    listOf(
                        createBaseNote(
                            title = "ElapsedNote",
                            body = "Body",
                            reminders =
                                listOf(
                                    Reminder(
                                        id = 1L,
                                        dateTime = Date(now - 24 * 60 * 60 * 1000),
                                        repetition = null,
                                    )
                                ),
                        ),
                        createBaseNote(
                            title = "FutureNote",
                            body = "Body",
                            reminders =
                                listOf(
                                    Reminder(
                                        id = 2L,
                                        dateTime = Date(now + 24 * 60 * 60 * 1000),
                                        repetition = null,
                                    )
                                ),
                        ),
                    )
                )
        }
        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.Reminders)
            }
        ActivityScenario.launch<MainActivity>(intent).use {
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/reminders/00_initial.png"
                )
            R.id.elapsed.byId().perform(click())
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/reminders/01_elapsed.png"
                )

            R.id.upcoming.byId().perform(click())
            onView(isRoot())
                .captureRoboImage(
                    "${ScreenshotTests::class.java.simpleName}/reminders/02_upcoming.png"
                )

            R.id.all.byId().perform(click())
            onView(isRoot())
                .captureRoboImage("${ScreenshotTests::class.java.simpleName}/reminders/03_all.png")
        }
    }

    @Test
    fun notesOverview() = runTest {
        withContext(Dispatchers.IO) {
            database.getBaseNoteDao().apply {
                insert(
                    (1..10).flatMap { idx ->
                        // TODO: add dummy images arbitrarly
                        generateNotes(idx, fixedTime)
                    }
                )
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Get total count from adapter safely on the main thread
            scenario.scrollAndScreenshotRecyclerView(
                recyclerViewId = R.id.MainListView,
                {
                    "${ScreenshotTests::class.java.simpleName}/notesOverview/${"%02d".format(it)}_notes_overview_scroll.png"
                },
            )
        }
    }

    /**
     * Scrolls through a ScrollView or NestedScrollView in step increments equal to a fraction of
     * its visible height and captures a Roborazzi screenshot at each step.
     *
     * @param scrollViewId The resource ID of the ScrollView/NestedScrollView.
     * @param folderPath The directory/file prefix for saved screenshots (e.g.,
     *   "settings/overview").
     * @param stepRatio The percentage of visible height to scroll per step (default 0.8 = 80%).
     * @return The number of screenshots taken.
     */
    fun ActivityScenario<*>.scrollAndScreenshotScrollView(
        @IdRes scrollViewId: Int,
        screenshotNameFunction: (Int) -> String,
        stepRatio: Float = 0.8f,
    ): Int {
        var totalHeight = 0
        var viewportHeight = 0

        // Measure view dimensions on the main thread
        onActivity { activity ->
            val scrollView =
                activity.findViewById<View>(scrollViewId)
                    ?: throw IllegalArgumentException("View with ID $scrollViewId not found")

            val child =
                when (scrollView) {
                    is NestedScrollView -> scrollView.getChildAt(0)
                    is android.widget.ScrollView -> scrollView.getChildAt(0)
                    else ->
                        throw IllegalArgumentException(
                            "View with ID $scrollViewId must be a NestedScrollView or ScrollView"
                        )
                }

            totalHeight = child?.height ?: 0
            viewportHeight = scrollView.height
        }

        // Handle empty or zero-height views
        if (viewportHeight <= 0 || totalHeight <= viewportHeight) {
            onView(isRoot()).captureRoboImage(screenshotNameFunction(0))
            return 1
        }

        val stepPixels = (viewportHeight * stepRatio).toInt().coerceAtLeast(1)
        val maxScrollY = totalHeight - viewportHeight

        var currentY = 0
        var stepIndex = 0

        while (currentY < maxScrollY) {
            val scrollY = currentY
            onActivity { activity ->
                activity.findViewById<View>(scrollViewId)?.scrollTo(0, scrollY)
            }

            onView(isRoot()).captureRoboImage(screenshotNameFunction(stepIndex))

            currentY += stepPixels
            stepIndex++
        }

        // Capture the final bottom state if not reached exactly
        if ((currentY - stepPixels) < maxScrollY) {
            onActivity { activity ->
                activity.findViewById<View>(scrollViewId)?.scrollTo(0, maxScrollY)
            }
            onView(isRoot()).captureRoboImage(screenshotNameFunction(stepIndex))
        }
        return stepIndex + 1
    }

    private fun ActivityScenario<*>.scrollAndScreenshotRecyclerView(
        @IdRes recyclerViewId: Int = R.id.MainListView,
        screenshotNameFunction: (Int) -> String,
        step: Int = 4,
    ): Int {
        var totalItems = 0
        var screenshotCounter = 0

        onActivity { activity ->
            val recyclerView = activity.findViewById<RecyclerView>(recyclerViewId)
            totalItems = recyclerView.adapter?.itemCount ?: 0
        }

        // Process positions
        val positionsToCapture = (0 until totalItems step step).toMutableList()
        val lastIndex = totalItems - 1
        if (lastIndex > 0 && lastIndex % step != 0) {
            positionsToCapture.add(lastIndex)
        }

        for (position in positionsToCapture) {
            onActivity { activity ->
                val recyclerView = activity.findViewById<RecyclerView>(recyclerViewId)
                (recyclerView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(
                    position,
                    0,
                )
            }
            ShadowLooper.idleMainLooper()
            onView(isRoot()).captureRoboImage(screenshotNameFunction(screenshotCounter++))
        }

        return screenshotCounter
    }
}
