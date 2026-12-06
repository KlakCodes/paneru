package com.klakcodes.paneru.reader

import android.os.Build
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// All of the app's full-screen handling lives in this file.

/** Translucent dark behind light navigation icons, where Android draws a coloured bar (before Android 15). */
private const val DARK_SCRIM = 0x801B1B1B.toInt()

/**
 * Full screen while a comic is open: the status and navigation bars are hidden, and come back only with
 * the reader's own controls ([showSystemBars]). A swipe in from a screen edge shows them briefly over the
 * page. Bar icons are light over the reader's dark bars. Leaving the composition (closing the comic) puts
 * everything back as the theme set it.
 *
 * The hidden state is applied again whenever the window gets focus back (a dialog, keyboard or system
 * sheet closed) and when the activity resumes (back from another app, screen on), so it can't get stuck
 * showing. Rotation recreates the activity, which composes this again.
 */
@Composable
fun FullScreenReading(showSystemBars: Boolean) {
    val activity = LocalActivity.current ?: return
    val window = activity.window
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val show by rememberUpdatedState(showSystemBars)

    DisposableEffect(activity, lifecycle) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        // How the theme (enableEdgeToEdge) left things, to put back afterwards.
        val normalBehavior = controller.systemBarsBehavior
        val normalLightStatus = controller.isAppearanceLightStatusBars
        val normalLightNavigation = controller.isAppearanceLightNavigationBars
        @Suppress("DEPRECATION") // Ignored from Android 15, where the bar is always see-through.
        val normalNavigationColour = window.navigationBarColor

        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) window.navigationBarColor = DARK_SCRIM

        fun apply() {
            if (show) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        apply()

        val focus = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus -> if (hasFocus) apply() }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) apply() }
        window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        lifecycle.addObserver(observer)

        onDispose {
            window.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            lifecycle.removeObserver(observer)
            // Rotating: the new activity carries on in full screen, so don't flash the bars in between.
            if (activity.isChangingConfigurations) return@onDispose
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = normalBehavior
            controller.isAppearanceLightStatusBars = normalLightStatus
            controller.isAppearanceLightNavigationBars = normalLightNavigation
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) window.navigationBarColor = normalNavigationColour
        }
    }

    // Controls shown or hidden: the system bars follow.
    SideEffect {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (showSystemBars) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/**
 * Lets the window draw into display cutouts on the short edges (the usual notch or camera hole), so a
 * full-screen page isn't letterboxed. enableEdgeToEdge already asks for this (or "always") on newer
 * versions; this makes sure on Android 9 and 10, and never narrows what's already allowed.
 */
fun Window.drawIntoShortEdgeCutouts() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
    val params = attributes
    if (params.layoutInDisplayCutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT) {
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        attributes = params
    }
}

/**
 * Padding for controls drawn over a full-screen page: clear of the system bars whether or not they're
 * showing (so nothing jumps as they come and go, and a bar swiped in briefly never covers a control),
 * of the display cutout, and of the keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
val WindowInsets.Companion.controlsOverPage: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
