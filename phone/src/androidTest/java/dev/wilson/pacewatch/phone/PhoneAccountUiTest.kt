package dev.wilson.pacewatch.phone

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneAccountUiTest {
    private fun views(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
            else emptyList()

    private fun waitFor(
        scenario: ActivityScenario<AccountPreviewActivity>,
        label: String,
        predicate: (List<View>) -> Boolean,
    ) {
        val end = SystemClock.elapsedRealtime() + 5000
        while (true) {
            var done = false
            scenario.onActivity {
                done = predicate(WindowInspector.getGlobalWindowViews().flatMap(::views))
            }
            if (done) return
            check(SystemClock.elapsedRealtime() < end) { "Timed out: $label" }
            SystemClock.sleep(50)
        }
    }

    private fun click(scenario: ActivityScenario<AccountPreviewActivity>, label: String) {
        waitFor(scenario, label) { list ->
            list.filterIsInstance<Button>().any {
                it.text.toString() == label && it.isShown && it.isEnabled
            }
        }
        scenario.onActivity {
            WindowInspector.getGlobalWindowViews()
                .flatMap(::views)
                .filterIsInstance<Button>()
                .first { it.text.toString() == label && it.isShown && it.isEnabled }
                .performClick()
        }
    }

    private fun message(scenario: ActivityScenario<AccountPreviewActivity>, fragment: String) =
        waitFor(scenario, fragment) { list ->
            list.filterIsInstance<TextView>().any { it.isShown && it.text.contains(fragment) }
        }

    private fun signIn(scenario: ActivityScenario<AccountPreviewActivity>, email: String) {
        waitFor(scenario, "Sign in enabled") { list ->
            list.filterIsInstance<Button>().any { it.text == "Sign in" && it.isEnabled }
        }
        scenario.onActivity {
            val inputs = fields(it.window.decorView)
            inputs[0].setText(email)
            inputs[1].setText("synthetic-password")
        }
        click(scenario, "Sign in")
        scenario.onActivity { assertTrue(fields(it.window.decorView)[1].text.isEmpty()) }
    }

    @Test
    fun syntheticErrorsAndCancellationReturnToAUsableSignIn() {
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            signIn(scenario, "offline@example.com")
            message(scenario, "Could not reach Runna")
            signIn(scenario, "reject@example.com")
            message(scenario, "Sign-in was rejected")
            signIn(scenario, "wait@example.com")
            message(scenario, "Working...")
            click(scenario, "Cancel request")
            message(scenario, "Cancelled.")
            message(scenario, "No account saved")
            signIn(scenario, "success@example.com")
            message(scenario, "Account saved on phone")
        }
    }

    @Test
    fun replacementErrorsKeepAccountAndOfferUsableRecovery() {
        val errors =
            listOf(
                "input" to "Enter your Runna email and password.",
                "credentials" to "Sign-in was rejected or the session expired.",
                "additional_step" to "This account needs another sign-in step.",
                "try_later" to "Too many requests. Wait before trying again.",
                "network" to "Could not reach Runna.",
                "storage" to "Could not read or save the secure session.",
                "service" to "Could not verify your Runna account.",
                "invalid_response" to "Could not verify your Runna account.",
            )
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            for (connected in listOf(false, true)) {
                if (connected) {
                    signIn(scenario, "success@example.com")
                    message(scenario, "Account saved on phone")
                }
                for ((problem, expected) in errors) {
                    signIn(scenario, "failure-$problem@example.com")
                    message(scenario, expected)
                    message(
                        scenario,
                        if (connected) "Account saved on phone" else "No account saved",
                    )
                    if (connected && problem in listOf("service", "invalid_response"))
                        message(scenario, "Your previously saved session has been kept.")
                    scenario.onActivity {
                        assertTrue(fields(it.window.decorView).all { input -> input.isEnabled })
                        assertTrue(fields(it.window.decorView)[1].text.isEmpty())
                    }
                }
            }
            click(scenario, "Check connection")
            message(scenario, "Connection verified.")
        }
    }

    @Test
    fun discoveryAndUnconfirmedLinkRecoverWithoutClaimingAReceipt() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), AccountPreviewActivity::class.java)
                .putExtra("scenario", "link-recovery")
        ActivityScenario.launch<AccountPreviewActivity>(intent).use { scenario ->
            signIn(scenario, "success@example.com")
            message(scenario, "Account saved on phone")
            click(scenario, "Find watch")
            message(scenario, "No watch is ready.")
            click(scenario, "Find watch")
            message(scenario, "Link not confirmed. Check the watch;")
            click(scenario, "Find watch")
            click(scenario, "Link Samsung test watch")
            click(scenario, "Link watch")
            message(scenario, "Link not confirmed. Check the watch;")
            message(scenario, "Account saved on phone")
            click(scenario, "Link Samsung test watch")
            click(scenario, "Link watch")
            message(scenario, "Working...")
            scenario.onActivity {
                assertTrue(fields(it.window.decorView).all { input -> !input.isEnabled })
            }
            click(scenario, "Cancel request")
            message(scenario, "A transfer already sent may still finish; check the watch.")
            scenario.onActivity {
                assertFalse(
                    views(it.window.decorView).filterIsInstance<TextView>().any { view ->
                        view.isShown && view.text.contains("The watch verified and saved")
                    }
                )
            }
            click(scenario, "Find watch")
            click(scenario, "Link Samsung test watch")
            click(scenario, "Link watch")
            message(scenario, "The watch verified and saved the session.")
            scenario.onActivity {
                assertFalse(
                    views(it.window.decorView).filterIsInstance<Button>().any { view ->
                        view.isShown && view.text == "Link Samsung test watch"
                    }
                )
            }
        }
    }

    @Test
    fun syntheticLinkAndSignOutRequireTheDisplayedConfirmation() {
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            signIn(scenario, "success@example.com")
            message(scenario, "Account saved on phone")
            click(scenario, "Find watch")
            click(scenario, "Link Samsung test watch")
            message(scenario, "This replaces any Runna account")
            click(scenario, "Cancel")
            click(scenario, "Link Samsung test watch")
            click(scenario, "Link watch")
            message(scenario, "The watch verified and saved the session")
            click(scenario, "Sign out on phone")
            click(scenario, "Keep account")
            message(scenario, "Account saved on phone")
            click(scenario, "Sign out on phone")
            click(scenario, "Sign out")
            message(scenario, "No account saved")
            message(scenario, "Signed out on this phone.")
        }
    }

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
            scenario.onActivity { fields(it.window.decorView)[1].setText("synthetic-password") }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity { assertTrue(fields(it.window.decorView)[1].text.isEmpty()) }
        }
    }
}
