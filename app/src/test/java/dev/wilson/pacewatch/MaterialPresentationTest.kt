package dev.wilson.pacewatch

import dev.wilson.pacewatch.contracts.Preferences
import dev.wilson.pacewatch.presentation.RunText
import org.junit.Assert.*
import org.junit.Test

class MaterialPresentationTest {
    @Test
    fun targetChoicesUseSelectedUnitsAndKeepStorageInSecondsPerKm() {
        val metric = RunText.targetChoices(Preferences(miles = false))
        assertEquals(
            listOf("5:00 /km", "6:00 /km", "7:00 /km", "8:00 /km"),
            metric.map { it.first },
        )
        assertEquals(listOf(300, 360, 420, 480), metric.map { it.second })
        val imperial = RunText.targetChoices(Preferences(miles = true))
        assertEquals("8:00 /mi", imperial.first().first)
        assertEquals("12:00 /mi", imperial.last().first)
        assertTrue(kotlin.math.abs(imperial.first().second * 1.609344 - 480) < 1)
    }

    @Test
    fun screensUseThemeTokensRatherThanLiteralColorsOrTextSizes() {
        val files =
            java.io
                .File("src/main/java/dev/wilson/pacewatch/ui")
                .walkTopDown()
                .filter { it.extension == "kt" && it.name != "WatchTheme.kt" }
                .toList()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val text = file.readText()
            assertFalse(
                "Literal color in $file",
                Regex("Color\\s*\\(0x|Color\\.(Black|White|Red|Green|Blue)").containsMatchIn(text),
            )
            assertFalse(
                "Literal font size in $file",
                Regex("fontSize\\s*=\\s*[0-9]+\\.sp").containsMatchIn(text),
            )
            assertFalse(
                "Phone Material component in $file",
                text.contains("import androidx.compose.material"),
            )
        }
    }
}
