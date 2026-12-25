// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.theme.campusColors

enum class CampusSchemeMode { System, Light, Dark }

internal val ColorScheme.isDark get() = surface.luminance() < .4f
val LocalCampusTranslucent = staticCompositionLocalOf { false }

object CampusTheme {
    val colorScheme: ColorScheme @Composable get() = MaterialTheme.colorScheme
    val textStyles = CampusType
    val shapes = CampusCorners
}

object CampusCorners {
    val full = CircleShape
    val small = RoundedCornerShape(10.dp)
    val medium = RoundedCornerShape(18.dp)
    val extraLarge = RoundedCornerShape(26.dp)
}

object CampusType {
    val footnote @Composable get() = MaterialTheme.typography.bodySmall
    val subhead @Composable get() = MaterialTheme.typography.bodyMedium
    val body @Composable get() = MaterialTheme.typography.bodyLarge
    val navTitle @Composable get() = MaterialTheme.typography.titleMedium
    val titleLarge @Composable get() = MaterialTheme.typography.titleLarge
    val largeTitle @Composable get() = MaterialTheme.typography.headlineLarge
}

object CampusDefaults {
    @Composable fun fill() = CampusTheme.colorScheme.surfaceContainerHigh
    @Composable fun groupedBackground() = CampusTheme.colorScheme.background
}

@Composable
fun CampusTheme(mode: CampusSchemeMode, translucent: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        CampusSchemeMode.System -> isSystemInDarkTheme()
        CampusSchemeMode.Dark -> true
        CampusSchemeMode.Light -> false
    }
    // Edge-to-edge contrast follows the in-app preference even when it differs from the device.
    val view = LocalView.current
    SideEffect {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val colors = remember(dark) { (if (dark) darkColorScheme() else lightColorScheme()).campusColors() }
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = CampusCorners.small,
            medium = CampusCorners.medium,
            large = RoundedCornerShape(22.dp),
            extraLarge = CampusCorners.extraLarge,
        ),
    ) {
        CompositionLocalProvider(LocalCampusTranslucent provides translucent, LocalContentColor provides colors.onSurface) {
            content()
        }
    }
}

// Compose's standard motion scale and overscroll remain enabled; custom transitions also honor the platform.
fun campusReduceMotion(): Boolean = !ValueAnimator.areAnimatorsEnabled()
