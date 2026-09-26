package dev.wilson.pacewatch.releaseprobe

import android.app.UiAutomation
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Black-box release acceptance: no production classes, reflection, private files, or test hooks.
 */
class ReleaseFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation =
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val app = "dev.wilson.pacewatch"
    private val output =
        File(instrumentation.targetContext.filesDir, "release-acceptance").apply { mkdirs() }

    private fun shell(command: String) =
        automation.executeShellCommand(command).use {
            ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim()
        }

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            result.add(node)
            repeat(node.childCount) { visit(node.getChild(it)) }
        }
        visit(automation.rootInActiveWindow)
        return result
    }

    private fun labels() = nodes().mapNotNull { it.text?.toString() }

    private fun waitFor(label: String, seconds: Long = 45, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "$label: ${labels()}" }
            SystemClock.sleep(200)
        }
    }

    private fun tap(label: String) {
        repeat(18) {
            var node = nodes().firstOrNull { it.text?.toString() == label && it.isVisibleToUser }
            while (node != null && !node.isClickable) node = node.parent
            if (
                node != null &&
                    node.isEnabled &&
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                SystemClock.sleep(350)
                return
            }
            nodes()
                .lastOrNull { n ->
                    n.isScrollable &&
                        n.isVisibleToUser &&
                        n.actionList.any {
                            it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                        }
                }
                ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(700)
        }
        error("Cannot reach $label: ${labels()}")
    }

    private fun shot(name: String) {
        automation.waitForIdle(500, 5000)
        // Accessibility can settle before the Wear navigation transition has drawn.
        SystemClock.sleep(1000)
        val bitmap = requireNotNull(automation.takeScreenshot())
        File(output, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    private fun openApp() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("am start -n $app/.MainActivity")
        waitFor("Ready") {
            automation.rootInActiveWindow?.packageName?.toString() == app && "Start run" in labels()
        }
    }

    @Test
    fun upgradedReleasePreservesHistorySettingsAndRecovery() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator only" }
        val context = instrumentation.targetContext
        assertTrue(context.packageManager.hasSystemFeature("android.hardware.type.watch"))
        assertEquals(
            0,
            context.packageManager.getApplicationInfo(app, 0).flags and
                ApplicationInfo.FLAG_DEBUGGABLE,
        )
        assertEquals(2L, context.packageManager.getPackageInfo(app, 0).longVersionCode)
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        assertEquals("Synthetic upgrade account must remain offline", 0, network.allNetworks.size)
        assertFalse(shell("dumpsys activity services $app").contains("RunService"))
        val report = JSONObject().put("passed", false)
        try {
            openApp()
            tap("Settings")
            tap("Free run target")
            waitFor("Retained target and units") { "Current: 5:17 /\u2060km" in labels() }
            report.put("targetLabels", JSONArray(labels()))
            shot("upgrade-target")
            tap("Back")
            tap("Done")
            tap("Saved runs")
            waitFor("Retained saved recording") {
                labels().any { it.endsWith("\nSYNTHETIC UPGRADE") }
            }
            tap(labels().first { it.endsWith("\nSYNTHETIC UPGRADE") })
            waitFor("Saved summary") { "SAVED ON WATCH" in labels() }
            assertTrue("0.03 km" in labels())
            assertTrue("0:10" in labels())
            report.put("savedLabels", JSONArray(labels()))
            shot("upgrade-saved")
            tap("Done")
            tap("Saved runs")
            waitFor("Retained checkpoint") { labels().any { it.endsWith(" (interrupted)") } }
            tap(labels().first { it.endsWith(" (interrupted)") })
            waitFor("Recovery remains explicit") { "INTERRUPTED RUN" in labels() }
            shot("upgrade-interrupted")
            tap("Recover & save")
            waitFor("Recovery consent") { "Recover this run?" in labels() }
            tap("Cancel")
            assertTrue("Cancel must retain recoverable checkpoint", "INTERRUPTED RUN" in labels())
            tap("Recover & save")
            tap("Save")
            waitFor("Recovered checkpoint saved") { "SAVED ON WATCH" in labels() }
            assertTrue("0.01 km" in labels())
            assertTrue("0:04" in labels())
            report.put("recoveredLabels", JSONArray(labels()))
            shot("upgrade-recovered")
            assertEquals(0, network.allNetworks.size)
            report.put("passed", true)
        } finally {
            shell("am force-stop $app")
            File(output, "upgrade.json").writeText(report.toString(2))
        }
    }

    @Test
    fun offlineAccountCheckReleasesControlsAndPreservesPresentation() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator only" }
        val context = instrumentation.targetContext
        assertTrue(context.packageManager.hasSystemFeature("android.hardware.type.watch"))
        assertNotEquals(app, context.packageName)
        val info = context.packageManager.getApplicationInfo(app, 0)
        assertEquals(0, info.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        assertFalse(shell("dumpsys activity services $app").contains("RunService"))
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        assertNull("Must be offline before synthetic account use", network.activeNetwork)
        assertEquals(
            "No alternate network may send synthetic credentials",
            0,
            network.allNetworks.size,
        )
        val report = JSONObject().put("passed", false).put("networkCount", 0)
        try {
            openApp()
            tap("Settings")
            tap("Runna connection")
            assertTrue("Session saved. Check connection to verify." in labels())
            assertEquals(0, network.allNetworks.size)
            tap("Check connection")
            waitFor("Connection attempt finishes") {
                ("Receive from phone" in labels() || "Check connection" in labels()) &&
                    "Cancel" !in labels()
            }
            repeat(5) {
                nodes()
                    .lastOrNull { it.isScrollable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                SystemClock.sleep(150)
            }
            report.put("resultLabels", JSONArray(labels()))
            shot("account-offline")
            assertTrue("Session saved. Check connection to verify." in labels())
            assertTrue(
                "Show recovery guidance, not the transport exception",
                "Could not connect to Runna. Check internet or try linking again." in labels(),
            )
            tap("Check connection")
            waitFor("Retry finishes") {
                ("Receive from phone" in labels() || "Check connection" in labels()) &&
                    "Cancel" !in labels()
            }
            tap("Back")
            waitFor("Back restores settings") {
                "SETTINGS" in labels() || "Heart-rate zones" in labels()
            }
            assertEquals(0, network.allNetworks.size)
            report.put("passed", true)
        } finally {
            shell("am force-stop $app")
            File(output, "account-offline.json").writeText(report.toString(2))
        }
    }

    @Test
    fun optimizedRunSavesAndReopensAfterProcessRestart() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator only" }
        assertTrue(
            instrumentation.targetContext.packageManager.hasSystemFeature(
                "android.hardware.type.watch"
            )
        )
        assertNotEquals(app, instrumentation.targetContext.packageName)
        val info = instrumentation.targetContext.packageManager.getApplicationInfo(app, 0)
        assertEquals(
            "The app under test must be a non-debuggable release",
            0,
            info.flags and ApplicationInfo.FLAG_DEBUGGABLE,
        )
        assertFalse(
            "Do not interrupt an existing run",
            shell("dumpsys activity services $app").contains("RunService"),
        )
        val screenTimeout = shell("settings get system screen_off_timeout")
        val report =
            JSONObject()
                .put("passed", false)
                .put("targetApp", app)
                .put("runnerHost", instrumentation.targetContext.packageName)
                .put("targetDebuggable", false)
        var started = false
        var saved = false
        try {
            shell("settings put system screen_off_timeout 600000")
            openApp()
            val appPids = shell("pidof $app").split(" ").filter { it.isNotBlank() }
            val runnerPid = android.os.Process.myPid()
            assertTrue(appPids.isNotEmpty())
            assertFalse(
                "Runner must not share the optimized app process",
                runnerPid.toString() in appPids,
            )
            report.put("runnerPid", runnerPid).put("targetPids", JSONArray(appPids))
            assertTrue(
                "Select Free run before this opt-in probe; do not change a private plan",
                "Free run" in labels(),
            )
            tap("Start run")
            started = true
            if ("Start this run?" in labels()) tap("Start")
            waitFor("Recording controls") { "Pause" in labels() }
            waitFor("Current pace from native provider") {
                labels().any { Regex("Now [0-9]+:[0-9]+.*").matches(it) }
            }
            // Accumulate enough real provider distance to exceed the displayed rounding precision.
            SystemClock.sleep(12000)
            shot("running")
            report.put("runningLabels", JSONArray(labels()))
            tap("Pause")
            waitFor("Paused") { "PAUSED" in labels() }
            tap("Resume")
            waitFor("Resumed") { "Pause" in labels() }
            tap("Pause")
            waitFor("Paused again") { "PAUSED" in labels() }
            tap("Finish & save")
            tap("Save")
            waitFor("Durable save summary") { "SAVED ON WATCH" in labels() }
            val summary = labels()
            val distance =
                summary.firstOrNull { Regex("[0-9]+(?:[.][0-9]+)? (?:mi|km)").matches(it) }
            assertNotNull("Saved distance must be shown", distance)
            assertTrue(
                "Saved distance must be positive",
                distance!!.substringBefore(' ').toDouble() > 0,
            )
            saved = true
            report.put("summaryLabels", JSONArray(summary))
            shot("saved")
            waitFor("Recording service stops") {
                !shell("dumpsys activity services $app").contains("RunService")
            }
            shell("am force-stop $app")
            openApp()
            tap("Saved runs")
            waitFor("New saved entry") { labels().any { "\nPace Watch run" in it } }
            val entry = labels().first { "\nPace Watch run" in it }
            tap(entry)
            waitFor("Reopened durable summary") { "SAVED ON WATCH" in labels() }
            val reopened = labels()
            assertTrue("Distance survives process restart", distance in reopened)
            assertTrue("Summary survives process restart", summary.take(4).all { it in reopened })
            shot("reopened")
            report
                .put("historyEntry", entry)
                .put("reopenedLabels", JSONArray(reopened))
                .put("reopenedAfterProcessRestart", true)
                .put("passed", true)
        } finally {
            if (
                started && !saved && shell("dumpsys activity services $app").contains("RunService")
            ) {
                runCatching {
                        shell("input keyevent KEYCODE_WAKEUP")
                        if ("Pause" in labels()) tap("Pause")
                        tap("Discard recording")
                        tap("Discard")
                    }
                    .onFailure { report.put("cleanupFailure", it.javaClass.simpleName) }
            }
            if (screenTimeout == "null") shell("settings delete system screen_off_timeout")
            else shell("settings put system screen_off_timeout $screenTimeout")
            File(output, "result.json").writeText(report.toString(2))
        }
    }
}
