package com.philkes.notallyx.presentation.appearance

import android.content.Context
import com.philkes.notallyx.R

private val session = RandomAccentSession()
private val palettes =
    intArrayOf(
        R.style.AccentPaletteBlue,
        R.style.AccentPaletteTeal,
        R.style.AccentPaletteLeaf,
        R.style.AccentPaletteViolet,
        R.style.AccentPaletteRose,
        R.style.AccentPaletteIndigo,
    )

internal fun Context.applyRandomAccent(enabled: Boolean) {
    if (!enabled) return
    val state = applicationContext.getSharedPreferences("random_accent_session", Context.MODE_PRIVATE)
    val palette = session.resolve(
        palettes.size,
        previous = { state.getInt("last_palette", -1) },
        persist = { state.edit().putInt("last_palette", it).commit() },
    )
    theme.applyStyle(palettes[palette], true)
}
