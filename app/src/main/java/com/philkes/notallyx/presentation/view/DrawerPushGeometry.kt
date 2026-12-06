package com.philkes.notallyx.presentation.view

import kotlin.math.roundToInt

internal data class DrawerPushFrame(
    val panelOffset: Int,
    val pageOffset: Int,
    val scrimLeft: Int,
    val scrimRight: Int,
)

internal fun compactDrawerWidth(viewportWidth: Int, density: Float): Int {
    val width = viewportWidth.coerceAtLeast(0)
    return (width * .45f)
        .roundToInt()
        .coerceIn((168 * density).roundToInt(), (280 * density).roundToInt())
        .coerceAtMost(width)
}

/** Keep the page and the drawer on the same rounded pixel edge throughout a drag. */
internal fun drawerPushFrame(
    progress: Float,
    panelWidth: Int,
    viewportWidth: Int,
    rtl: Boolean,
): DrawerPushFrame {
    val viewport = viewportWidth.coerceAtLeast(0)
    val panel = panelWidth.coerceIn(0, viewport)
    val revealed = ((if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f) * panel).roundToInt()
    return if (rtl) {
        DrawerPushFrame(panel - revealed, -revealed, 0, viewport - revealed)
    } else {
        DrawerPushFrame(revealed - panel, revealed, revealed, viewport)
    }
}
