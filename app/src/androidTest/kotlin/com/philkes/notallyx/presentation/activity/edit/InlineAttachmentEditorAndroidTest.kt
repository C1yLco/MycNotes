package com.philkes.notallyx.presentation.activity.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.text.style.ImageSpan
import android.text.style.ReplacementSpan
import android.widget.EditText
import android.widget.VideoView
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.InlineImageReference
import com.philkes.notallyx.presentation.activity.note.EditNoteActivity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InlineAttachmentEditorAndroidTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext

    @Test
    fun focusedImageInsertionKeepsTheFullTallScreenshotAndUndoRedo() {
        val image = fixture(context, "android-inline-tall.png") { file ->
            val source = Bitmap.createBitmap(100, 900, Bitmap.Config.ARGB_8888)
            try {
                for (y in 0 until source.height) for (x in 0 until source.width) {
                    source.setPixel(x, y, if (y < 450) Color.RED else Color.BLUE)
                }
                file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                source.recycle()
            }
        }
        ActivityScenario.launch(EditNoteActivity::class.java).use { activity ->
            begin(activity)
            activity.onActivity { it.insertPickedAttachments(arrayOf(image), images = true) }
            await("full image span at the selected cursor") {
                activity.onBody { body ->
                    body.editableText.getSpans(0, body.length(), ImageSpan::class.java).singleOrNull() != null
                }
            }
            activity.onActivity {
                val body = it.findViewById<EditText>(R.id.EnterBody)
                assertEquals("before\n[🖼]\nafter", body.text.toString())
                val span = body.editableText.getSpans(0, body.length(), ImageSpan::class.java).single()
                val drawable = span.drawable as android.graphics.drawable.BitmapDrawable
                assertTrue(kotlin.math.abs(drawable.bounds.height().toDouble() / drawable.bounds.width() - 9) < .15)
                assertEquals(Color.RED, drawable.bitmap.getPixel(0, 0))
                assertEquals(Color.BLUE, drawable.bitmap.getPixel(0, drawable.bitmap.height - 1))
                assertFalse(it.findViewById<android.view.View>(R.id.ImagePreview).isShown)
            }
            closeSoftKeyboard()
            assertTrue(activity.onBody { it.text.toString() == "before\n[🖼]\nafter" })
            val undo = withContentDescription(context.getString(R.string.undo))
            onView(undo).check(matches(isEnabled())).perform(click())
            activity.onActivity { screen ->
                val body = screen.findViewById<EditText>(R.id.EnterBody)
                assertEquals("A single Undo must remove only the inserted attachment", "beforeafter", body.text.toString())
                assertEquals(0, body.editableText.getSpans(0, body.length(), InlineImageReference::class.java).size)
            }
            val redo = withContentDescription(context.getString(R.string.redo))
            onView(redo).check(matches(isEnabled())).perform(click())
            await("redo restores image span") {
                activity.onBody { body ->
                    body.text.toString() == "before\n[🖼]\nafter" &&
                        body.editableText.getSpans(0, body.length(), ImageSpan::class.java).size == 1
                }
            }
        }
    }

    @Test
    fun documentAndVideoUseInlineCardsAndVideoWaitsForExplicitPlayback() {
        val document = fixture(context, "android-inline-fixture.txt") { it.writeText("fixture content only") }
        val video = fixture(context, "android-inline-fixture.mp4") { file ->
            test.context.assets.open("inline-video-fixture.mp4").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        }
        ActivityScenario.launch(EditNoteActivity::class.java).use { activity ->
            begin(activity)
            activity.onActivity { it.insertPickedAttachments(arrayOf(document, video), images = false) }
            await("matching inline cards") {
                activity.onBody { body ->
                    body.editableText.getSpans(0, body.length(), ReplacementSpan::class.java).size == 2
                }
            }
            assertTrue(activity.onBody { it.text.toString() == "before\n[📎]\n[📎]\nafter" })
            closeSoftKeyboard()
            var tapX = 0
            var tapY = 0
            activity.onActivity {
                val body = it.findViewById<EditText>(R.id.EnterBody)
                val text = body.editableText
                val reference = text.getSpans(0, body.length(), InlineImageReference::class.java)
                    .sortedBy(text::getSpanStart).last()
                val line = body.layout.getLineForOffset(text.getSpanStart(reference))
                val location = IntArray(2)
                body.getLocationOnScreen(location)
                tapX = location[0] + body.totalPaddingLeft + body.layout.getLineLeft(line).toInt() + 5
                tapY = location[1] + body.totalPaddingTop +
                    (body.layout.getLineTop(line) + body.layout.getLineBottom(line)) / 2
            }
            assertTrue(UiDevice.getInstance(test).click(tapX, tapY))
            await("video preparation without autoplay") {
                runCatching {
                    onView(withId(android.R.id.button1)).inRoot(isDialog()).check { view, missing ->
                        if (missing != null) throw missing
                        check(isEnabled().matches(view))
                    }
                    videoPlaying(false)
                }.isSuccess
            }
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            await("explicit play") { runCatching { videoPlaying(true) }.isSuccess }
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            videoPlaying(false)
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click())
            assertTrue(activity.onBody { it.text.toString() == "before\n[📎]\n[📎]\nafter" })
        }
    }

    private fun begin(activity: ActivityScenario<EditNoteActivity>) {
        await("editable and focused body") {
            activity.onBody { it.isShown && it.isFocused && it.layout != null }
        }
        activity.onActivity {
            val body = it.findViewById<EditText>(R.id.EnterBody)
            body.setText("beforeafter")
            body.setSelection(6)
            assertTrue(body.hasFocus())
        }
    }

    private fun videoPlaying(expected: Boolean) {
        onView(isAssignableFrom(VideoView::class.java)).inRoot(isDialog()).check { view, missing ->
            if (missing != null) throw missing
            check((view as VideoView).isPlaying == expected)
        }
    }

    private fun ActivityScenario<EditNoteActivity>.onBody(predicate: (EditText) -> Boolean): Boolean {
        var ready = false
        onActivity { ready = it.findViewById<EditText>(R.id.EnterBody)?.let(predicate) == true }
        return ready
    }

    private fun fixture(context: Context, name: String, write: (File) -> Unit): Uri {
        val dir = File(context.cacheDir, "attachment-shares").apply { mkdirs() }
        val file = File(dir, name)
        write(file)
        return FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
    }

    private fun await(reason: String, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 12_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (check()) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out: $reason")
    }
}
