package com.philkes.notallyx.presentation.viewmodel.preference

internal const val THEME_KEY = "theme"
internal const val OLED_BLACK_KEY = "oledBlack"

internal fun isLegacySuperDark(value: String?): Boolean =
    value == "superDark" || value == "SUPER_DARK"

internal fun Theme.usesDarkPalette(systemDark: Boolean): Boolean =
    when (this) {
        Theme.LIGHT -> false
        Theme.DARK -> true
        Theme.FOLLOW_SYSTEM -> systemDark
    }

internal fun Theme.usesOledBlack(oledBlack: Boolean, systemDark: Boolean): Boolean =
    oledBlack && usesDarkPalette(systemDark)
