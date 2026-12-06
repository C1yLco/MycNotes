package com.philkes.notallyx.presentation.activity.main.fragment.settings

internal fun parseFontSizeInput(input: String?, minimum: Int, maximum: Int): Int? =
    input?.trim()?.toIntOrNull()?.takeIf { it in minimum..maximum }
