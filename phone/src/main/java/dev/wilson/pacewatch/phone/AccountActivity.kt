package dev.wilson.pacewatch.phone

import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.view.doOnLayout
import androidx.lifecycle.*
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.data.PhoneAccountStore
import dev.wilson.pacewatch.phone.presentation.*
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** Fields live only in this activity, never ViewModel state or savedInstanceState. */
open class AccountActivity : ComponentActivity() {
    protected open fun repository(): PhoneAccountRepository = PhoneAccountStore(applicationContext)

    protected open val protectScreen = true
    private lateinit var model: PhoneAccountViewModel
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var status: TextView
    private lateinit var feedback: TextView
    private lateinit var signIn: Button
    private lateinit var check: Button
    private lateinit var signOut: Button
    private lateinit var cancel: Button
    private lateinit var findWatch: Button
    private lateinit var targets: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        if (protectScreen) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        model =
            ViewModelProvider(
                this,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(c: Class<T>) =
                        PhoneAccountViewModel(repository()) as T
                },
            )[PhoneAccountViewModel::class.java]
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(32), dp(24), dp(32))
            }
        fun text(value: String, size: Float = 16f) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(Color.WHITE)
                setPadding(0, dp(8), 0, dp(8))
                content.addView(this)
            }
        fun button(value: String, action: () -> Unit) =
            Button(this).apply {
                text = value
                isAllCaps = false
                minHeight = dp(52)
                setOnClickListener { action() }
                content.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        text("Runna account", 28f).isAccessibilityHeading = true
        text("Sign in on your phone", 20f).isAccessibilityHeading = true
        text(
            "Use your Runna email and password. Your password is not saved. Your session is encrypted on this phone."
        )
        status = text("Checking saved account...")
        feedback =
            text("").apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                setTextColor(Color.rgb(182, 239, 143))
            }
        fun field(label: String, type: Int): EditText {
            val heading = text(label)
            return EditText(this).apply {
                id = View.generateViewId()
                heading.labelFor = id
                hint = label
                inputType = type
                setSingleLine(true)
                setTextColor(Color.WHITE)
                setHintTextColor(Color.LTGRAY)
                minHeight = dp(56)
                isSaveEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                content.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        email =
            field(
                "Runna email",
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            )
        password =
            field(
                "Runna password",
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            )
        signIn =
            button("Sign in") {
                val secret = CharArray(password.length())
                android.text.TextUtils.getChars(password.text, 0, password.length(), secret, 0)
                val username = email.text.toString()
                password.text.clear()
                password.clearFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(password.windowToken, 0)
                model.signIn(username, secret)
            }
        check = button("Check connection") { model.check() }
        findWatch = button("Find watch") { model.findWatches() }
        targets =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                content.addView(this)
            }
        cancel = button("Cancel request") { model.cancel() }
        signOut =
            button("Sign out on phone") {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Sign out on this phone?")
                    .setMessage(
                        "Removes this phone's saved Runna session. Your recordings and other Runna sessions are kept."
                    )
                    .setPositiveButton("Sign out") { _, _ ->
                        password.text.clear()
                        email.text.clear()
                        model.signOut()
                    }
                    .setNegativeButton("Keep account", null)
                    .show()
            }
        text(
            "To link: open Runna connection on the watch and tap Receive from phone. Then tap Find watch here and confirm that watch. Google/Apple sign-in and additional verification steps are not supported here yet.",
            14f,
        )
        button("Back") { finish() }
        setInsetContent(
            ScrollView(this).apply {
                isFillViewport = true
                setBackgroundColor(Color.rgb(15, 19, 23))
                addView(content)
            }
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect { render(it) } }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun render(state: PhoneAccountState) {
        val previousFeedback = feedback.text.toString()
        status.text =
            if (state.account.connected)
                "Account saved on phone\nLast verified: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(state.account.checkedAt))}"
            else "No account saved on this phone"
        feedback.text =
            if (state.busy) "Working..."
            else
                state.problem?.let {
                    when (it) {
                        PhoneAccountProblem.LINK_UNCONFIRMED ->
                            "Link not confirmed. Check the watch; if needed, start Receive from phone there and try again."
                        PhoneAccountProblem.INPUT -> "Enter your Runna email and password."
                        PhoneAccountProblem.CREDENTIALS ->
                            "Sign-in was rejected or the session expired. Check your details and sign in again."
                        PhoneAccountProblem.ADDITIONAL_STEP ->
                            "This account needs another sign-in step. This phone flow does not support it yet."
                        PhoneAccountProblem.TRY_LATER ->
                            "Too many requests. Wait before trying again."
                        PhoneAccountProblem.NETWORK ->
                            "Could not reach Runna. Check your connection and try again."
                        PhoneAccountProblem.STORAGE ->
                            "Could not read or save the secure session. Try again, or sign out here to remove it."
                        PhoneAccountProblem.SERVICE,
                        PhoneAccountProblem.INVALID_RESPONSE ->
                            if (state.account.connected)
                                "Could not verify your Runna account. Your previously saved session has been kept."
                            else "Could not verify your Runna account. Try again."
                    }
                } ?: state.message
        feedback.setTextColor(
            if (state.problem != null) Color.rgb(255, 205, 126) else Color.rgb(182, 239, 143)
        )
        findWatch.visibility = if (state.account.connected) View.VISIBLE else View.GONE
        findWatch.isEnabled = !state.busy
        targets.removeAllViews()
        for (target in state.watches) targets.addView(
            Button(this).apply {
                text = "Link ${target.name}"
                isAllCaps = false
                minHeight = dp(52)
                isEnabled = !state.busy
                setOnClickListener {
                    android.app.AlertDialog.Builder(this@AccountActivity)
                        .setTitle("Link this watch?")
                        .setMessage(
                            "Watch: ${target.name}\n\nTransfers your Runna session to this watch so it can download your plan independently. This replaces any Runna account saved on that watch."
                        )
                        .setPositiveButton("Link watch") { _, _ -> model.linkWatch(target) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
            LinearLayout.LayoutParams(-1, -2),
        )
        signIn.isEnabled = !state.busy
        email.isEnabled = !state.busy
        password.isEnabled = !state.busy
        check.visibility = if (state.account.connected) View.VISIBLE else View.GONE
        check.isEnabled = !state.busy
        signOut.visibility =
            if (state.account.connected || state.problem == PhoneAccountProblem.STORAGE)
                View.VISIBLE
            else View.GONE
        cancel.visibility = if (state.busy) View.VISIBLE else View.GONE
        val completedMessage = feedback.text.toString()
        if (!state.busy && completedMessage.isNotBlank() && completedMessage != previousFeedback) {
            feedback.doOnLayout {
                if (feedback.text.toString() == completedMessage) {
                    feedback.requestRectangleOnScreen(
                        Rect(0, 0, feedback.width, feedback.height),
                        true,
                    )
                }
            }
        }
    }

    override fun onStop() {
        if (::password.isInitialized) password.text.clear()
        super.onStop()
    }
}
