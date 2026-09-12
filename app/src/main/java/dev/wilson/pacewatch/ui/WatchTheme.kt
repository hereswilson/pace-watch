package dev.wilson.pacewatch.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography

// One palette for Material components, labels, charts and all app-owned surfaces.
internal val WatchColors =
    ColorScheme(
        primary = Color(0xFFC4F45B),
        onPrimary = Color.Black,
        primaryDim = Color(0xFFA8D541),
        primaryContainer = Color(0xFF283711),
        onPrimaryContainer = Color(0xFFD6F8A4),
        secondary = Color(0xFF8BD5FF),
        onSecondary = Color(0xFF002536),
        secondaryDim = Color(0xFF63BFEF),
        secondaryContainer = Color(0xFF123548),
        onSecondaryContainer = Color(0xFFC4E8FF),
        tertiary = Color(0xFFD1B3FF),
        onTertiary = Color(0xFF301B4B),
        tertiaryDim = Color(0xFFB795E8),
        tertiaryContainer = Color(0xFF372746),
        onTertiaryContainer = Color(0xFFEFDBFF),
        surfaceContainerLow = Color(0xFF141B22),
        surfaceContainer = Color(0xFF1D262F),
        surfaceContainerHigh = Color(0xFF303B45),
        onSurface = Color.White,
        onSurfaceVariant = Color(0xFFBAC2C8),
        outline = Color(0xFF8D989F),
        outlineVariant = Color(0xFF46515A),
        background = Color.Black,
        onBackground = Color.White,
        error = Color(0xFFFFA3B2),
        onError = Color(0xFF450A1B),
        errorDim = Color(0xFFF08095),
        errorContainer = Color(0xFF3A1C23),
        onErrorContainer = Color(0xFFFFCDD5),
    )

// Warning is additional to Material's error role; it never conveys meaning without text.
internal val WarningColor = Color(0xFFFFB964)
internal val PageInset = 26.dp
internal val PageBottomInset = 32.dp
internal val FeedbackClearance = 48.dp
internal val ControlHeight = 48.dp
internal val ControlWidth = 164.dp

private fun type(size: Int, line: Int, numbers: Boolean = false) =
    TextStyle(
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.sp,
        fontFeatureSettings = if (numbers) "tnum" else null,
    )

internal val WatchTypography =
    Typography(
        displayLarge = type(30, 34),
        displayMedium = type(26, 30),
        displaySmall = type(24, 28),
        titleLarge = type(20, 24),
        titleMedium = type(16, 20),
        titleSmall = type(14, 18),
        bodyLarge = type(16, 20),
        bodyMedium = type(14, 18),
        bodySmall = type(12, 16),
        bodyExtraSmall = type(12, 16),
        labelLarge = type(16, 20),
        labelMedium = type(14, 18),
        labelSmall = type(12, 16),
        numeralExtraLarge = type(34, 38, true),
        numeralLarge = type(30, 34, true),
        numeralMedium = type(26, 30, true),
        numeralSmall = type(20, 24, true),
        numeralExtraSmall = type(18, 22, true),
    )

@Composable
internal fun WatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WatchColors, typography = WatchTypography, content = content)
}
