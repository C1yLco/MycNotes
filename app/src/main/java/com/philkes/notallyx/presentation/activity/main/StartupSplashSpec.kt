package com.philkes.notallyx.presentation.activity.main

import android.content.Context
import androidx.core.os.ConfigurationCompat
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.viewmodel.preference.StaticTextProvider
import java.text.NumberFormat
import java.util.Locale

enum class StartupSplashStyle(override val textResId: Int) : StaticTextProvider {
    PAPER(R.string.startup_splash_paper),
    SILK(R.string.startup_splash_silk),
    INK(R.string.startup_splash_ink),
}

enum class StartupSplashPace(override val textResId: Int, val durationMillis: Long) :
    StaticTextProvider {
    FAST(R.string.startup_splash_fast, 230L),
    STANDARD(R.string.startup_splash_standard, 390L),
    SLOW(R.string.startup_splash_slow, 640L);

    override fun getText(context: Context): String =
        context.startupSplashTimedLabel(textResId, durationMillis)
}

internal fun Context.startupSplashTimedLabel(labelResId: Int, durationMillis: Long): String {
    val locale = ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault()
    return getString(
        R.string.startup_splash_timed_label,
        getString(labelResId),
        formatStartupSplashSeconds(durationMillis, locale),
    )
}

internal fun formatStartupSplashSeconds(durationMillis: Long, locale: Locale): String =
    NumberFormat.getNumberInstance(locale)
        .apply {
            isGroupingUsed = false
            maximumFractionDigits = 3
        }
        .format(durationMillis / 1_000.0)

internal data class StartupSplashFrame(
    val liftDp: Float,
    val scale: Float,
    val turnDegrees: Float,
    val tiltDegrees: Float,
    val iconAlpha: Float,
    val surfaceAlpha: Float,
)

internal fun shouldAnimateStartupSplash(
    enabled: Boolean,
    launcherEntry: Boolean,
    restoringState: Boolean,
    systemAnimationsEnabled: Boolean,
): Boolean = enabled && launcherEntry && !restoringState && systemAnimationsEnabled

internal fun startupSplashFrame(style: StartupSplashStyle, progress: Float): StartupSplashFrame {
    val t = progress.coerceIn(0f, 1f)
    val eased = 1f - (1f - t) * (1f - t)
    val depth = when (style) {
        StartupSplashStyle.PAPER -> -12f
        StartupSplashStyle.SILK -> -23f
        StartupSplashStyle.INK -> -2f
    }
    val finalScale = when (style) {
        StartupSplashStyle.PAPER -> .94f
        StartupSplashStyle.SILK -> 1.05f
        StartupSplashStyle.INK -> .82f
    }
    return StartupSplashFrame(
        liftDp = depth * eased,
        scale = 1f + (finalScale - 1f) * eased,
        turnDegrees = if (style == StartupSplashStyle.PAPER) 18f * eased else 0f,
        tiltDegrees = if (style == StartupSplashStyle.INK) -9f * eased else 0f,
        iconAlpha = 1f - smoothStep(.16f, .92f, t),
        surfaceAlpha = 1f - smoothStep(.03f, 1f, t),
    )
}

private fun smoothStep(start: Float, end: Float, t: Float): Float {
    val fraction = ((t - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}
