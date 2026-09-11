package dev.wilson.pacewatch.phone

import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneAccountUiTest {
    private fun fields(view: View): List<EditText> =
        when (view) {
            is EditText -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
            else -> emptyList()
        }

    @Test
    fun realAccountScreenIsSecureAndDoesNotRestoreCredentialsAfterRecreation() {
        ActivityScenario.launch(AccountActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(
                    activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
                )
                val inputs = fields(activity.window.decorView)
                assertEquals(2, inputs.size)
                assertTrue(inputs.all { !it.isSaveEnabled })
                inputs[0].setText("synthetic@example.com")
                inputs[1].setText("synthetic-password")
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(fields(activity.window.decorView).all { it.text.isEmpty() })
            }
        }
    }
}
