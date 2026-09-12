package dev.wilson.pacewatch.phone

import android.graphics.Rect
import android.text.TextUtils
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/**
 * Text layout acceptance, not an occlusion/contrast or screenshot oracle. Call on the UI thread.
 */
internal fun fullyVisibleText(view: TextView): Boolean {
    val layout = view.layout ?: return false
    val visible = Rect()
    if (!view.isShown || view.alpha == 0f || !view.getLocalVisibleRect(visible)) return false
    if (layout.lineCount == 0 || layout.getLineEnd(layout.lineCount - 1) < view.text.length)
        return false
    val top = view.baseline - layout.getLineBaseline(0)
    return (0 until layout.lineCount).all { line ->
        layout.getEllipsisCount(line) == 0 &&
            visible.contains(
                view.totalPaddingLeft + kotlin.math.floor(layout.getLineLeft(line)).toInt(),
                top + layout.getLineTop(line),
                view.totalPaddingLeft + kotlin.math.ceil(layout.getLineRight(line)).toInt(),
                top + layout.getLineBottom(line),
            )
    }
}

class TextVisibilityTest {
    private fun fixture(mode: String, expected: Boolean) {
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            lateinit var text: TextView
            scenario.onActivity { activity ->
                val parent = FrameLayout(activity)
                text =
                    TextView(activity).apply {
                        this.text = "First line\nSecond line\nFinal line"
                        textSize = 20f
                        setPadding(12, 12, 12, 12)
                        if (mode == "ellipsis") {
                            this.text =
                                "A long account message that must never silently lose its ending"
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                    }
                val clip = FrameLayout(activity)
                clip.addView(text, FrameLayout.LayoutParams(500, if (mode == "height") 60 else -2))
                parent.addView(
                    clip,
                    FrameLayout.LayoutParams(500, if (mode == "ancestor") 70 else 500).apply {
                        topMargin = 200
                        leftMargin = 100
                    },
                )
                activity.setContentView(parent)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                val node = text.createAccessibilityNodeInfo()
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                assertTrue(
                    "Full text remains in accessibility",
                    node.text.contains(if (mode == "ellipsis") "ending" else "Final line"),
                )
                assertFalse("Accessibility offers a nonempty clipped rectangle", bounds.isEmpty)
                assertEquals(mode, expected, fullyVisibleText(text))
            }
        }
    }

    @Test fun completeMultilineTextPasses() = fixture("complete", true)

    @Test fun ancestorClippedTextFailsDespiteFullAccessibilityText() = fixture("ancestor", false)

    @Test fun fixedHeightClippedTextFails() = fixture("height", false)

    @Test fun ellipsizedTextFailsDespiteFullAccessibilityText() = fixture("ellipsis", false)
}
