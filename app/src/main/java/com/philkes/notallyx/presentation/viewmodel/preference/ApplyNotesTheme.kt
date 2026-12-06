package com.philkes.notallyx.presentation.viewmodel.preference

import android.content.Context
import com.philkes.notallyx.R
import com.philkes.notallyx.utils.isSystemInDarkMode

internal fun Context.applyNotesTheme(preferences: NotallyXPreferences) {
    val oled = preferences.theme.value.usesOledBlack(preferences.oledBlack.value, isSystemInDarkMode())
    theme.applyStyle(if (oled) R.style.AppTheme_OledBlack else R.style.AppTheme, true)
}
