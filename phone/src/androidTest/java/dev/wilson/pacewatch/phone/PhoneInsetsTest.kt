package dev.wilson.pacewatch.phone

import android.graphics.Insets
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneInsetsTest {
    private fun scroll(view: View): ScrollView? =
        if (view is ScrollView) view
        else if (view is ViewGroup)
            (0 until view.childCount).firstNotNullOfOrNull { scroll(view.getChildAt(it)) }
        else null

    private fun <T : ComponentActivity> verify(activity: Class<T>) {
        ActivityScenario.launch(activity).use { scenario ->
            scenario.onActivity {
                val root = requireNotNull(scroll(it.window.decorView)).parent as ViewGroup
                fun apply(keyboard: Int) {
                    root.dispatchApplyWindowInsets(
                        WindowInsets.Builder()
                            .setInsets(WindowInsets.Type.systemBars(), Insets.of(0, 30, 0, 20))
                            .setInsets(WindowInsets.Type.displayCutout(), Insets.of(12, 0, 0, 0))
                            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
                            .build()
                    )
                }
                apply(300)
                assertEquals("Left cutout", 12, root.paddingLeft)
                assertEquals("Status bar", 30, root.paddingTop)
                assertEquals(
                    "Keyboard replaces rather than adds navigation inset",
                    300,
                    root.paddingBottom,
                )
                apply(300)
                assertEquals("Repeated dispatch cannot accumulate padding", 300, root.paddingBottom)
                apply(0)
                assertEquals("Dismissed keyboard restores navigation inset", 20, root.paddingBottom)
                assertTrue(
                    "Scroll content must stay outside padded system bars",
                    root.clipToPadding,
                )
                root.requestApplyInsets()
            }
        }
    }

    @Test fun accountUsesSystemAndKeyboardInsets() = verify(AccountPreviewActivity::class.java)

    @Test fun backupHomeUsesSystemAndKeyboardInsets() = verify(MainActivity::class.java)
}
