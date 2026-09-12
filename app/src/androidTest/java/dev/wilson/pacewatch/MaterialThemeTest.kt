package dev.wilson.pacewatch

import androidx.compose.ui.graphics.luminance
import dev.wilson.pacewatch.ui.*
import org.junit.Assert.*
import org.junit.Test

class MaterialThemeTest {
    @Test
    fun textAndContainerPairsRetainReadableContrast() {
        val c = WatchColors
        val pairs =
            listOf(
                c.onPrimary to c.primary,
                c.onPrimaryContainer to c.primaryContainer,
                c.onSecondary to c.secondary,
                c.onSecondaryContainer to c.secondaryContainer,
                c.onTertiary to c.tertiary,
                c.onTertiaryContainer to c.tertiaryContainer,
                c.onError to c.error,
                c.onErrorContainer to c.errorContainer,
                c.onBackground to c.background,
            ) +
                listOf(c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh).flatMap {
                    surface ->
                    listOf(c.onSurface to surface, c.onSurfaceVariant to surface)
                } +
                listOf(c.primary, c.secondary, c.tertiary, c.error, WarningColor).map {
                    it to c.background
                }
        pairs.forEach { (foreground, background) ->
            val a = foreground.luminance()
            val b = background.luminance()
            val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
            assertTrue("Contrast $ratio for $foreground on $background", ratio >= 4.5f)
        }
    }

    @Test
    fun typographyAndTouchTargetsHaveAccessibleMinimums() {
        val t = WatchTypography
        listOf(
                t.bodyLarge,
                t.bodyMedium,
                t.bodySmall,
                t.bodyExtraSmall,
                t.labelLarge,
                t.labelMedium,
                t.labelSmall,
            )
            .forEach {
                assertTrue(it.fontSize.value >= 12f)
                assertTrue(it.lineHeight.value >= it.fontSize.value)
            }
        listOf(
                t.numeralExtraLarge,
                t.numeralLarge,
                t.numeralMedium,
                t.numeralSmall,
                t.numeralExtraSmall,
            )
            .forEach { assertEquals("tnum", it.fontFeatureSettings) }
        assertTrue(ControlHeight.value >= 48f)
    }
}
