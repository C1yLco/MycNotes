package com.philkes.notallyx.presentation.activity.main.fragment.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.view.LayoutInflater
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.PreferenceSeekbarBinding
import com.philkes.notallyx.presentation.viewmodel.preference.FloatPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.annotation.Config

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
            binding.setupTextSizePreference(preference, context) {}
            val sampleBefore = binding.PreviewText.textSize
            assertTrue(binding.PreviewText.isVisible)
            assertTrue(binding.CurrentValue.isClickable)
            assertEquals(context.getString(R.string.text_size_current_value, 16), binding.CurrentValue.text)
            assertFalse(binding.Slider.isTickVisible)

            binding.Slider.value = 24f

            assertEquals(context.getString(R.string.text_size_current_value, 24), binding.CurrentValue.text)
            assertTrue(binding.PreviewText.isVisible)
            assertTrue(binding.PreviewText.textSize > sampleBefore)
        }
    }
}
