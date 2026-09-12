package dev.wilson.pacewatch.phone

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneAccessibilityTest {
    private fun views(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
            else emptyList()

    @Test
    fun accountProvidesHeadingsLabelsAndPoliteFeedback() {
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            scenario.onActivity {
                val all = views(it.window.decorView)
                val text = all.filterIsInstance<TextView>()
                for (title in listOf("Runna account", "Sign in on your phone")) {
                    assertTrue(
                        "Missing heading: $title",
                        text.single { v -> v.text == title }.isAccessibilityHeading,
                    )
                }
                val fields = all.filterIsInstance<EditText>()
                assertEquals(2, fields.size)
                for (field in fields) {
                    val label = text.single { v -> v.labelFor == field.id }
                    assertEquals(field.hint.toString(), label.text.toString())
                    assertTrue(field.isFocusable)
                }
                assertEquals(
                    1,
                    text.count { v ->
                        v.accessibilityLiveRegion == View.ACCESSIBILITY_LIVE_REGION_POLITE
                    },
                )
            }
        }
    }

    @Test
    fun backupHomeProvidesAnAccessiblePageHeading() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                val heading =
                    views(it.window.decorView).filterIsInstance<TextView>().single { v ->
                        v.text == "Pace Watch"
                    }
                assertTrue("Backup page heading", heading.isAccessibilityHeading)
            }
        }
    }
}
