package dev.wilson.pacewatch.phone

import android.app.UiAutomation
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class TalkBackProbe

/** Opt-in: the driver enables real TalkBack and restores emulator settings. No account/network. */
@TalkBackProbe
class PhoneTalkBackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation =
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    private fun nodes(): List<AccessibilityNodeInfo> {
        fun visit(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
            if (node == null) emptyList()
            else listOf(node) + (0 until node.childCount).flatMap { visit(node.getChild(it)) }
        return visit(automation.rootInActiveWindow)
    }

    private fun waitFor(label: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8000
        while (!predicate()) {
            check(SystemClock.elapsedRealtime() < deadline) {
                val focused =
                    automation.rootInActiveWindow?.findFocus(
                        AccessibilityNodeInfo.FOCUS_ACCESSIBILITY
                    )
                "Timed out: $label; focused=${focused?.text}; package=${focused?.packageName}"
            }
            SystemClock.sleep(100)
        }
    }

    private fun focus(label: String) {
        waitFor(label) { nodes().any { it.text?.toString() == label && it.isVisibleToUser } }
        val node = nodes().first { it.text?.toString() == label && it.isVisibleToUser }
        assertTrue(
            node.isAccessibilityFocused ||
                node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        )
        waitFor("Focus $label") {
            automation.rootInActiveWindow
                ?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                ?.text
                ?.toString() == label
        }
    }

    private fun doubleTap() {
        repeat(2) {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event =
                    MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, 540f, 1200f, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                assertTrue(automation.injectInputEvent(event, true))
                event.recycle()
            }
            SystemClock.sleep(80)
        }
    }

    @Test
    fun talkBackSwipesAndActivatesAccountActions() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val manager = context.getSystemService(AccessibilityManager::class.java)
        waitFor("TalkBack enabled") {
            manager.isTouchExplorationEnabled &&
                manager.getEnabledAccessibilityServiceList(-1).any {
                    it.resolveInfo.serviceInfo.packageName == "com.google.android.marvin.talkback"
                }
        }
        ActivityScenario.launch(AccountPreviewActivity::class.java).use { scenario ->
            focus("Runna account")
            automation.executeShellCommand("input swipe 350 1200 750 1200 180").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            waitFor("TalkBack next-item swipe") {
                automation.rootInActiveWindow
                    ?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                    ?.text
                    ?.toString() == "Sign in on your phone"
            }
            focus("Sign in")
            doubleTap()
            waitFor("Blank input feedback after TalkBack activation") {
                nodes().any { it.text?.toString() == "Enter your Runna email and password." }
            }
            val bitmap = requireNotNull(automation.takeScreenshot())
            File(context.filesDir, "phone-talkback.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
            focus("Back")
            doubleTap()
            waitFor("TalkBack Back action") { scenario.state == Lifecycle.State.DESTROYED }
        }
    }
}
