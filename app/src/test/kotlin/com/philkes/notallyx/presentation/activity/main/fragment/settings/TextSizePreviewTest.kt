package com.philkes.notallyx.presentation.activity.main.fragment.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.FragmentSettingsBinding
import com.philkes.notallyx.databinding.PreferenceSeekbarBinding
import com.philkes.notallyx.presentation.viewmodel.preference.FloatPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [35])
class TextSizePreviewTest {
    @Test
    fun fontSizeValueAndSampleArePresentBeforeTouchAndUpdateTogether() {
        buildActivity(Activity::class.java).use { controller ->
            val context = ContextThemeWrapper(controller.setup().get(), R.style.AppTheme)
            val binding = PreferenceSeekbarBinding.inflate(LayoutInflater.from(context))
            val preference =
                FloatPreference(
                    "testFontSize",
                    context.getSharedPreferences("textSizePreview", Context.MODE_PRIVATE),
                    16f,
                    12f,
                    32f,
                    R.string.text_size_overview,
                )
            val commits = mutableListOf<Float>()
            binding.setupTextSizePreference(preference, context) { commits.add(it) }
            val sampleBefore = binding.PreviewText.textSize
            assertTrue(binding.PreviewText.isVisible)
            assertTrue(binding.CurrentValue.isClickable)
            assertEquals(context.getString(R.string.text_size_current_value, 16), binding.CurrentValue.text)
            assertFalse(binding.Slider.isTickVisible)

            assertTrue(binding.CurrentValue.performClick())
            val dialog = latestDialog()
            val input = checkNotNull(dialog.findViewById<EditText>(R.id.InputText))
            input.setText("24")
            input.onEditorAction(EditorInfo.IME_ACTION_DONE)

            assertEquals(listOf(24f), commits)
            assertEquals(24f, binding.Slider.value, 0f)
            assertEquals(context.getString(R.string.text_size_current_value, 24), binding.CurrentValue.text)
            assertTrue(binding.PreviewText.isVisible)
            assertTrue(binding.PreviewText.textSize > sampleBefore)
        }
    }

    @Test
    fun eachDensitySliderAcceptsValidatedInputAndCommitsTheChangeOnlyOnce() {
        buildActivity(Activity::class.java).use { controller ->
            val context = ContextThemeWrapper(controller.setup().get(), R.style.AppTheme)
            val settings = FragmentSettingsBinding.inflate(LayoutInflater.from(context))
            listOf(settings.MaxTitle, settings.MaxItems, settings.MaxLines).forEach { binding ->
                val commits = mutableListOf<Int>()
                binding.setup(5, R.string.text_size_overview, 0, 10, context) { commits.add(it) }
                assertFalse(binding.Slider.isTickVisible)
                assertTrue(binding.CurrentValue.performClick())
                val dialog = latestDialog()
                val input = checkNotNull(dialog.findViewById<EditText>(R.id.InputText))
                val save = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                input.setText("11")
                save.performClick()
                assertTrue(dialog.isShowing)
                assertTrue(commits.isEmpty())

                input.setText("8")
                save.performClick()
                save.performClick()
                assertEquals(listOf(8), commits)
                assertEquals("8", binding.CurrentValue.text.toString())
                assertEquals(8f, binding.Slider.value, 0f)
                assertFalse(dialog.isShowing)
            }
        }
    }

    private fun latestDialog(): AlertDialog = ShadowDialog.getLatestDialog() as AlertDialog
}
