package com.philkes.notallyx.presentation.activity.main

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.animation.LinearInterpolator
import androidx.core.splashscreen.SplashScreenViewProvider

/** Animates the one platform-provided icon; never inflates a second launch screen. */
internal class StartupSplashMotion {
    private var animator: ValueAnimator? = null

    fun play(
        splash: SplashScreenViewProvider,
        style: StartupSplashStyle,
        pace: StartupSplashPace,
    ) {
        cancel()
        val icon = splash.iconView
        val density = splash.view.resources.displayMetrics.density
        icon.cameraDistance = 1200f * density
        val animation = ValueAnimator.ofFloat(0f, 1f)
        animator = animation
        animation.duration = pace.durationMillis
        animation.interpolator = LinearInterpolator()
        animation.addUpdateListener {
            val frame = startupSplashFrame(style, it.animatedValue as Float)
            icon.translationY = frame.liftDp * density
            icon.scaleX = frame.scale
            icon.scaleY = frame.scale
            icon.rotationY = frame.turnDegrees
            icon.rotation = frame.tiltDegrees
            icon.alpha = frame.iconAlpha
            splash.view.alpha = frame.surfaceAlpha
        }
        animation.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    splash.remove()
                    if (animator === animation) animator = null
                }
            }
        )
        animation.start()
    }

    fun cancel() {
        animator?.cancel()
    }
}

internal fun startupAnimationsEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f
    }
