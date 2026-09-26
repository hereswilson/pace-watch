package dev.wilson.pacewatch

import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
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
                        // Ask Compose for the minimum reveal movement; a whole-page scroll can
                        // overshoot a partially visible control at enlarged font sizes.
                        if (
                            node.performAction(
                                AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id
                            )
                        ) {
                            SystemClock.sleep(1200)
                            return@repeat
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
    fun materialDesignFlows() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val label = InstrumentationRegistry.getArguments().getString("matrixLabel") ?: "design"
        check(label.matches(Regex("[a-zA-Z0-9-]+")))
        val directory = File(context.filesDir, "platform-probe").apply { mkdirs() }
        val settings = LocalSettings(context)
        val original = settings.read()
        val scenes = mutableListOf<String>()
        fun shot(scene: String) {
            SystemClock.sleep(500)
            val bitmap = automation.takeScreenshot() ?: error("Screenshot unavailable")
            File(directory, "$label-$scene.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
            scenes.add(scene)
        }
        fun preview(scene: String, action: () -> Unit) {
            val intent =
                Intent()
                    .setClassName(context, "dev.wilson.pacewatch.PreviewActivity")
                    .putExtra("scenario", scene)
            ActivityScenario.launch<MainActivity>(intent).use {
                waitFor("Preview $scene") {
                    automation.rootInActiveWindow?.packageName == context.packageName
                }
                SystemClock.sleep(700)
                action()
            }
        }
        fun control(text: String): AccessibilityNodeInfo {
            var node =
                nodes().firstOrNull { it.text?.toString() == text && it.isVisibleToUser }
                    ?: error("Missing $text")
            while (!node.isClickable) node = node.parent ?: error("Not clickable: $text")
            return node
        }
        try {
            shell("input keyevent KEYCODE_WAKEUP")
            settings.write(original.copy(miles = false))
            preview("design-target") {
                waitFor("Metric targets") { nodes().any { it.text?.toString() == "5:00 /km" } }
                assertFalse(nodes().any { it.text?.contains("/mi") == true })
                shot("metric-target")
                tap("5:00 /km")
                waitFor("Target saved") { settings.read().target == 300 }
            }
            preview("design-settings") {
                val before = settings.read().voice
                tap("Voice cues")
                waitFor("Switch persists") { settings.read().voice != before }
                val switch = control("Voice cues")
                assertTrue("Native checkable state", switch.isCheckable)
                assertEquals(settings.read().voice, switch.isChecked)
                shot("settings")
            }
            preview("design-cues") {
                tap("All voice")
                waitFor("Master switch") { control("All voice").isChecked == settings.read().voice }
                shot("cues")
                tap("Pace vibration")
                assertTrue(control("Pace vibration").isCheckable)
                shot("cue-options")
            }
            preview("design-zones") {
                // Enlarged text can put the field below the initial viewport.
                repeat(5) {
                    if (
                        nodes().none {
                            it.contentDescription?.contains("Heart-rate boundaries") == true
                        }
                    ) {
                        nodes()
                            .lastOrNull { it.isScrollable }
                            ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        SystemClock.sleep(1000)
                    }
                }
                assertTrue(
                    nodes().any { it.contentDescription?.contains("Heart-rate boundaries") == true }
                )
                nodes()
                    .first { it.contentDescription?.contains("Heart-rate boundaries") == true }
                    .performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id
                    )
                SystemClock.sleep(1200)
                val field =
                    nodes().first {
                        it.contentDescription?.contains("Heart-rate boundaries") == true
                    }
                val fieldBounds = Rect().also(field::getBoundsInScreen)
                assertTrue(
                    "Editor target is at least 48dp: $fieldBounds",
                    fieldBounds.height() >= 48 * context.resources.displayMetrics.density - 1,
                )
                shot("zones")
            }
            preview("account-wait") {
                tap("Receive from phone")
                waitFor("Account progress visible") {
                    nodes().any { it.text?.toString() == "Working..." }
                }
                shot("account-working")
                tap("Cancel")
                waitFor("Cancelled connection") {
                    nodes().any { it.text?.toString() == "SETTINGS" }
                }
            }
            preview("running") {
                val pause = control("Pause")
                val bounds = Rect().also(pause::getBoundsInScreen)
                assertTrue(bounds.height() >= 48 * context.resources.displayMetrics.density - 1)
                val scroller =
                    nodes().lastOrNull {
                        it.isScrollable &&
                            it.actionList.any { a ->
                                a.id ==
                                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                            }
                    }
                scroller?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(1000)
                assertEquals(
                    "Pause remains anchored while metrics scroll",
                    bounds,
                    Rect().also(control("Pause")::getBoundsInScreen),
                )
                shot("anchored-pause")
                tap("Pause")
                tap("Music")
                shot("music-empty")
                tap("Back")
                waitFor("Return to paused run") {
                    nodes().any { it.text?.toString() == "Finish & save" }
                }
            }
            preview("music-long") {
                tap("Pause")
                tap("Music")
                tap("Pause")
                waitFor("Playback toggled") { nodes().any { it.text?.toString() == "Play" } }
                control("Play")
                    .performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id
                    )
                SystemClock.sleep(1000)
                val play = control("Play")
                val bounds = Rect().also(play::getBoundsInScreen)
                assertTrue(
                    "Media width >= 48dp: $bounds",
                    bounds.width() >= 48 * context.resources.displayMetrics.density - 1,
                )
                assertTrue(
                    "Media height >= 48dp: $bounds",
                    bounds.height() >= 48 * context.resources.displayMetrics.density - 1,
                )
                shot("music-controls")
                tap("Next")
                // Return to track metadata; Back later restores the paused page's scroll position.
                repeat(6) {
                    nodes()
                        .lastOrNull {
                            it.isScrollable &&
                                it.actionList.any { a ->
                                    a.id ==
                                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
                                            .id
                                }
                        }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    SystemClock.sleep(400)
                }
                waitFor("Next media track") { nodes().any { it.text?.toString() == "Next track" } }
                shot("music-next")
                tap("Back")
                waitFor("Music back") { nodes().any { it.text?.toString() == "Finish & save" } }
            }
            File(directory, "$label.json")
                .writeText(
                    JSONObject()
                        .put("passed", true)
                        .put("widthDp", context.resources.configuration.screenWidthDp)
                        .put("fontScale", context.resources.configuration.fontScale)
                        .put("scenes", org.json.JSONArray(scenes))
                        .toString()
                )
        } finally {
            settings.write(original)
        }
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
        val probeArgs = InstrumentationRegistry.getArguments()
        val unknownAccuracy = probeArgs.getString("unknownAccuracy") == "true"
        val chargingOverlay = probeArgs.getString("chargingOverlay") == "true"
        val noHeart = probeArgs.getString("noHeart") == "true"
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
            val cooldownMeters =
                if (InstrumentationRegistry.getArguments().getString("pressureAction") == "goal") 40
                else 100000
            plan.writeText(
                """{"version":1,"title":"SYNTHETIC platform workout","steps":[{"title":"Warm up","seconds":8},{"title":"Cruise","meters":100000},{"title":"Cool down","meters":$cooldownMeters}]}"""
            )
            shell("input keyevent KEYCODE_WAKEUP")
            shell("settings put secure doze_enabled 1")
            activity = ActivityScenario.launch(MainActivity::class.java)
            if (InstrumentationRegistry.getArguments().getString("runningFrames") == "true") {
                tap("Settings")
                runningFrames(control = true)
                if (InstrumentationRegistry.getArguments().getString("settingsFrames") == "true")
                    return
                tap("Done")
            }
            waitFor("Ready screen") { nodes().any { it.text?.toString() == "PACE WATCH" } }
            tap("Start run")
            SystemClock.sleep(500)
            if (nodes().any { it.text?.toString() == "Start this run?" }) tap("Start")
            waitFor("Health Services recording") { live.id != null && !live.busy }
            runId = live.id
            waitFor("Synthetic distance and current speed", 45) {
                live.distance > 0 && live.currentSpeed != null
            }
            if (unknownAccuracy) {
                waitFor("Provider reports unknown GPS accuracy") {
                    live.gps == "GPS accuracy unknown" && live.gpsAccuracy == null
                }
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
            if (InstrumentationRegistry.getArguments().getString("runningFrames") == "true") {
                val static =
                    InstrumentationRegistry.getArguments().getString("staticFrames") == "true"
                if (static) {
                    val frozen =
                        dev.wilson.pacewatch.presentation.UiState(
                            screen = dev.wilson.pacewatch.presentation.Screen.RUNNING,
                            live = live,
                            preferences = LocalSettings(context).read(),
                        )
                    RunService.current?.command("discard")
                    waitFor("Recorder stopped for static UI comparison") {
                        live.id == null && RunService.current == null
                    }
                    activity.onActivity { host ->
                        host.setContent {
                            dev.wilson.pacewatch.ui.PaceApp(frozen, false, "12:00", {})
                        }
                    }
                }
                runningFrames(static = static)
                return
            }
            InstrumentationRegistry.getArguments().getString("pressureAction")?.let {
                waitFor("Accepted GPS checkpoint before pressure") {
                    ArchiveProvider.get(context)
                        .database
                        .recordings()
                        .run(runId!!)
                        ?.pointCount
                        ?.let { count -> count > 0 } == true
                }
                if (it == "save-write") {
                    val id = requireNotNull(runId)
                    File(context.filesDir, "platform-probe").mkdirs()
                    val database = ArchiveProvider.get(context).database
                    val before = requireNotNull(database.recordings().run(id))
                    java.util.UUID.fromString(id)
                    tap("Pause")
                    waitFor("Paused before failed finish") { live.paused && !live.busy }
                    // Reject only sealing this synthetic run; ordinary checkpoints still work.
                    database.openHelper.writableDatabase.execSQL(
                        "CREATE TRIGGER pace_finish_probe BEFORE UPDATE ON recorded_runs WHEN OLD.id = '$id' AND NEW.state = 'ready' BEGIN SELECT RAISE(ABORT, 'Synthetic finish write failure'); END"
                    )
                    var triggerCreated = true
                    try {
                        tap("Finish & save")
                        tap("Cancel")
                        assertFalse(live.ended)
                        assertEquals(id, live.id)
                        tap("Finish & save")
                        tap("Save")
                        waitFor("Failed finish releases controls") {
                            live.id == id && live.ended && live.storageFailed && !live.busy
                        }
                        val retained = requireNotNull(database.recordings().run(id))
                        assertEquals("recording", retained.state)
                        assertTrue(retained.pointCount >= before.pointCount)
                        assertTrue(retained.distance >= before.distance)
                        assertNull(live.savedId)
                        assertTrue(live.paused)
                        assertEquals(
                            "Could not save locally. Your data is retained; try again.\n" +
                                "Storage error: recent data is not saved",
                            live.status,
                        )
                        waitFor("Stopped error UI") {
                            nodes().any { it.text?.toString() == "STOPPED" }
                        }
                        assertFalse(nodes().any { it.text?.toString() == "Resume" })
                        val bitmap = requireNotNull(automation.takeScreenshot())
                        File(context.filesDir, "platform-probe/finish-write-error.png")
                            .outputStream()
                            .use {
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                            }
                        bitmap.recycle()
                        database.openHelper.writableDatabase.execSQL(
                            "DROP TRIGGER pace_finish_probe"
                        )
                        triggerCreated = false
                        tap("Finish & save")
                        tap("Save")
                        waitFor("Retry durably saves the same run") {
                            live.id == null && live.savedId == id
                        }
                        val saved = requireNotNull(database.recordings().run(id))
                        assertEquals("saved", saved.state)
                        assertTrue(saved.pointCount >= retained.pointCount)
                        assertTrue(saved.distance >= retained.distance)
                        assertFalse(
                            JSONObject(saved.biometrics).optBoolean("sensorStopUnconfirmed")
                        )
                        waitFor("Saved summary after retry") {
                            nodes().any { it.text?.toString() == "SAVED ON WATCH" }
                        }
                        assertEquals(
                            androidx.health.services.client.data.ExerciseTrackedStatus
                                .NO_EXERCISE_IN_PROGRESS,
                            HealthServices.getClient(context)
                                .exerciseClient
                                .getCurrentExerciseInfoAsync()
                                .get(5, TimeUnit.SECONDS)
                                .exerciseTrackedStatus,
                        )
                        File(context.filesDir, "platform-probe/finish-write-retry.json")
                            .writeText(
                                JSONObject()
                                    .put("passed", true)
                                    .put("sameRecordingPreserved", true)
                                    .put("cancelPreservesRun", true)
                                    .put("plainLanguageError", true)
                                    .put("retryThroughUi", true)
                                    .put("nativeExerciseStopped", true)
                                    .toString()
                            )
                    } finally {
                        if (triggerCreated)
                            database.openHelper.writableDatabase.execSQL(
                                "DROP TRIGGER pace_finish_probe"
                            )
                    }
                    return
                }
                if (it == "outage") {
                    fun capture(name: String, pages: Boolean = true) {
                        val metrics = context.resources.displayMetrics
                        fun scrollNode(action: Int) =
                            nodes().lastOrNull { node ->
                                node.isScrollable &&
                                    node.isVisibleToUser &&
                                    node.actionList.any { it.id == action }
                            }
                        fun swipe(up: Boolean) {
                            val x = metrics.widthPixels / 2
                            val top = metrics.heightPixels * 45 / 100
                            val bottom = metrics.heightPixels * 65 / 100
                            shell(
                                "input swipe $x ${if (up) bottom else top} $x ${if (up) top else bottom} 800"
                            )
                            SystemClock.sleep(350)
                        }
                        var finished = !pages
                        for (page in 0 until if (pages) 24 else 2) {
                            SystemClock.sleep(300)
                            val bitmap = requireNotNull(automation.takeScreenshot())
                            val suffix = if (page == 0) "" else "-page$page"
                            File(context.filesDir, "platform-probe/$name$suffix.png")
                                .outputStream()
                                .use {
                                    bitmap.compress(
                                        android.graphics.Bitmap.CompressFormat.PNG,
                                        100,
                                        it,
                                    )
                                }
                            bitmap.recycle()
                            if (!pages && page == 1) break
                            if (scrollNode(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == null) {
                                finished = true
                                break
                            }
                            swipe(true)
                        }
                        check(finished) { "Scroll capture did not reach the end: $name" }
                        for (page in 0 until 24) {
                            val scroller =
                                scrollNode(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) ?: return
                            check(
                                scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                            ) {
                                "Could not restore scroll position: $name"
                            }
                            SystemClock.sleep(500)
                        }
                        error("Scroll capture did not restore the top: $name")
                    }
                    exerciseSustainedOutage(
                        context,
                        runId!!,
                        InstrumentationRegistry.getArguments().getString("failLocalSave") == "true",
                    ) { retry ->
                        shell("input keyevent KEYCODE_WAKEUP")
                        if (retry) {
                            capture("outage-write-error")
                            tap("Retry local save")
                        } else {
                            capture("outage-recovery")
                            tap("Save available data")
                            capture("outage-confirm")
                            val title =
                                nodes().single { it.text?.toString() == "Save available data?" }
                            val bounds = Rect().also(title::getBoundsInScreen)
                            val metrics = context.resources.displayMetrics
                            val radius = minOf(metrics.widthPixels, metrics.heightPixels) / 2.0 - 4
                            assertTrue(
                                "Confirmation heading must clear round edge: $bounds",
                                listOf(bounds.left, bounds.right).all { x ->
                                    listOf(bounds.top, bounds.bottom).all { y ->
                                        val dx = x - metrics.widthPixels / 2.0
                                        val dy = y - metrics.heightPixels / 2.0
                                        dx * dx + dy * dy <= radius * radius
                                    }
                                },
                            )
                            tap("Cancel")
                            assertEquals(runId, live.id)
                            assertFalse("Cancel must not save or end the run", live.ended)
                            tap("Save available data")
                            shell("input keyevent KEYCODE_BACK")
                            waitFor("Back returns to recovery") {
                                nodes().any { it.text?.toString() == "Run control failed" }
                            }
                            assertEquals(runId, live.id)
                            assertFalse("Back must not save or end the run", live.ended)
                            tap("Save available data")
                            tap("Save locally")
                        }
                    }
                    val saved =
                        requireNotNull(
                            ArchiveProvider.get(context).database.recordings().run(runId!!)
                        )
                    activity.close()
                    activity = ActivityScenario.launch(MainActivity::class.java)
                    waitFor("Saved summary after fresh activity") {
                        nodes().any { it.text?.toString() == "SAVED ON WATCH" }
                    }
                    tap("Done")
                    tap("Saved runs")
                    val date =
                        java.text
                            .SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(saved.start))
                    tap("$date\n${saved.title}")
                    waitFor("Persisted sensor warning after history reopen") {
                        nodes().any {
                            it.text?.toString() == "Saved locally. Sensor stop was not confirmed."
                        }
                    }
                    val reportFile =
                        File(
                            context.filesDir,
                            "platform-probe/sustained-outage" +
                                if (probeArgs.getString("failLocalSave") == "true")
                                    "-write-retry.json"
                                else ".json",
                        )
                    reportFile.writeText(
                        JSONObject(reportFile.readText())
                            .put("warningReopenedFromHistory", true)
                            .toString()
                    )
                    capture("outage-reopened", pages = false)
                    return
                }
                if (it == "goal") {
                    exerciseDistanceGoalFailure(
                        context,
                        runId!!,
                        InstrumentationRegistry.getArguments().getString("rejectRequest") == "true",
                    )
                    return
                }
                exerciseServicePressure(
                    context,
                    it,
                    runId!!,
                    InstrumentationRegistry.getArguments().getString("rejectRequest") == "true",
                    InstrumentationRegistry.getArguments().getString("loseResponse") == "true",
                    InstrumentationRegistry.getArguments().getString("stallResponse") == "true",
                    InstrumentationRegistry.getArguments().getString("stallRequest") == "true",
                    InstrumentationRegistry.getArguments().getString("suppressCallbacks") == "true",
                )
                return
            }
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
            waitFor("Same recording after noninteractive interval") {
                live.id == runId && live.moving >= beforeSleep.moving + 5000
            }
            assertTrue(live.distance >= beforeSleep.distance)
            if (chargingOverlay) {
                val battery =
                    context.registerReceiver(
                        null,
                        android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ) ?: error("Battery state unavailable")
                assertTrue(
                    "Charging-overlay fixture must actually be plugged into power",
                    battery.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0,
                )
                assertTrue(
                    "Platform must report charging or full battery status",
                    battery.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) in
                        setOf(
                            android.os.BatteryManager.BATTERY_STATUS_CHARGING,
                            android.os.BatteryManager.BATTERY_STATUS_FULL,
                        ),
                )
                waitFor("System charging activity is actually displayed") {
                    automation.rootInActiveWindow?.packageName ==
                        "com.google.android.wearable.sysui" &&
                        shell("dumpsys window").lineSequence().any { line ->
                            line.contains("mCurrentFocus=") &&
                                line.contains(
                                    "com.google.android.clockwork.sysui.experiences.charging.ChargingActivity"
                                )
                        }
                }
                val activeNotification =
                    context
                        .getSystemService(android.app.NotificationManager::class.java)
                        .activeNotifications
                        .single { it.id == 1 }
                        .notification
                assertTrue(
                    activeNotification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0
                )
                assertTrue(
                    activeNotification.extras.containsKey(
                        "android.wearable.ongoingactivities.EXTENSIONS"
                    )
                )
                assertNotNull(activeNotification.contentIntent)
                // Invoke the real notification's user return action, not a test-created Activity
                // intent.
                activeNotification.contentIntent.send()
            }
            waitFor("Workout returns to foreground") {
                automation.rootInActiveWindow?.packageName == context.packageName
            }
            assertEquals(runId, live.id)
            assertTrue(live.distance >= beforeSleep.distance)
            if (unknownAccuracy) {
                assertEquals("GPS accuracy unknown", live.gps)
                assertNull(live.gpsAccuracy)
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
            if (unknownAccuracy)
                assertEquals("Unqualified GPS must not invent a route", 0, row.pointCount)
            else assertTrue("Real callback samples persisted", row.pointCount > 0)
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
                    .put("noninteractiveContinuity", true)
                    .put("unknownAccuracy", unknownAccuracy)
                    .put("chargingOverlay", chargingOverlay)
                    .put("notificationReturn", chargingOverlay)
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

    private fun runningFrames(control: Boolean = false, static: Boolean = false) {
        assertEquals(
            0,
            context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE,
        )
        val metrics = context.resources.displayMetrics
        val power = context.getSystemService(PowerManager::class.java)
        val displays = context.getSystemService(android.hardware.display.DisplayManager::class.java)
        val observations = org.json.JSONArray()
        fun observe(phase: String) {
            observations.put(
                JSONObject()
                    .put("phase", phase)
                    .put("uptimeMs", SystemClock.uptimeMillis())
                    .put("interactive", power.isInteractive)
                    .put(
                        "displayState",
                        displays.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state,
                    )
            )
        }
        fun diagnostic(phase: String) {
            observe(phase)
            val report =
                JSONObject()
                    .put("control", control)
                    .put("observations", observations)
                    .put(
                        "visibleText",
                        org.json.JSONArray(
                            nodes().filter { it.isVisibleToUser }.mapNotNull { it.text?.toString() }
                        ),
                    )
            instrumentation.sendStatus(
                2,
                android.os.Bundle().apply { putString("frameState", report.toString()) },
            )
        }
        fun swipe(up: Boolean, fullPage: Boolean = false) {
            observe(if (up) "beforeUp" else "beforeDown")
            val top = (metrics.heightPixels * if (fullPage) .10 else .25).toInt()
            val bottom = (metrics.heightPixels * if (fullPage) .70 else .65).toInt()
            shell(
                "input swipe ${metrics.widthPixels / 2} ${if (up) bottom else top} ${metrics.widthPixels / 2} ${if (up) top else bottom} 400"
            )
        }
        fun visible(label: String) =
            nodes().any { it.isVisibleToUser && it.text?.toString() == label }
        if (!control) {
            fun settled(label: String, otherPageLabel: String): Boolean {
                var previous: Rect? = null
                var stable = 0
                repeat(12) {
                    val matching =
                        nodes().firstOrNull { it.isVisibleToUser && it.text?.toString() == label }
                    val bounds = matching?.let { Rect().also(it::getBoundsInScreen) }
                    if (bounds != null && bounds == previous && !visible(otherPageLabel)) stable++
                    else stable = 0
                    if (stable >= 3) return true
                    previous = bounds
                    SystemClock.sleep(100)
                }
                return false
            }
            fun navigate(label: String, otherPageLabel: String, up: Boolean) {
                repeat(6) {
                    swipe(up, fullPage = true)
                    if (settled(label, otherPageLabel)) return
                }
                diagnostic("navigationFailure")
                fail("Page must settle on $label without $otherPageLabel")
            }
            navigate("RUN TOTALS", "Pause", true)
            diagnostic("totalsPreflight")
            navigate("SECTION AVERAGE", "RUN TOTALS", false)
            diagnostic("pacePreflight")
        }
        repeat(2) {
            swipe(true)
            swipe(false)
        }
        val reports = org.json.JSONArray()
        val repetitions =
            if (
                control &&
                    InstrumentationRegistry.getArguments().getString("settingsFrames") != "true"
            )
                3
            else InstrumentationRegistry.getArguments().getString("frameRepetitions")?.toInt() ?: 3
        require(repetitions in 3..12)
        val capture =
            InstrumentationRegistry.getArguments().getString("captureFrameFailure") == "true"
        var captured = false
        repeat(repetitions) {
            val before = live
            shell("dumpsys gfxinfo ${context.packageName} reset")
            repeat(10) {
                swipe(true)
                swipe(false)
            }
            val raw = shell("dumpsys gfxinfo ${context.packageName} framestats")
            fun number(pattern: String) =
                requireNotNull(Regex(pattern, RegexOption.MULTILINE).find(raw))
                    .groupValues[1]
                    .toInt()
            val frames = number("^Total frames rendered:\\s*(\\d+)")
            val janky = number("^Janky frames:\\s*(\\d+)")
            val p95 = number("^95th percentile:\\s*(\\d+)ms")
            assertEquals(before.id, live.id)
            if (static) {
                assertNull(live.id)
                assertNull(RunService.current)
            }
            if (!control && !static) {
                assertFalse(live.paused || live.ended)
                assertTrue(
                    "Moving clock must advance during rendering",
                    live.moving > before.moving,
                )
                assertTrue(live.distance >= before.distance)
            }
            val geometry = org.json.JSONArray()
            if (capture && !control) {
                nodes()
                    .filter {
                        it.isVisibleToUser &&
                            it.text?.toString() in
                                setOf("SECTION AVERAGE", "Pause", "RUN TOTALS", "Lock touch")
                    }
                    .forEach { node ->
                        val bounds = Rect().also(node::getBoundsInScreen)
                        geometry.put(
                            JSONObject()
                                .put("text", node.text.toString())
                                .put("bounds", bounds.toShortString())
                        )
                    }
                if (!captured && janky * 100.0 / maxOf(1, frames) > 10) {
                    check(automation.rootInActiveWindow?.packageName == context.packageName)
                    shell("screencap -p /data/local/tmp/pace-frame-failure.png")
                    captured = true
                }
            }
            reports.put(
                JSONObject()
                    .put("endpointGeometry", geometry)
                    .put("frames", frames)
                    .put("jankyFrames", janky)
                    .put("jankPercent", janky * 100.0 / maxOf(1, frames))
                    .put("p95Ms", p95)
                    .put("movingDeltaMs", live.moving - before.moving)
                    .put("raw", raw)
            )
        }
        val report =
            JSONObject()
                .put("releaseDebuggable", false)
                .put("staticRecording", static)
                .put("failureScreenshotCaptured", captured)
                .put("runs", reports)
                .put("width", metrics.widthPixels)
                .put("height", metrics.heightPixels)
                .put("fontScale", context.resources.configuration.fontScale)
        instrumentation.sendStatus(
            2,
            android.os.Bundle().apply {
                putString(if (control) "settingsControl" else "runningFrames", report.toString())
            },
        )
        diagnostic("measuredEnd")
        if (control) return
        for (i in 0 until reports.length()) {
            val run = reports.getJSONObject(i)
            assertTrue("Frame count: $run", run.getInt("frames") >= 100)
            assertTrue("p95 frame time: $run", run.getInt("p95Ms") <= 34)
            assertTrue("Janky frames: $run", run.getDouble("jankPercent") <= 10)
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
