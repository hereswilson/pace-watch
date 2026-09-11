package dev.wilson.pacewatch

import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.health.services.client.HealthServices
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PlatformProbe

/** Opt-in platform tests. Workout probes use real Health Services; the UI matrix uses previews. */
@PlatformProbe
class PlatformFlowProbe {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation =
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val live
        get() = RecordingBus.mutable.value

    private fun shell(command: String): String =
        automation.executeShellCommand(command).use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
        }

    private fun waitFor(label: String, seconds: Long = 30, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(200)
        }
        fail("Timed out: $label; live=$live; UI=${nodes().mapNotNull { it.text }.joinToString()}")
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            result.add(node)
            repeat(node.childCount) { visit(node.getChild(it)) }
        }
        visit(automation.rootInActiveWindow)
        return result
    }

    private fun tap(label: String) {
        repeat(16) {
            var node = nodes().firstOrNull { it.text?.toString() == label && it.isVisibleToUser }
            if (node != null) {
                while (node != null && !node.isClickable) node = node.parent
                if (
                    node != null &&
                        node.isEnabled &&
                        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ) {
                    SystemClock.sleep(350)
                    return
                }
            }
            nodes()
                .lastOrNull { node ->
                    node.isScrollable &&
                        node.isVisibleToUser &&
                        node.actionList.any {
                            it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        } &&
                        node.actionList.any {
                            it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                        }
                }
                ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(1200)
        }
        fail("Cannot reach $label; UI=${nodes().mapNotNull { it.text }}")
    }

    @Test
    fun requiredPermissionDenialExplainsRecovery() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        context.getSharedPreferences("required-permissions", 0).edit().remove("denied").commit()
        assertNotEquals(
            android.content.pm.PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Start run")
            waitFor("System permission dialog") {
                automation.rootInActiveWindow?.packageName != context.packageName
            }
            for (attempt in 0 until 12) {
                val deny =
                    nodes().firstOrNull {
                        it.text?.toString()?.replace(Regex("[^A-Za-z]"), "") == "Dontallow"
                    }
                if (deny != null) {
                    tap(deny.text.toString())
                    break
                }
                nodes()
                    .filter { it.isScrollable && it.isVisibleToUser }
                    .lastOrNull()
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(150)
            }
            waitFor("Returned to app") {
                automation.rootInActiveWindow?.packageName == context.packageName
            }
            assertNull(live.id)
            waitFor("Explain denied permission") {
                val found = nodes().any { it.text?.toString()?.contains("denied", true) == true }
                if (!found) {
                    nodes()
                        .lastOrNull { it.isScrollable && it.isVisibleToUser }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    SystemClock.sleep(600)
                }
                found
            }
        }
    }

    @Test
    fun permanentDenialProvidesSystemSettingsRecovery() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertNotEquals(
            android.content.pm.PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Start run")
            SystemClock.sleep(700)
            if (automation.rootInActiveWindow?.packageName == context.packageName) tap("Start run")
            waitFor("System settings recovery for permanently denied permissions") {
                automation.rootInActiveWindow
                    ?.packageName
                    ?.toString()
                    ?.contains("settings", true) == true
            }
            assertNull(live.id)
        }
    }

    @Test
    fun disabledSystemLocationDoesNotStartRecording() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val enabled = shell("cmd location is-location-enabled").trim()
        try {
            shell("cmd location set-location-enabled false")
            ActivityScenario.launch(MainActivity::class.java).use {
                tap("Start run")
                SystemClock.sleep(400)
                if (nodes().any { it.text?.toString() == "Start" }) tap("Start")
                waitFor("System Location warning") { live.status.contains("Enable Location") }
                assertNull(live.id)
            }
        } finally {
            shell("cmd location set-location-enabled $enabled")
        }
    }

    @Test
    fun accessibleScreenMatrix() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val args = InstrumentationRegistry.getArguments()
        val label = args.getString("matrixLabel") ?: error("Use tools/platform_probe.py")
        check(label.matches(Regex("[a-zA-Z0-9-]+")))
        val talkback = args.getString("talkback") == "true"
        if (talkback)
            assertTrue(
                "TalkBack must actually be enabled",
                context
                    .getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                    .getEnabledAccessibilityServiceList(-1)
                    .any {
                        it.resolveInfo.serviceInfo.packageName ==
                            "com.google.android.marvin.talkback"
                    },
            )
        val directory = File(context.filesDir, "platform-probe").apply { mkdirs() }
        fun screenshot(name: String) {
            val bitmap = automation.takeScreenshot() ?: error("Screenshot unavailable")
            File(directory, "$label-$name.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        fun reachable(label: String) {
            val trace = mutableListOf<String>()
            repeat(20) {
                var node =
                    nodes().firstOrNull { it.text?.toString() == label && it.isVisibleToUser }
                if (node != null) {
                    while (node != null && !node.isClickable) node = node.parent
                    if (node != null) {
                        val bounds = Rect().also { node!!.getBoundsInScreen(it) }
                        val metrics = context.resources.displayMetrics
                        trace.add(
                            "$label bounds=$bounds display=${metrics.widthPixels}x${metrics.heightPixels} density=${metrics.density}"
                        )
                        val x = bounds.centerX() - metrics.widthPixels / 2.0
                        val y = bounds.centerY() - metrics.heightPixels / 2.0
                        if (
                            x * x + y * y < metrics.widthPixels * metrics.widthPixels / 4.0 &&
                                bounds.height() >= 40 * metrics.density
                        ) {
                            if (talkback) {
                                assertTrue(
                                    "Accessibility focus: $label",
                                    node.isAccessibilityFocused ||
                                        node.performAction(
                                            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS
                                        ),
                                )
                                waitFor("Accessibility focus settled: $label", 3) {
                                    node.refresh()
                                    node.isAccessibilityFocused
                                }
                            }
                            return
                        }
                    }
                }
                // Scroll the target's nearest container, not its enclosing pager.
                var parent = nodes().firstOrNull { it.text?.toString() == label }?.parent
                while (parent != null && !parent.isScrollable) parent = parent.parent
                val scroller =
                    parent ?: nodes().lastOrNull { it.isScrollable && it.isVisibleToUser }
                trace.add("scroll=${scroller?.className} actions=${scroller?.actionList}")
                scroller?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(1200)
            }
            screenshot("failure")
            fail(
                "Unreachable or undersized control: $label; trace=${trace.take(4)}; nodes=${nodes().map { Triple(it.text, it.isVisibleToUser, Rect().also(it::getBoundsInScreen)) }}"
            )
        }
        fun preview(scenario: String): ActivityScenario<MainActivity> {
            val intent =
                Intent()
                    .setClassName(context, "dev.wilson.pacewatch.PreviewActivity")
                    .putExtra("scenario", scenario)
            val activity = ActivityScenario.launch<MainActivity>(intent)
            waitFor("Preview ready") {
                automation.rootInActiveWindow?.packageName == context.packageName
            }
            SystemClock.sleep(600)
            return activity
        }
        shell("input keyevent KEYCODE_WAKEUP")
        preview("running").use {
            reachable("Pause")
            screenshot("running")
            tap("Pause")
            reachable("Resume")
            screenshot("paused")
            tap("Resume")
            reachable("Pause")
            tap("Pause")
            reachable("Finish & save")
            tap("Finish & save")
            reachable("Save")
            screenshot("save")
            reachable("Cancel")
            tap("Cancel")
            reachable("Discard recording")
            tap("Discard recording")
            reachable("Discard")
            screenshot("discard")
            reachable("Cancel")
            tap("Cancel")
        }
        preview("ready-long").use {
            reachable("Start run")
            screenshot("long-title")
            reachable("Saved runs")
        }
        if (!talkback)
            preview("ready").use {
                val before =
                    nodes().map { it.text?.toString() to Rect().also(it::getBoundsInScreen).top }
                repeat(4) {
                    val now = SystemClock.uptimeMillis()
                    val coords =
                        android.view.MotionEvent.PointerCoords().apply {
                            setAxisValue(android.view.MotionEvent.AXIS_SCROLL, -4f)
                        }
                    val props = android.view.MotionEvent.PointerProperties().apply { id = 0 }
                    val event =
                        android.view.MotionEvent.obtain(
                            now,
                            now,
                            android.view.MotionEvent.ACTION_SCROLL,
                            1,
                            arrayOf(props),
                            arrayOf(coords),
                            0,
                            0,
                            1f,
                            1f,
                            0,
                            0,
                            android.view.InputDevice.SOURCE_ROTARY_ENCODER,
                            0,
                        )
                    try {
                        assertTrue(automation.injectInputEvent(event, true))
                    } finally {
                        event.recycle()
                    }
                    SystemClock.sleep(250)
                }
                val after =
                    nodes().map { it.text?.toString() to Rect().also(it::getBoundsInScreen).top }
                assertNotEquals("Rotary input must move the list", before, after)
            }
        File(directory, "$label.json")
            .writeText(
                JSONObject()
                    .put("passed", true)
                    .put("talkback", talkback)
                    .put("widthDp", context.resources.configuration.screenWidthDp)
                    .put("fontScale", context.resources.configuration.fontScale)
                    .toString()
            )
    }

    @Test
    fun realWorkoutSurvivesAmbientBackgroundAndRecreation() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator only" }
        check(live.id == null) { "An existing recording must not be interrupted" }
        val plan = File(context.filesDir, "plan.json")
        val previousPlan = plan.takeIf { it.exists() }?.readBytes()
        val previousAod = shell("settings get secure doze_enabled").trim()
        var runId: String? = null
        var activity: ActivityScenario<MainActivity>? = null
        val noHeart = InstrumentationRegistry.getArguments().getString("noHeart") == "true"
        val revokeToken = InstrumentationRegistry.getArguments().getString("revokeToken")
        val noSensor = InstrumentationRegistry.getArguments().getString("noSensor") == "true"
        if (noSensor) {
            assertEquals(
                android.content.pm.PackageManager.PERMISSION_GRANTED,
                context.checkSelfPermission(android.Manifest.permission.BODY_SENSORS),
            )
            val supported =
                HealthServices.getClient(context)
                    .exerciseClient
                    .getCapabilitiesAsync()
                    .get(5, TimeUnit.SECONDS)
                    .getExerciseTypeCapabilities(
                        androidx.health.services.client.data.ExerciseType.RUNNING
                    )
                    .supportedDataTypes
            assertFalse(
                "Actual emulator capabilities must omit heart rate",
                androidx.health.services.client.data.DataType.HEART_RATE_BPM in supported,
            )
        }
        val prompts = context.getSharedPreferences("optional-permissions", 0)
        val previouslyAsked = prompts.getBoolean("heartAsked", false)
        val coaching = context.getSharedPreferences("coaching", 0)
        val notificationAsked = coaching.getBoolean("notificationAsked", false)
        try {
            if (noHeart) {
                assertNotEquals(
                    android.content.pm.PackageManager.PERMISSION_GRANTED,
                    context.checkSelfPermission(android.Manifest.permission.BODY_SENSORS),
                )
                prompts.edit().putBoolean("heartAsked", true).commit()
                coaching.edit().putBoolean("notificationAsked", true).commit()
            }
            plan.writeText(
                """{"version":1,"title":"SYNTHETIC platform workout","steps":[{"title":"Warm up","seconds":8},{"title":"Cruise","meters":100000},{"title":"Cool down","meters":100000}]}"""
            )
            shell("input keyevent KEYCODE_WAKEUP")
            shell("settings put secure doze_enabled 1")
            activity = ActivityScenario.launch(MainActivity::class.java)
            waitFor("Start run button") { nodes().any { it.text?.toString() == "Start run" } }
            tap("Start run")
            SystemClock.sleep(500)
            if (nodes().any { it.text?.toString() == "Start" }) tap("Start")
            waitFor("Health Services recording") { live.id != null && !live.busy }
            runId = live.id
            waitFor("Synthetic distance and current speed", 45) {
                live.distance > 0 && live.currentSpeed != null
            }
            assertEquals(
                androidx.health.services.client.data.ExerciseTrackedStatus
                    .OWNED_EXERCISE_IN_PROGRESS,
                HealthServices.getClient(context)
                    .exerciseClient
                    .getCurrentExerciseInfoAsync()
                    .get(5, TimeUnit.SECONDS)
                    .exerciseTrackedStatus,
            )
            waitFor("Timed section transition") { live.sectionIndex == 1 }
            if (revokeToken != null) {
                java.util.UUID.fromString(revokeToken)
                waitFor("Committed checkpoint before permission loss") {
                    ArchiveProvider.get(context)
                        .database
                        .recordings()
                        .run(runId!!)
                        ?.pointCount
                        ?.let { it > 0 } == true
                }
                val value =
                    JSONObject()
                        .put("id", runId)
                        .put("token", revokeToken)
                        .put("pid", android.os.Process.myPid())
                        .put("previousAod", previousAod)
                        .put(
                            "previousPlan",
                            previousPlan?.let {
                                android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)
                            } ?: JSONObject.NULL,
                        )
                File(context.filesDir, "platform-probe")
                    .apply { mkdirs() }
                    .resolve("revoke-ready.json")
                    .outputStream()
                    .use {
                        it.write(value.toString().toByteArray())
                        it.fd.sync()
                    }
                waitFor("Host must revoke permission and terminate this process", 90) { false }
            }
            tap("Pause")
            waitFor("Paused") { live.paused && !live.busy }
            val pausedAt = live.moving
            SystemClock.sleep(2000)
            assertEquals("Paused timer must freeze", pausedAt, live.moving)
            tap("Resume")
            waitFor("Resumed") { !live.paused && !live.busy }
            val beforeSleep = live
            shell("input keyevent KEYCODE_SLEEP")
            waitFor("System actually noninteractive") {
                !context.getSystemService(PowerManager::class.java).isInteractive
            }
            SystemClock.sleep(6000)
            shell("input keyevent KEYCODE_WAKEUP")
            waitFor("Same recording after ambient") {
                live.id == runId && live.moving >= beforeSleep.moving + 5000
            }
            assertTrue(live.distance >= beforeSleep.distance)
            waitFor("Workout returns to foreground") {
                automation.rootInActiveWindow?.packageName == context.packageName
            }
            shell("input keyevent KEYCODE_HOME")
            SystemClock.sleep(1500)
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            waitFor("Return from watch face") {
                automation.rootInActiveWindow?.packageName == context.packageName
            }
            assertEquals(runId, live.id)
            activity.recreate()
            waitFor("Recreated UI attached") { nodes().any { it.text?.toString() == "Pause" } }
            assertEquals(runId, live.id)
            tap("Skip section")
            if (nodes().any { it.text?.toString() == "Skip" }) tap("Skip")
            waitFor("Manual section transition") { live.sectionIndex == 2 }
            // Return to the main page, then finish through the same UI as the user.
            activity.recreate()
            tap("Pause")
            waitFor("Paused before save") { live.paused && !live.busy }
            tap("Finish & save")
            tap("Save")
            waitFor("Durable save", 45) { live.id == null && live.savedId == runId }
            val archive = ArchiveProvider.get(context)
            val row = archive.database.recordings().run(runId!!)!!
            assertEquals("saved", row.state)
            assertTrue(row.distance > 0)
            assertTrue("Real callback samples persisted", row.pointCount > 0)
            if (noHeart || noSensor)
                assertEquals("Unavailable heart data must not be fabricated", 0, row.heartCount)
            val workout =
                JSONObject(File(context.filesDir, "outbox/$runId.json").readText())
                    .getJSONObject("workout")
            assertEquals(row.pointCount, workout.getJSONArray("waypoints").length())
            assertTrue(workout.getJSONArray("laps").length() >= 3)
            assertFalse(workout.getBoolean("syncStrava"))
            val report =
                JSONObject()
                    .put("id", runId)
                    .put("distance", row.distance)
                    .put("points", row.pointCount)
                    .put("moving", row.moving)
                    .put("heartCount", row.heartCount)
                    .put("noHeart", noHeart)
                    .put("noSensor", noSensor)
                    .put("ambient", true)
                    .put("recreated", true)
            File(context.filesDir, "platform-probe")
                .apply { mkdirs() }
                .resolve("workout.json")
                .writeText(report.toString())
        } finally {
            if (noHeart) prompts.edit().putBoolean("heartAsked", previouslyAsked).commit()
            if (noHeart) coaching.edit().putBoolean("notificationAsked", notificationAsked).commit()
            if (live.id == runId && runId != null) {
                RunService.current?.command("discard")
                waitFor("Synthetic cleanup") { live.id == null }
            }
            activity?.close()
            runId?.let { ArchiveProvider.get(context).delete(it) }
            if (previousPlan == null) plan.delete() else plan.writeBytes(previousPlan)
            if (previousAod == "null") shell("settings delete secure doze_enabled")
            else shell("settings put secure doze_enabled $previousAod")
            shell("input keyevent KEYCODE_WAKEUP")
        }
    }

    @Test
    fun recoverAfterPermissionRevocation() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val directory = File(context.filesDir, "platform-probe")
        val marker = JSONObject(directory.resolve("revoke-ready.json").readText())
        assertEquals(
            InstrumentationRegistry.getArguments().getString("revokeToken"),
            marker.getString("token"),
        )
        assertNotEquals(marker.getInt("pid"), android.os.Process.myPid())
        assertNotEquals(
            android.content.pm.PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION),
        )
        val archive = ArchiveProvider.get(context)
        val id = marker.getString("id")
        try {
            val before = archive.database.recordings().run(id)!!
            assertTrue(before.pointCount > 0)
            assertTrue(archive.run(id).recoveryAvailable)
            val recovered = archive.recover(id)
            assertFalse(recovered.recoveryAvailable)
            val workout =
                JSONObject(File(context.filesDir, "outbox/$id.json").readText())
                    .getJSONObject("workout")
            assertEquals(before.pointCount, workout.getJSONArray("waypoints").length())
            assertEquals(before.distance, recovered.distance, 0.0)
            directory
                .resolve("permission-recovery.json")
                .writeText(
                    JSONObject()
                        .put("passed", true)
                        .put("points", before.pointCount)
                        .put("distance", before.distance)
                        .toString()
                )
        } finally {
            archive.delete(id)
            val aod = marker.getString("previousAod")
            if (aod == "null") shell("settings delete secure doze_enabled")
            else shell("settings put secure doze_enabled $aod")
            val plan = File(context.filesDir, "plan.json")
            if (marker.isNull("previousPlan")) plan.delete()
            else
                plan.writeBytes(
                    android.util.Base64.decode(
                        marker.getString("previousPlan"),
                        android.util.Base64.NO_WRAP,
                    )
                )
        }
    }
}
