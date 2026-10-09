package dev.wilson.pacewatch

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.presentation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class PresentationTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun before() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun after() {
        Dispatchers.resetMain()
    }

    @Test
    fun localContentReadinessWaitsForStoredPreferences() {
        val gate = CompletableDeferred<Unit>()
        val store =
            Store().apply {
                overviewGate = gate
                prefs = Preferences(miles = false)
            }
        val model = RunViewModel(Recorder(), store, Account())
        assertFalse(model.state.value.localContentReady)
        assertTrue(model.state.value.working)
        gate.complete(Unit)
        assertTrue(model.state.value.localContentReady)
        assertFalse(model.state.value.preferences.miles)
        assertFalse(model.state.value.working)
    }

    @Test
    fun failedLocalLoadDoesNotReportSuccessfulContentReadiness() {
        val store = Store().apply { overviewFailure = true }
        val model = RunViewModel(Recorder(), store, Account())
        assertFalse(model.state.value.localContentReady)
        assertFalse(model.state.value.working)
        assertEquals("Local storage unavailable", model.state.value.message)
    }

    @Test
    fun failedOrPendingOverviewCannotPrepareOrStartWithDefaults() {
        for (pending in listOf(false, true)) {
            val gate = CompletableDeferred<Unit>()
            val store =
                Store().apply {
                    overviewFailure = !pending
                    if (pending) overviewGate = gate
                }
            val recorder = Recorder().apply { state.value = RecordingSnapshot(gps = "GPS good") }
            val model = RunViewModel(recorder, store, Account())
            model.dispatch(Action.Prepare)
            model.dispatch(Action.Start)
            assertTrue(
                "No recording command before local overview is ready",
                recorder.calls.isEmpty(),
            )
            assertNull(model.state.value.confirmation)
            gate.complete(Unit)
        }
    }

    @Test
    fun retryRestoresStoredWorkoutAndTargetBeforePreparation() {
        val store = Store().apply { overviewFailure = true }
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val model = RunViewModel(recorder, store, Account())
        store.overviewFailure = false
        store.prefs = Preferences(target = 420, miles = false)
        store.overviewSelected = PlanInfo("saved", "Saved tempo", sections = 4)
        model.dispatch(Action.RetryLocalLoad)
        assertTrue(model.state.value.localContentReady)
        assertEquals("Saved tempo", model.state.value.selected?.title)
        assertEquals(420, model.state.value.preferences.target)
        assertEquals("", model.state.value.message)
        model.dispatch(Action.Prepare)
        assertEquals(listOf("prepare"), recorder.calls)
        assertEquals(420, recorder.lastTarget)
    }

    class Recorder : RecordingController {
        override val state = MutableStateFlow(RecordingSnapshot(id = "active", gps = "GPS good"))
        var reviewed: String? = null
        var lastTarget: Int? = null

        override fun startReviewed(target: Int, revision: String) {
            reviewed = revision
            start(false, target)
        }

        var releaseFailure = false
        var cancelGate: CompletableDeferred<Unit>? = null
        val calls = mutableListOf<String>()

        override fun start(prepare: Boolean, target: Int) {
            lastTarget = target
            calls.add(if (prepare) "prepare" else "start")
        }

        override fun command(action: String) {
            calls.add(action)
        }

        override fun cancelPreparation() {
            calls.add("cancelPreparation")
        }

        override suspend fun awaitPreparationCancelled() {
            cancelGate?.await()
            cancelPreparation()
        }

        override suspend fun releaseInterrupted() {
            calls.add("releaseInterrupted")
            if (releaseFailure) error("Watch sensors did not respond. Try again.")
        }
    }

    class Store : WorkoutRepository {
        var detailFailure = false
        var detailIgnoresCancellation = false
        var routeGate: CompletableDeferred<Unit>? = null

        override suspend fun route(id: String): RoutePreview {
            if (detailIgnoresCancellation) withContext(NonCancellable) { routeGate?.await() }
            else routeGate?.await()
            check(!detailFailure) { "Saved detail unavailable. Try again." }
            return RoutePreview(listOf(RoutePoint(.5f, .5f)), 1)
        }

        var reviewGate: CompletableDeferred<Unit>? = null

        override suspend fun review(id: String): RunReview {
            if (detailIgnoresCancellation) withContext(NonCancellable) { reviewGate?.await() }
            else reviewGate?.await()
            check(!detailFailure) { "Saved detail unavailable. Try again." }
            return RunReview(listOf(RunSplit("Fast", 1000.0, 300000, 3.0, 4.0)))
        }

        var readinessGate: CompletableDeferred<Unit>? = null
        var ready = PlanReadiness()

        override suspend fun readiness(): PlanReadiness {
            readinessGate?.await()
            return ready
        }

        var previewGate: CompletableDeferred<Unit>? = null

        override suspend fun previewPlan(id: String?): WorkoutPreview {
            previewGate?.await()
            return WorkoutPreview(
                id,
                "Tempo",
                listOf(PreviewStage("Run", 1000.0, 0.0, 3.0, 4.0)),
                "revision",
            )
        }

        override suspend fun selectPreview(preview: WorkoutPreview) {
            selected = preview.id
        }

        var resumeGate: CompletableDeferred<Unit>? = null

        override suspend fun resumeUploads() {
            resumeGate?.await()
        }

        val upload = MutableStateFlow(UploadStatus())
        var uploadCalls = 0
        var uploadChecks = 0

        override fun uploadStatus(id: String) = upload

        override suspend fun uploadRun(id: String) {
            uploadCalls++
            upload.value = UploadStatus("Queued for Runna", canSend = false, canCheck = true)
        }

        override suspend fun checkUpload(id: String) {
            uploadChecks++
        }

        var phoneGate: CompletableDeferred<Unit>? = null
        var phoneCalls = 0
        var phoneCancelled = false

        override suspend fun sendToPhone(id: String): String {
            phoneCalls++
            try {
                phoneGate?.await()
            } catch (e: CancellationException) {
                phoneCancelled = true
                throw e
            }
            return "Queued for phone"
        }

        override suspend fun phoneBackupStatus(id: String) = "Not sent to phone"

        var writeGate: CompletableDeferred<Unit>? = null
        var planGate: CompletableDeferred<Unit>? = null
        var planOnline = false
        var downloadedAt: Long? = null
        var planCalls = 0
        var planCancelled = false
        var planFailure = false

        override suspend fun catalog() = PlanCatalog(plans(), downloadedAt, planOnline)

        override suspend fun refreshPlans(): PlanCatalog {
            planCalls++
            try {
                planGate?.await()
            } catch (e: CancellationException) {
                planCancelled = true
                throw e
            }
            check(!planFailure) { "Network unavailable" }
            downloadedAt = System.currentTimeMillis()
            return catalog()
        }

        var recoverable = false
        var recovered = false
        var historyGate: CompletableDeferred<Unit>? = null
        var historyFailure = false
        var historyPrefix = "run-"
        var historyIgnoresCancellation = false
        var runGate: CompletableDeferred<Unit>? = null
        var pages = mutableListOf<Int>()
        var paged = false
        var unreadable = false
        var deleted: String? = null
        var selected: String? = null
        var prefs = Preferences()

        var overviewGate: CompletableDeferred<Unit>? = null
        var overviewFailure = false
        var overviewSelected: PlanInfo? = null

        override suspend fun overview(): Overview {
            overviewGate?.await()
            check(!overviewFailure) { "Local storage unavailable" }
            return Overview(prefs, overviewSelected)
        }

        override suspend fun plans() = listOf(PlanInfo("offline", "Tempo", sections = 3))

        override suspend fun selectPlan(id: String?) {
            selected = id
        }

        override suspend fun history() =
            if (unreadable)
                listOf(SavedRun("saved", "Unreadable recording", 0, 0.0, 0, 0.0, readable = false))
            else listOf(run("saved"))

        override suspend fun run(id: String): SavedRun {
            runGate?.await()
            check(!unreadable)
            return SavedRun(id, "Run", 1000, 100.0, 10000, 10.0, recoveryAvailable = recoverable)
        }

        override suspend fun recover(id: String): SavedRun {
            recovered = true
            recoverable = false
            return run(id)
        }

        override suspend fun historyPage(offset: Int, limit: Int): List<SavedRun> {
            val prefix = historyPrefix
            if (historyIgnoresCancellation) withContext(NonCancellable) { historyGate?.await() }
            else historyGate?.await()
            if (paged) pages.add(offset)
            check(!historyFailure) { "Saved runs unavailable. Try again." }
            if (!paged) return history()
            return (offset until minOf(offset + limit, 75)).map { run("$prefix$it") }
        }

        override suspend fun delete(id: String) {
            deleted = id
        }

        override suspend fun preferences(value: Preferences) {
            writeGate?.await()
            prefs = value
        }
    }

    class Account : ConnectionRepository {
        var gate: CompletableDeferred<Unit>? = null
        var cancelled = false
        var calls = 0

        override suspend fun status() = "Offline"

        override suspend fun connect(): String {
            calls++
            try {
                gate?.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
            error("Offline")
        }

        override suspend fun check() = connect()

        override suspend fun signOut() = "Signed out"
    }

    @Test
    fun savedDetailFailurePreservesSummaryAndCanRetry() {
        for (action in listOf(Action.ReviewRoute, Action.ReviewRun)) {
            val recorder = Recorder().apply { state.value = RecordingSnapshot() }
            val store = Store()
            val vm = RunViewModel(recorder, store, Account())
            vm.dispatch(Action.OpenRun("saved"))
            val summary = vm.state.value.summary
            val gate = CompletableDeferred<Unit>()
            store.routeGate = gate
            store.reviewGate = gate
            store.detailFailure = true
            vm.dispatch(action)
            assertTrue(vm.state.value.working)
            assertEquals(Screen.SUMMARY, vm.state.value.screen)
            assertEquals(summary, vm.state.value.summary)
            gate.complete(Unit)
            assertFalse(vm.state.value.working)
            assertEquals(Screen.SUMMARY, vm.state.value.screen)
            assertEquals(summary, vm.state.value.summary)
            assertEquals("Saved detail unavailable. Try again.", vm.state.value.message)
            store.detailFailure = false
            vm.dispatch(action)
            assertEquals(
                if (action == Action.ReviewRoute) Screen.ROUTE else Screen.REVIEW,
                vm.state.value.screen,
            )
            assertEquals("", vm.state.value.message)
            assertFalse(vm.state.value.working)
        }
    }

    @Test
    fun cancelledDetailFailureCannotShowAnErrorOnTheNewScreen() {
        for (action in listOf(Action.ReviewRoute, Action.ReviewRun)) {
            for (startRecording in listOf(false, true)) {
                val recorder = Recorder().apply { state.value = RecordingSnapshot() }
                val store = Store()
                val vm = RunViewModel(recorder, store, Account())
                vm.dispatch(Action.OpenRun("saved"))
                val gate = CompletableDeferred<Unit>()
                store.routeGate = gate
                store.reviewGate = gate
                store.detailFailure = true
                store.detailIgnoresCancellation = true
                vm.dispatch(action)
                if (startRecording) recorder.state.value = RecordingSnapshot(id = "active")
                else vm.dispatch(Action.Back)
                val expected = if (startRecording) Screen.RUNNING else Screen.READY
                assertEquals(expected, vm.state.value.screen)
                gate.complete(Unit)
                assertEquals(expected, vm.state.value.screen)
                assertEquals(
                    "A cancelled read must not publish an error",
                    "",
                    vm.state.value.message,
                )
                assertFalse(vm.state.value.working)
            }
        }
    }

    @Test
    fun routeReviewReturnsToSummaryAndRejectsLateResults() {
        val recorder = Recorder()
        recorder.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(recorder, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.ReviewRoute)
        assertEquals(Screen.ROUTE, vm.state.value.screen)
        assertEquals(1, vm.state.value.route!!.recordedPoints)
        vm.dispatch(Action.Back)
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
        store.routeGate = CompletableDeferred()
        vm.dispatch(Action.ReviewRoute)
        recorder.state.value = RecordingSnapshot(id = "active")
        store.routeGate!!.complete(Unit)
        assertEquals("Late route cannot hide recording", Screen.RUNNING, vm.state.value.screen)
    }

    @Test
    fun splitReviewReturnsToSummaryAndLateResultsCannotReplaceRecording() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.ReviewRun)
        assertEquals(Screen.REVIEW, vm.state.value.screen)
        assertEquals("Fast", vm.state.value.review!!.splits.single().title)
        vm.dispatch(Action.Back)
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
        store.reviewGate = CompletableDeferred()
        vm.dispatch(Action.ReviewRun)
        r.state.value = RecordingSnapshot(id = "active")
        store.reviewGate!!.complete(Unit)
        assertEquals(Screen.RUNNING, vm.state.value.screen)
    }

    @Test
    fun touchLockBlocksControlsButKeepsLiveMetricsAndClearsForAnotherRun() {
        val r = Recorder()
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.LockTouch)
        assertTrue(vm.state.value.touchLocked)
        for (action in
            listOf(
                Action.Pause,
                Action.Skip,
                Action.Discard,
                Action.Finish,
                Action.Confirm,
                Action.TogglePaceMute,
                Action.Back,
                Action.Navigate(Screen.SETTINGS),
            )) vm.dispatch(action)
        assertTrue(r.calls.isEmpty())
        assertNull(vm.state.value.confirmation)
        assertEquals(Screen.RUNNING, vm.state.value.screen)
        r.state.value = r.state.value.copy(distance = 1234.0, heart = 155.0)
        assertEquals(1234.0, vm.state.value.live.distance, 0.0)
        assertTrue(vm.state.value.touchLocked)
        vm.dispatch(Action.UnlockTouch)
        vm.dispatch(Action.Pause)
        assertEquals(listOf("pause"), r.calls)
        vm.dispatch(Action.LockTouch)
        r.state.value = RecordingSnapshot(id = "next")
        assertFalse(vm.state.value.touchLocked)
    }

    @Test
    fun lockRequiresAnActiveRunAndDoesNotSilentlyDismissAnExistingConfirmation() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.LockTouch)
        assertFalse(vm.state.value.touchLocked)
        r.state.value = RecordingSnapshot(id = "active", paused = true)
        vm.dispatch(Action.Finish)
        vm.dispatch(Action.LockTouch)
        assertFalse(vm.state.value.touchLocked)
        assertNotNull(vm.state.value.confirmation)
        vm.dispatch(Action.Cancel)
        vm.dispatch(Action.LockTouch)
        assertTrue(vm.state.value.touchLocked)
        r.state.value = RecordingSnapshot()
        assertFalse(vm.state.value.touchLocked)
    }

    class Preflight : ReadinessController {
        var calls = 0
        var stopped = false
        var cleanup = CompletableDeferred<Unit>()
        var entered = CompletableDeferred<Unit>()

        var inspectionGate: CompletableDeferred<Unit>? = null
        var inspectionFailure = false
        var inspectionIgnoresCancellation = false

        override suspend fun inspect(): List<ReadinessCheck> {
            if (inspectionIgnoresCancellation)
                withContext(NonCancellable) { inspectionGate?.await() }
            else inspectionGate?.await()
            check(!inspectionFailure) { "Checks unavailable. Try again." }
            return listOf(ReadinessCheck("Heart rate", "Optional"))
        }

        override suspend fun testCue(): List<ReadinessCheck> {
            calls++
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    cleanup.await()
                    stopped = true
                }
            }
        }
    }

    @Test
    fun backCancelsPendingInitialReadinessAndAllowsRetry() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val preflight = Preflight().apply { inspectionGate = CompletableDeferred() }
        val vm = RunViewModel(recorder, Store(), Account(), preflight)
        vm.dispatch(Action.Navigate(Screen.READINESS))
        assertTrue(vm.state.value.working)
        vm.dispatch(Action.Back)
        assertEquals(Screen.READY, vm.state.value.screen)
        assertFalse(vm.state.value.working)
        assertTrue(vm.state.value.readinessChecks.isEmpty())
        assertTrue(recorder.calls.isEmpty())
        preflight.inspectionGate!!.complete(Unit)
        assertEquals(Screen.READY, vm.state.value.screen)
        vm.dispatch(Action.Navigate(Screen.READINESS))
        assertEquals(Screen.READINESS, vm.state.value.screen)
        assertEquals(1, vm.state.value.readinessChecks.size)
    }

    @Test
    fun initialReadinessFailureReleasesBusyAndRetryPublishesCompleteChecks() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val store = Store().apply { ready = PlanReadiness("Saved tempo", "saved-revision") }
        val preflight = Preflight().apply { inspectionGate = CompletableDeferred() }
        val vm = RunViewModel(recorder, store, Account(), preflight)
        vm.dispatch(Action.Navigate(Screen.READINESS))
        assertEquals(Screen.READY, vm.state.value.screen)
        assertTrue(vm.state.value.working)
        assertNull(vm.state.value.planReadiness)
        assertTrue(vm.state.value.readinessChecks.isEmpty())
        preflight.inspectionFailure = true
        preflight.inspectionGate!!.complete(Unit)
        assertEquals(Screen.READY, vm.state.value.screen)
        assertFalse(vm.state.value.working)
        assertEquals("Checks unavailable. Try again.", vm.state.value.message)
        assertNull(vm.state.value.planReadiness)
        assertTrue(recorder.calls.isEmpty())
        preflight.inspectionFailure = false
        vm.dispatch(Action.Navigate(Screen.READINESS))
        assertEquals(Screen.READINESS, vm.state.value.screen)
        assertEquals("saved-revision", vm.state.value.planReadiness!!.revision)
        assertEquals(
            listOf(ReadinessCheck("Heart rate", "Optional")),
            vm.state.value.readinessChecks,
        )
        assertEquals("", vm.state.value.message)
        assertFalse(vm.state.value.working)
        assertTrue(recorder.calls.isEmpty())
    }

    @Test
    fun lateReadinessSuccessOrFailureCannotReplaceNavigationOrActiveRun() {
        for (failure in listOf(false, true)) {
            for (activeRun in listOf(false, true)) {
                val recorder = Recorder().apply { state.value = RecordingSnapshot() }
                val preflight =
                    Preflight().apply {
                        inspectionGate = CompletableDeferred()
                        inspectionIgnoresCancellation = true
                        inspectionFailure = failure
                    }
                val vm = RunViewModel(recorder, Store(), Account(), preflight)
                vm.dispatch(Action.Navigate(Screen.READINESS))
                assertTrue(vm.state.value.working)
                if (activeRun) recorder.state.value = RecordingSnapshot(id = "new-run")
                else vm.dispatch(Action.Navigate(Screen.SETTINGS))
                preflight.inspectionGate!!.complete(Unit)
                assertEquals(
                    if (activeRun) Screen.RUNNING else Screen.SETTINGS,
                    vm.state.value.screen,
                )
                assertEquals(if (activeRun) "new-run" else null, vm.state.value.live.id)
                assertNull(vm.state.value.planReadiness)
                assertTrue(vm.state.value.readinessChecks.isEmpty())
                assertEquals("", vm.state.value.message)
                assertFalse(vm.state.value.working)
                assertTrue(recorder.calls.isEmpty())
            }
        }
    }

    @Test
    fun cueFailureHasShortExplicitWarningAndReleasesControls() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val preflight =
            object : ReadinessController {
                override suspend fun inspect() = emptyList<ReadinessCheck>()

                override suspend fun testCue(): List<ReadinessCheck> =
                    error("Private platform detail")
            }
        val vm = RunViewModel(recorder, Store(), Account(), preflight)
        vm.dispatch(Action.Navigate(Screen.READINESS))
        assertEquals(Screen.READINESS, vm.state.value.screen)
        vm.dispatch(Action.TestCue)
        assertEquals(
            listOf(ReadinessCheck("Cue test", "Failed. Check sound and speech settings.", false)),
            vm.state.value.cueTestResults,
        )
        assertEquals("", vm.state.value.cueTestStatus)
        assertFalse(vm.state.value.cueTesting)
        assertEquals(Screen.READINESS, vm.state.value.screen)
        assertTrue(recorder.calls.isEmpty())
    }

    @Test
    fun cueRetryClearsOldResultsAndPreservesIndependentOutcomes() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<List<ReadinessCheck>>()
            var attempts = 0
            val recorder = Recorder().apply { state.value = RecordingSnapshot() }
            val preflight =
                object : ReadinessController {
                    override suspend fun inspect() = emptyList<ReadinessCheck>()

                    override suspend fun testCue(): List<ReadinessCheck> {
                        if (attempts++ == 0) error("Failure")
                        return gate.await()
                    }
                }
            val vm = RunViewModel(recorder, Store(), Account(), preflight)
            vm.dispatch(Action.Navigate(Screen.READINESS))
            assertEquals(Screen.READINESS, vm.state.value.screen)
            vm.dispatch(Action.TestCue)
            assertEquals(false, vm.state.value.cueTestResults.single().ready)
            vm.dispatch(Action.TestCue)
            assertTrue(vm.state.value.cueTesting)
            assertTrue(vm.state.value.cueTestResults.isEmpty())
            assertEquals("Testing cues...", vm.state.value.cueTestStatus)
            vm.dispatch(Action.TestCue)
            assertEquals(2, attempts)
            val results =
                listOf(
                    ReadinessCheck("Voice test", "Speech test timed out", false),
                    ReadinessCheck("Vibration", "Requested; check you felt it", true),
                )
            gate.complete(results)
            runCurrent()
            assertEquals(results, vm.state.value.cueTestResults)
            assertFalse(vm.state.value.cueTesting)
            assertEquals("", vm.state.value.cueTestStatus)
            assertTrue(recorder.calls.isEmpty())
            vm.dispatch(Action.Navigate(Screen.READINESS))
            assertEquals(Screen.READINESS, vm.state.value.screen)
            assertTrue(vm.state.value.cueTestResults.isEmpty())
        }

    @Test
    fun canceledCueRejectsNonCooperativeLateResults() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            val recorder = Recorder().apply { state.value = RecordingSnapshot() }
            val preflight =
                object : ReadinessController {
                    override suspend fun inspect() = emptyList<ReadinessCheck>()

                    override suspend fun testCue(): List<ReadinessCheck> {
                        withContext(NonCancellable) { gate.await() }
                        return listOf(ReadinessCheck("Voice test", "Late success", true))
                    }
                }
            val vm = RunViewModel(recorder, Store(), Account(), preflight)
            vm.dispatch(Action.Navigate(Screen.READINESS))
            assertEquals(Screen.READINESS, vm.state.value.screen)
            vm.dispatch(Action.TestCue)
            vm.dispatch(Action.Navigate(Screen.SETTINGS))
            gate.complete(Unit)
            runCurrent()
            assertEquals(Screen.SETTINGS, vm.state.value.screen)
            assertEquals("Cue test stopped", vm.state.value.cueTestStatus)
            assertTrue(vm.state.value.cueTestResults.isEmpty())
            assertFalse(vm.state.value.cueTesting)
            assertTrue(recorder.calls.isEmpty())
        }

    @Test
    fun readinessAndCueTestNeverStartAnExerciseAndStartWaitsForCleanup() =
        runTest(dispatcher) {
            val r = Recorder()
            r.state.value = RecordingSnapshot(gps = "GPS good")
            val store = Store()
            val preflight = Preflight()
            val vm = RunViewModel(r, store, Account(), preflight)
            vm.dispatch(Action.Navigate(Screen.READINESS))
            assertEquals(1, vm.state.value.readinessChecks.size)
            assertTrue(r.calls.isEmpty())
            vm.dispatch(Action.TestCue)
            vm.dispatch(Action.TestCue)
            assertEquals(1, preflight.calls)
            assertTrue(vm.state.value.cueTesting)
            assertTrue(r.calls.isEmpty())
            vm.dispatch(Action.Start)
            assertTrue(r.calls.isEmpty())
            preflight.cleanup.complete(Unit)
            runCurrent()
            assertTrue(preflight.stopped)
            assertEquals(listOf("start"), r.calls)
            assertFalse(vm.state.value.cueTesting)
        }

    @Test
    fun leavingReadinessCancelsCueAndRejectsLateStatus() =
        runTest(dispatcher) {
            val r = Recorder()
            r.state.value = RecordingSnapshot()
            val preflight = Preflight()
            val vm = RunViewModel(r, Store(), Account(), preflight)
            vm.dispatch(Action.Navigate(Screen.READINESS))
            vm.dispatch(Action.TestCue)
            vm.dispatch(Action.Navigate(Screen.SETTINGS))
            preflight.cleanup.complete(Unit)
            runCurrent()
            assertTrue(preflight.stopped)
            assertEquals(Screen.SETTINGS, vm.state.value.screen)
            assertFalse(vm.state.value.cueTesting)
            assertTrue(r.calls.isEmpty())
            vm.dispatch(Action.TestCue)
            assertEquals(1, preflight.calls)
        }

    @Test
    fun startCombinesWarningsAndRetainsTheReviewedRevision() {
        val r = Recorder()
        r.state.value = RecordingSnapshot(gps = "GPS weak")
        val store = Store()
        store.ready = PlanReadiness("Tempo", "saved-revision", "Workout changed")
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Start)
        assertTrue(r.calls.isEmpty())
        assertTrue(vm.state.value.confirmation!!.message.contains("Workout changed"))
        assertTrue(vm.state.value.confirmation!!.message.contains("GPS weak"))
        store.ready = PlanReadiness("Other", "new-revision")
        vm.dispatch(Action.Confirm)
        assertEquals("saved-revision", r.reviewed)
        assertEquals(listOf("start"), r.calls)
    }

    @Test
    fun pendingReadinessCannotStartAfterNavigationOrAnotherRecording() {
        val r = Recorder()
        r.state.value = RecordingSnapshot(gps = "GPS good")
        val store = Store()
        store.readinessGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Start)
        vm.dispatch(Action.Navigate(Screen.SETTINGS))
        store.readinessGate!!.complete(Unit)
        assertTrue(r.calls.isEmpty())
        assertEquals(Screen.SETTINGS, vm.state.value.screen)
        store.readinessGate = CompletableDeferred()
        vm.dispatch(Action.Start)
        r.state.value = RecordingSnapshot(id = "active")
        store.readinessGate!!.complete(Unit)
        assertTrue(r.calls.isEmpty())
        assertEquals(Screen.RUNNING, vm.state.value.screen)
    }

    @Test
    fun cueEditsSerializeAndTemporaryMuteUsesRecorderCommand() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.writeGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.ToggleCue(CueFlag.PACE_VOICE))
        vm.dispatch(Action.ToggleCue(CueFlag.SECTION_VIBRATION))
        store.writeGate!!.complete(Unit)
        assertFalse(store.prefs.cues.paceVoice)
        assertFalse(store.prefs.cues.sectionVibration)
        assertTrue(store.prefs.cues.sectionVoice)
        assertTrue(store.prefs.voice)
        r.state.value = RecordingSnapshot(id = "active")
        vm.dispatch(Action.TogglePaceMute)
        assertEquals(listOf("pace_mute"), r.calls)
        assertFalse(vm.state.value.live.paceMuted)
        r.state.value = r.state.value.copy(paceMuted = true)
        assertTrue(vm.state.value.live.paceMuted)
    }

    @Test
    fun latePreviewCannotReplaceAnActiveRunScreen() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.previewGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.PreviewPlan("offline"))
        r.state.value = RecordingSnapshot(id = "active")
        store.previewGate!!.complete(Unit)
        assertEquals(Screen.RUNNING, vm.state.value.screen)
        assertNull(vm.state.value.preview)
        assertNull(store.selected)
    }

    @Test
    fun browsingPreviewNeverSelectsOrPreparesBeforeExplicitUse() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.PreviewPlan("offline"))
        assertEquals(Screen.PREVIEW, vm.state.value.screen)
        assertNull(store.selected)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.Back)
        assertEquals(Screen.PLANS, vm.state.value.screen)
        assertNull(store.selected)
        vm.dispatch(Action.PreviewPlan("offline"))
        vm.dispatch(Action.UsePreview)
        assertEquals("offline", store.selected)
        assertEquals(Screen.READY, vm.state.value.screen)
        assertEquals(listOf("cancelPreparation", "prepare"), r.calls)
        r.state.value = RecordingSnapshot(id = "active")
        vm.dispatch(Action.PreviewPlan("other"))
        assertEquals(Screen.RUNNING, vm.state.value.screen)
    }

    @Test
    fun repairingBackgroundQueueDoesNotBlockStartingARun() {
        val r = Recorder()
        r.state.value = RecordingSnapshot(gps = "GPS good")
        val store = Store()
        store.resumeGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        assertFalse(vm.state.value.working)
        vm.dispatch(Action.Start)
        assertEquals(listOf("start"), r.calls)
        store.resumeGate!!.complete(Unit)
    }

    @Test
    fun uploadNeedsConfirmationAndReceiptUpdatesWithoutSendingAgain() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.UploadRun)
        assertEquals(0, store.uploadCalls)
        vm.dispatch(Action.Cancel)
        assertEquals(0, store.uploadCalls)
        vm.dispatch(Action.UploadRun)
        vm.dispatch(Action.Confirm)
        assertEquals(1, store.uploadCalls)
        assertEquals("Queued for Runna", vm.state.value.uploadStatus.message)
        vm.dispatch(Action.UploadRun)
        assertNull(vm.state.value.confirmation)
        store.upload.value = UploadStatus("Received by Runna", canSend = false)
        assertEquals("Received by Runna", vm.state.value.uploadStatus.message)
        assertEquals(1, store.uploadCalls)
        vm.dispatch(Action.Navigate(Screen.READY))
        store.upload.value = UploadStatus("Late receipt", canSend = false)
        assertNotEquals("Late receipt", vm.state.value.uploadStatus.message)
    }

    @Test
    fun interruptedAndActiveRunsCannotQueueUploads() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.recoverable = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.UploadRun)
        assertNull(vm.state.value.confirmation)
        store.recoverable = false
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.UploadRun)
        r.state.value = RecordingSnapshot(id = "new-run")
        vm.dispatch(Action.Confirm)
        assertEquals(0, store.uploadCalls)
    }

    @Test
    fun phoneTransferCoalescesAndNavigationDoesNotWaitForIt() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        store.phoneGate = CompletableDeferred()
        vm.dispatch(Action.SendToPhone)
        vm.dispatch(Action.SendToPhone)
        assertEquals(1, store.phoneCalls)
        assertTrue(vm.state.value.phoneWorking)
        vm.dispatch(Action.Navigate(Screen.READY))
        assertEquals(Screen.READY, vm.state.value.screen)
        assertTrue(store.phoneCancelled)
        assertFalse(vm.state.value.phoneWorking)
        store.phoneGate!!.complete(Unit)
        assertEquals("", vm.state.value.phoneStatus)
    }

    @Test
    fun interruptedRunCannotBeSentAndQueuedIsNotReceived() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.recoverable = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.SendToPhone)
        assertEquals(0, store.phoneCalls)
        store.recoverable = false
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.SendToPhone)
        assertEquals("Queued for phone", vm.state.value.phoneStatus)
        assertNull(store.deleted)
    }

    @Test
    fun serviceStateDrivesScreenAndPauseIsACommand() {
        val r = Recorder()
        val vm = RunViewModel(r, Store(), Account())
        assertEquals(Screen.RUNNING, vm.state.value.screen)
        vm.dispatch(Action.Pause)
        assertEquals(listOf("pause"), r.calls)
        assertEquals(Screen.RUNNING, vm.state.value.screen)
        r.state.value = r.state.value.copy(paused = true)
        assertEquals(Screen.PAUSED, vm.state.value.screen)
    }

    @Test
    fun localSaveRequiresFailureConsentAndTheSameIdleRecording() {
        val r = Recorder()
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.SaveLocally)
        assertNull(vm.state.value.confirmation)
        r.state.value = r.state.value.copy(failedCommand = "pause")
        vm.dispatch(Action.SaveLocally)
        assertEquals(Commit.SAVE_LOCAL, vm.state.value.confirmation!!.commit)
        assertTrue(vm.state.value.confirmation!!.message.contains("may still be running"))
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.Cancel)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.SaveLocally)
        r.state.value = r.state.value.copy(id = "different")
        vm.dispatch(Action.Confirm)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.SaveLocally)
        r.state.value = r.state.value.copy(busy = true)
        vm.dispatch(Action.Confirm)
        assertTrue(r.calls.isEmpty())
        r.state.value = r.state.value.copy(busy = false)
        vm.dispatch(Action.SaveLocally)
        r.state.value = r.state.value.copy(failedCommand = null)
        vm.dispatch(Action.Confirm)
        assertTrue(r.calls.isEmpty())
        r.state.value = r.state.value.copy(failedCommand = "pause")
        vm.dispatch(Action.SaveLocally)
        vm.dispatch(Action.Confirm)
        assertEquals(listOf("save_local"), r.calls)
        assertEquals(Screen.RUNNING, vm.state.value.screen)
        r.state.value = RecordingSnapshot(savedId = "saved")
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
    }

    @Test
    fun recordingRetryOnlyResendsAnIdleFailedCommand() {
        val r = Recorder()
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.RetryRecording)
        assertTrue(r.calls.isEmpty())
        r.state.value = r.state.value.copy(failedCommand = "pause", busy = true)
        vm.dispatch(Action.RetryRecording)
        assertTrue(r.calls.isEmpty())
        r.state.value = r.state.value.copy(busy = false)
        vm.dispatch(Action.RetryRecording)
        assertEquals(listOf("pause"), r.calls)
        r.state.value = r.state.value.copy(failedCommand = "invalid")
        vm.dispatch(Action.RetryRecording)
        assertEquals(listOf("pause"), r.calls)
    }

    @Test
    fun failedLocalWriteRetryDoesNotResendSensorCommand() {
        val r = Recorder()
        r.state.value =
            r.state.value.copy(
                paused = true,
                ended = true,
                failedCommand = "save_local",
                storageFailed = true,
            )
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.RetryRecording)
        assertEquals(listOf("save_local"), r.calls)
    }

    @Test
    fun finishRequiresConfirmationAndDurableSaveReceipt() {
        val r = Recorder()
        r.state.value = r.state.value.copy(paused = true)
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.Finish)
        assertNotNull(vm.state.value.confirmation)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.Cancel)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.Finish)
        vm.dispatch(Action.Confirm)
        assertEquals(listOf("finish"), r.calls)
        assertEquals(Screen.PAUSED, vm.state.value.screen)
        r.state.value = RecordingSnapshot(savedId = "saved", status = "Saved on watch")
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
        assertEquals("saved", vm.state.value.summary!!.id)
    }

    @Test
    fun recordingConsentCannotControlAReplacementOrBusyRun() {
        for (action in listOf(Action.Finish, Action.Discard, Action.Skip)) {
            for (replaced in listOf(false, true)) {
                val recorder = Recorder()
                recorder.state.value =
                    recorder.state.value.copy(paused = action != Action.Skip, hasStep = true)
                val model = RunViewModel(recorder, Store(), Account())
                model.dispatch(action)
                assertNotNull(model.state.value.confirmation)
                recorder.state.value =
                    recorder.state.value.copy(
                        id = if (replaced) "replacement" else "active",
                        busy = !replaced,
                    )
                model.dispatch(Action.Confirm)
                assertTrue("Old or busy consent must not send $action", recorder.calls.isEmpty())
                assertNull(model.state.value.confirmation)
            }
        }
    }

    @Test
    fun recordingConsentCancelAndDuplicateConfirmSendNoExtraCommands() {
        for ((action, command) in
            listOf(Action.Finish to "finish", Action.Discard to "discard", Action.Skip to "lap")) {
            val recorder = Recorder()
            recorder.state.value =
                recorder.state.value.copy(paused = action != Action.Skip, hasStep = true)
            val model = RunViewModel(recorder, Store(), Account())
            model.dispatch(action)
            model.dispatch(Action.Cancel)
            model.dispatch(Action.Confirm)
            assertTrue(recorder.calls.isEmpty())
            model.dispatch(action)
            model.dispatch(Action.Confirm)
            model.dispatch(Action.Confirm)
            assertEquals(listOf(command), recorder.calls)
        }
    }

    @Test
    fun browsingHistoryNeverDeletesAndCancelIsSafe() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
        assertNull(store.deleted)
        vm.dispatch(Action.Delete)
        vm.dispatch(Action.Cancel)
        assertNull(store.deleted)
        vm.dispatch(Action.Delete)
        vm.dispatch(Action.Confirm)
        assertEquals("saved", store.deleted)
    }

    @Test
    fun downloadedPlanDoesNotUseAuthentication() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val account = Account()
        val vm = RunViewModel(r, store, account)
        vm.dispatch(Action.SelectPlan("offline"))
        assertEquals("offline", store.selected)
        assertEquals(0, account.calls)
        assertTrue(r.calls.contains("prepare"))
    }

    @Test
    fun badGpsRequiresExplicitStartAndZonesRejectBadInput() {
        val r = Recorder()
        r.state.value = RecordingSnapshot(gps = "GPS weak")
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Start)
        assertTrue(r.calls.isEmpty())
        vm.dispatch(Action.Confirm)
        assertEquals(listOf("start"), r.calls)
        vm.dispatch(Action.Zones("160,120,140,180"))
        vm.dispatch(Action.SaveZones)
        assertTrue(store.prefs.zones.isEmpty())
        assertTrue(vm.state.value.message.isNotBlank())
    }

    @Test
    fun failedSaveNeverClaimsSuccessOrDropsPausedRecording() {
        val r = Recorder()
        r.state.value = r.state.value.copy(paused = true)
        val vm = RunViewModel(r, Store(), Account())
        vm.dispatch(Action.Finish)
        vm.dispatch(Action.Confirm)
        r.state.value = r.state.value.copy(status = "Save failed; recording retained")
        assertEquals(Screen.PAUSED, vm.state.value.screen)
        assertEquals("active", vm.state.value.live.id)
        assertNull(vm.state.value.summary)
    }

    @Test
    fun recreatedPresentationAttachesToExistingRecordingWithoutStartingAnother() {
        val r = Recorder()
        val store = Store()
        val account = Account()
        RunViewModel(r, store, account)
        val recreated = RunViewModel(r, store, account)
        assertEquals(Screen.RUNNING, recreated.state.value.screen)
        assertEquals("active", recreated.state.value.live.id)
        assertTrue(r.calls.isEmpty())
    }

    @Test
    fun unreadableHistoryStillAllowsExplicitDeletion() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.unreadable = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Navigate(Screen.HISTORY))
        vm.dispatch(Action.OpenRun("saved"))
        assertEquals(Screen.SUMMARY, vm.state.value.screen)
        assertFalse(vm.state.value.summary!!.readable)
        assertNull(store.deleted)
        vm.dispatch(Action.Delete)
        vm.dispatch(Action.Confirm)
        assertEquals("saved", store.deleted)
    }

    @Test
    fun recoveryRequiresConfirmationAndReplacesTheSummaryOnlyAfterSave() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.recoverable = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.OpenRun("saved"))
        vm.dispatch(Action.Recover)
        assertFalse(store.recovered)
        vm.dispatch(Action.Cancel)
        assertFalse(store.recovered)
        vm.dispatch(Action.Recover)
        vm.dispatch(Action.Confirm)
        assertTrue(store.recovered)
        assertFalse(vm.state.value.summary!!.recoveryAvailable)
        assertEquals(listOf("releaseInterrupted"), r.calls)
    }

    @Test
    fun failedInterruptedCleanupKeepsRecoveryAvailableAndRetryCanSave() {
        val recorder =
            Recorder().apply {
                state.value = RecordingSnapshot()
                releaseFailure = true
            }
        val store = Store().apply { recoverable = true }
        val model = RunViewModel(recorder, store, Account())
        model.dispatch(Action.OpenRun("saved"))
        model.dispatch(Action.Recover)
        model.dispatch(Action.Confirm)
        assertFalse(store.recovered)
        assertTrue(model.state.value.summary!!.recoveryAvailable)
        assertEquals("saved", model.state.value.summary!!.id)
        assertEquals(Screen.SUMMARY, model.state.value.screen)
        assertFalse(model.state.value.working)
        assertEquals("Watch sensors did not respond. Try again.", model.state.value.message)
        recorder.releaseFailure = false
        model.dispatch(Action.Recover)
        model.dispatch(Action.Confirm)
        assertTrue(store.recovered)
        assertFalse(model.state.value.summary!!.recoveryAvailable)
        assertFalse(model.state.value.working)
        assertEquals(listOf("releaseInterrupted", "releaseInterrupted"), recorder.calls)
    }

    @Test
    fun lateHistoryLoadCannotReplaceAnActiveRecordingScreen() {
        for (paused in listOf(false, true)) {
            val recorder = Recorder().apply { state.value = RecordingSnapshot() }
            val gate = CompletableDeferred<Unit>()
            val store = Store().apply { historyGate = gate }
            val model = RunViewModel(recorder, store, Account())
            model.dispatch(Action.Navigate(Screen.HISTORY))
            assertTrue(model.state.value.working)
            recorder.state.value =
                RecordingSnapshot(id = "started-while-loading", distance = 12.0, paused = paused)
            val expected = if (paused) Screen.PAUSED else Screen.RUNNING
            assertEquals(expected, model.state.value.screen)
            gate.complete(Unit)
            assertEquals(expected, model.state.value.screen)
            assertEquals("started-while-loading", model.state.value.live.id)
            assertFalse(model.state.value.working)
        }
    }

    @Test
    fun failedInitialHistoryLoadStaysOnOriginAndCanRetry() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val store =
            Store().apply {
                paged = true
                historyFailure = true
            }
        val model = RunViewModel(recorder, store, Account())
        model.dispatch(Action.Navigate(Screen.HISTORY))
        assertEquals(Screen.READY, model.state.value.screen)
        assertEquals("Saved runs unavailable. Try again.", model.state.value.message)
        assertFalse(model.state.value.working)
        store.historyFailure = false
        model.dispatch(Action.Navigate(Screen.HISTORY))
        assertEquals(Screen.HISTORY, model.state.value.screen)
        assertEquals(50, model.state.value.runs.size)
        assertEquals("", model.state.value.message)
        assertEquals(listOf(0, 0), store.pages)
    }

    @Test
    fun failedNextHistoryPagePreservesRowsAndRetriesSameOffset() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val store = Store().apply { paged = true }
        val model = RunViewModel(recorder, store, Account())
        model.dispatch(Action.Navigate(Screen.HISTORY))
        val firstPage = model.state.value.runs
        store.historyFailure = true
        model.dispatch(Action.LoadMoreHistory)
        assertEquals(firstPage, model.state.value.runs)
        assertTrue(model.state.value.hasMoreRuns)
        assertEquals(Screen.HISTORY, model.state.value.screen)
        assertFalse(model.state.value.working)
        assertEquals("Saved runs unavailable. Try again.", model.state.value.message)
        store.historyFailure = false
        model.dispatch(Action.LoadMoreHistory)
        assertEquals((0 until 75).map { "run-$it" }, model.state.value.runs.map { it.id })
        assertFalse(model.state.value.hasMoreRuns)
        assertEquals("", model.state.value.message)
        assertEquals(listOf(0, 50, 50), store.pages)
    }

    @Test
    fun oldPageCannotAppendToARefreshedHistoryEvenIfReadIgnoresCancellation() {
        for (initial in listOf(false, true)) {
            val recorder = Recorder().apply { state.value = RecordingSnapshot() }
            val store = Store().apply { paged = true }
            val model = RunViewModel(recorder, store, Account())
            if (!initial) model.dispatch(Action.Navigate(Screen.HISTORY))
            val gate = CompletableDeferred<Unit>()
            store.historyGate = gate
            store.historyIgnoresCancellation = true
            model.dispatch(if (initial) Action.Navigate(Screen.HISTORY) else Action.LoadMoreHistory)
            model.dispatch(Action.Back)
            store.historyGate = null
            store.historyPrefix = "fresh-"
            model.dispatch(Action.Navigate(Screen.HISTORY))
            gate.complete(Unit)
            assertEquals(
                "initial=$initial",
                (0 until 50).map { "fresh-$it" },
                model.state.value.runs.map { it.id },
            )
            assertTrue(model.state.value.hasMoreRuns)
            assertFalse(model.state.value.working)
        }
    }

    @Test
    fun openingSavedRunCannotHideARecordingThatStartsWhileLoading() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        val store = Store()
        val model = RunViewModel(recorder, store, Account())
        model.dispatch(Action.Navigate(Screen.HISTORY))
        val gate = CompletableDeferred<Unit>()
        store.runGate = gate
        model.dispatch(Action.OpenRun("saved"))
        recorder.state.value = RecordingSnapshot(id = "new-live")
        gate.complete(Unit)
        assertEquals(Screen.RUNNING, model.state.value.screen)
        assertEquals("new-live", model.state.value.live.id)
        assertFalse(model.state.value.working)
    }

    @Test
    fun historyLoadsBoundedPagesOnDemand() {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.paged = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Navigate(Screen.HISTORY))
        assertEquals(50, vm.state.value.runs.size)
        assertTrue(vm.state.value.hasMoreRuns)
        assertEquals(listOf(0), store.pages)
        vm.dispatch(Action.LoadMoreHistory)
        assertEquals(75, vm.state.value.runs.size)
        assertFalse(vm.state.value.hasMoreRuns)
        assertEquals(listOf(0, 50), store.pages)
    }

    @Test
    fun settingsUpdatesWaitAndApplyToLatestCommittedPreferences() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        store.writeGate = CompletableDeferred()
        vm.dispatch(Action.ToggleVoice)
        vm.dispatch(Action.ToggleMiles)
        assertTrue(store.prefs.voice)
        assertTrue(store.prefs.miles)
        store.writeGate!!.complete(Unit)
        runCurrent()
        assertFalse(store.prefs.voice)
        assertFalse(store.prefs.miles)
    }

    @Test
    fun selectingWorkoutWaitsForPreparationCancellation() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        r.cancelGate = CompletableDeferred()
        val store = Store()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.SelectPlan("offline"))
        assertNull(store.selected)
        assertTrue(r.calls.isEmpty())
        r.cancelGate!!.complete(Unit)
        runCurrent()
        assertEquals("offline", store.selected)
        assertEquals(listOf("cancelPreparation", "prepare"), r.calls)
    }

    @Test
    fun accountFailureKeepsSavedStatusAndAllowsRetry() {
        val recorder = Recorder().apply { state.value = RecordingSnapshot() }
        var fail = true
        var attempts = 0
        val account =
            object : ConnectionRepository {
                override suspend fun status() = "Session saved. Check connection to verify."

                override suspend fun connect() = check()

                override suspend fun check(): String {
                    attempts++
                    if (fail) error("Synthetic account check failure")
                    return "Connected to Runna"
                }

                override suspend fun signOut(): String = error("Must not sign out")
            }
        val vm = RunViewModel(recorder, Store(), account)
        vm.dispatch(Action.Navigate(Screen.CONNECTION))
        vm.dispatch(Action.CheckConnection)
        assertEquals("Session saved. Check connection to verify.", vm.state.value.connection)
        assertFalse(vm.state.value.accountWorking)
        assertTrue("Failure feedback must be visible", vm.state.value.message.isNotBlank())
        fail = false
        vm.dispatch(Action.CheckConnection)
        assertEquals(2, attempts)
        assertEquals("Connected to Runna", vm.state.value.connection)
        assertEquals("", vm.state.value.message)
        assertFalse(vm.state.value.accountWorking)
        vm.dispatch(Action.Back)
        assertEquals(Screen.SETTINGS, vm.state.value.screen)
    }

    @Test
    fun backAndSettingsDoNotWaitForAccountNetwork() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        val account = Account()
        account.gate = CompletableDeferred()
        val vm = RunViewModel(r, store, account)
        vm.dispatch(Action.Navigate(Screen.CONNECTION))
        vm.dispatch(Action.CheckConnection)
        vm.dispatch(Action.Back)
        vm.dispatch(Action.ToggleVoice)
        assertEquals(Screen.SETTINGS, vm.state.value.screen)
        assertFalse(store.prefs.voice)
        assertTrue(account.cancelled)
        assertEquals("", vm.state.value.message)
    }

    @Test
    fun stalePlanRefreshDoesNotBlockNavigationOrLoseOfflinePlans() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.planOnline = true
        store.planGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Navigate(Screen.PLANS))
        assertEquals(1, store.planCalls)
        assertTrue(vm.state.value.plansRefreshing)
        assertFalse(vm.state.value.working)
        assertEquals("offline", vm.state.value.plans.single().id)
        vm.dispatch(Action.Back)
        assertEquals(Screen.READY, vm.state.value.screen)
        assertTrue(store.planCancelled)
        assertFalse(vm.state.value.plansRefreshing)
        assertEquals("", vm.state.value.message)
    }

    @Test
    fun freshCatalogNeedsNoAutomaticFetchAndManualRefreshIsCoalesced() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.planOnline = true
        store.downloadedAt = System.currentTimeMillis()
        store.planGate = CompletableDeferred()
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Navigate(Screen.PLANS))
        assertEquals(0, store.planCalls)
        vm.dispatch(Action.RefreshPlans)
        vm.dispatch(Action.RefreshPlans)
        assertEquals(1, store.planCalls)
        store.planGate!!.complete(Unit)
        runCurrent()
        assertFalse(vm.state.value.plansRefreshing)
        assertNotNull(vm.state.value.planFetchedAt)
    }

    @Test
    fun refreshFailureRetainsOfflineCatalog() = runTest {
        val r = Recorder()
        r.state.value = RecordingSnapshot()
        val store = Store()
        store.planOnline = true
        store.planFailure = true
        val vm = RunViewModel(r, store, Account())
        vm.dispatch(Action.Navigate(Screen.PLANS))
        assertEquals("offline", vm.state.value.plans.single().id)
        assertNull(vm.state.value.planFetchedAt)
        assertTrue(vm.state.value.message.contains("Downloaded workouts are still available"))
        assertFalse(vm.state.value.plansRefreshing)
    }

    @Test
    fun watchLinkIsCoalescedAndCancelledWhenRecordingStarts() {
        val recorder = Recorder()
        recorder.state.value = RecordingSnapshot()
        val account = Account()
        account.gate = CompletableDeferred()
        val vm = RunViewModel(recorder, Store(), account)
        vm.dispatch(Action.Navigate(Screen.CONNECTION))
        vm.dispatch(Action.Connect)
        vm.dispatch(Action.Connect)
        assertEquals(1, account.calls)
        recorder.state.value = RecordingSnapshot(id = "new-run")
        assertTrue(account.cancelled)
        assertFalse(vm.state.value.accountWorking)
        vm.dispatch(Action.Connect)
        assertEquals(1, account.calls)
    }
}
