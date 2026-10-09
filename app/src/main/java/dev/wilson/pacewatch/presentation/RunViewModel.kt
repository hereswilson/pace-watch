package dev.wilson.pacewatch.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Screen {
    READY,
    RUNNING,
    PAUSED,
    HISTORY,
    SUMMARY,
    SETTINGS,
    PLANS,
    CONNECTION,
    ZONES,
    TARGET,
    PREVIEW,
    CUES,
    READINESS,
    REVIEW,
    ROUTE,
}

enum class Commit {
    START,
    FINISH,
    SAVE_LOCAL,
    DISCARD,
    SKIP,
    DELETE,
    SIGN_OUT,
    RECOVER,
    UPLOAD,
}

data class Confirmation(
    val commit: Commit,
    val title: String,
    val message: String,
    val label: String,
    val id: String? = null,
    val revision: String? = null,
    val target: Int? = null,
)

data class UiState(
    val localContentReady: Boolean = false,
    val screen: Screen = Screen.READY,
    val live: RecordingSnapshot = RecordingSnapshot(),
    val preferences: Preferences = Preferences(),
    val selected: PlanInfo? = null,
    val plans: List<PlanInfo> = emptyList(),
    val runs: List<SavedRun> = emptyList(),
    val hasMoreRuns: Boolean = false,
    val summary: SavedRun? = null,
    val confirmation: Confirmation? = null,
    val message: String = "",
    val working: Boolean = false,
    val connection: String = "",
    val accountWorking: Boolean = false,
    val zonesDraft: String = "",
    val plansRefreshing: Boolean = false,
    val planFetchedAt: Long? = null,
    val canRefreshPlans: Boolean = false,
    val phoneWorking: Boolean = false,
    val phoneStatus: String = "",
    val uploadStatus: UploadStatus = UploadStatus(canSend = false),
    val uploadWorking: Boolean = false,
    val preview: WorkoutPreview? = null,
    val planReadiness: PlanReadiness? = null,
    val readinessChecks: List<ReadinessCheck> = emptyList(),
    val cueTesting: Boolean = false,
    val cueTestStatus: String = "",
    val cueTestResults: List<ReadinessCheck> = emptyList(),
    val touchLocked: Boolean = false,
    val review: RunReview? = null,
    val route: RoutePreview? = null,
)

sealed interface Action {
    data object SaveLocally : Action

    data object RetryRecording : Action

    data class Navigate(val screen: Screen) : Action

    data class ToggleCue(val flag: CueFlag) : Action

    data object CycleCueDistance : Action

    data object CycleCueTime : Action

    data object CyclePaceRepeat : Action

    data object TogglePaceMute : Action

    data class PreviewPlan(val id: String?) : Action

    data object ReviewRoute : Action

    data object ReviewRun : Action

    data object LockTouch : Action

    data object UnlockTouch : Action

    data object CycleAutoLap : Action

    data object TestCue : Action

    data object CancelCueTest : Action

    data object UsePreview : Action

    data class SelectPlan(val id: String?) : Action

    data class OpenRun(val id: String) : Action

    data class Zones(val value: String) : Action

    data class Target(val value: Int) : Action

    data class Notice(val value: String) : Action

    data object Recover : Action

    data object LoadMoreHistory : Action

    data object Start : Action

    data object Prepare : Action

    data object RetryLocalLoad : Action

    data object Pause : Action

    data object Resume : Action

    data object Finish : Action

    data object Discard : Action

    data object Skip : Action

    data object Delete : Action

    data object Confirm : Action

    data object Cancel : Action

    data object Back : Action

    data object ToggleMiles : Action

    data object ToggleVoice : Action

    data object ToggleCountdown : Action

    data object SaveZones : Action

    data object ClearZones : Action

    data object UploadRun : Action

    data object CheckUpload : Action

    data object SendToPhone : Action

    data object CheckPhoneReceipt : Action

    data object RefreshPlans : Action

    data object Connect : Action

    data object CheckConnection : Action

    data object SignOut : Action
}

class RunViewModel(
    private val recorder: RecordingController,
    private val repository: WorkoutRepository,
    private val account: ConnectionRepository,
    private val readiness: ReadinessController? = null,
) : ViewModel() {
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private val actions = Mutex()
    private var cueJob: Job? = null
    private var cueRevision = 0
    private var navigationJob: Job? = null
    private var accountJob: Job? = null
    private var accountRevision = 0
    private var resumeUploadJob: Job? = null
    private var uploadObserver: Job? = null
    private var uploadJob: Job? = null
    private var uploadRevision = 0
    private var phoneJob: Job? = null
    private var phoneRevision = 0
    private var planJob: Job? = null
    private var lastPlanAttempt = 0L
    private var planRevision = 0
    private var localJobs = 0
    private var handledSave: String? = null

    init {
        viewModelScope.launch {
            recorder.state.collect { live ->
                if (live.id != null) navigationJob?.cancel()
                if (live.id != null && cueJob != null) cancelCueTest()
                if (live.id != null && accountJob?.isActive == true) {
                    accountRevision++
                    accountJob?.cancel()
                    mutable.update { it.copy(accountWorking = false) }
                }
                if (live.id != null && planJob != null) cancelPlanRefresh()
                if (live.id != null && phoneJob != null) cancelPhoneWork()
                if (live.id != null && (uploadObserver != null || uploadJob != null))
                    cancelUploadView()
                val previous = mutable.value.live
                mutable.update {
                    it.copy(
                        live = live,
                        touchLocked = it.touchLocked && live.id != null && live.id == previous.id,
                        screen =
                            when {
                                live.id != null ->
                                    if (live.paused) Screen.PAUSED else Screen.RUNNING
                                previous.id != null -> Screen.READY
                                else -> it.screen
                            },
                    )
                }
                val savedId = live.savedId
                if (savedId != null && savedId != handledSave) {
                    handledSave = savedId
                    try {
                        val saved = repository.run(savedId)
                        mutable.update { it.copy(screen = Screen.SUMMARY, summary = saved) }
                        phoneWork(false)
                        observeUpload()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        notice("Saved on watch; open Saved runs to review")
                    }
                }
            }
        }
        work { refresh() }
        resumeUploads()
    }

    private suspend fun refresh() {
        val overview = repository.overview()
        mutable.update {
            it.copy(
                preferences = overview.preferences,
                selected = overview.selected,
                localContentReady = true,
            )
        }
    }

    private fun changeCues(change: (CueOptions) -> CueOptions) {
        work {
            val current = repository.overview().preferences
            repository.preferences(current.copy(cues = change(current.cues)))
            refresh()
        }
    }

    private fun notice(text: String) {
        mutable.update { it.copy(message = text) }
    }

    private fun work(serialize: Boolean = true, block: suspend () -> Unit): Job =
        viewModelScope.launch {
            suspend fun execute() {
                localJobs++
                mutable.update { it.copy(working = true, message = "") }
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    notice(e.message ?: "Could not complete action; recording retained")
                } finally {
                    localJobs--
                    mutable.update { it.copy(working = localJobs > 0) }
                }
            }
            if (serialize) actions.withLock { execute() } else execute()
        }

    private fun navigation(block: suspend () -> Unit) {
        navigationJob?.cancel()
        cancelCueTest()
        cancelPlanRefresh()
        cancelPhoneWork()
        cancelUploadView()
        accountRevision++
        accountJob?.cancel()
        mutable.update { it.copy(accountWorking = false) }
        navigationJob = work(false, block)
    }

    private fun cancelCueTest(): Job? {
        cueRevision++
        val previous = cueJob
        previous?.cancel()
        cueJob = null
        mutable.update {
            it.copy(
                cueTesting = false,
                cueTestStatus = if (it.cueTesting) "Cue test stopped" else it.cueTestStatus,
            )
        }
        return previous
    }

    private fun testCue() {
        if (
            mutable.value.live.id != null ||
                mutable.value.screen != Screen.READINESS ||
                mutable.value.working ||
                cueJob?.isActive == true
        )
            return
        val revision = ++cueRevision
        cueJob =
            viewModelScope.launch {
                mutable.update {
                    it.copy(
                        cueTesting = true,
                        cueTestStatus = "Testing cues...",
                        cueTestResults = emptyList(),
                    )
                }
                try {
                    val result =
                        readiness?.testCue()
                            ?: listOf(ReadinessCheck("Cue test", "Unavailable", false))
                    currentCoroutineContext().ensureActive()
                    if (revision == cueRevision)
                        mutable.update { it.copy(cueTestStatus = "", cueTestResults = result) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (revision == cueRevision)
                        mutable.update {
                            it.copy(
                                cueTestStatus = "",
                                cueTestResults =
                                    listOf(
                                        ReadinessCheck(
                                            "Cue test",
                                            "Failed. Check sound and speech settings.",
                                            false,
                                        )
                                    ),
                            )
                        }
                } finally {
                    if (revision == cueRevision) mutable.update { it.copy(cueTesting = false) }
                }
            }
    }

    private fun reviewStart() {
        val previous = cancelCueTest()
        navigation {
            previous?.join()
            val reviewed = repository.readiness()
            currentCoroutineContext().ensureActive()
            val latest = mutable.value
            if (latest.live.id != null || latest.live.busy) return@navigation
            mutable.update { it.copy(planReadiness = reviewed) }
            val warnings =
                listOf(
                        reviewed.warning,
                        if (latest.live.gps != "GPS good")
                            "${latest.live.gps}. Distance and pace may be missing until a fix is available."
                        else "",
                    )
                    .filter { it.isNotBlank() }
            if (warnings.isEmpty())
                recorder.startReviewed(latest.preferences.target, reviewed.revision)
            else
                mutable.update {
                    it.copy(
                        confirmation =
                            Confirmation(
                                Commit.START,
                                "Start this run?",
                                warnings.joinToString("\n\n"),
                                "Start",
                                revision = reviewed.revision,
                                target = latest.preferences.target,
                            )
                    )
                }
        }
    }

    private fun resumeUploads() {
        if (resumeUploadJob?.isActive == true) return
        resumeUploadJob =
            viewModelScope.launch {
                try {
                    repository.resumeUploads()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice("Could not resume uploads. Open a saved run to retry.")
                }
            }
    }

    private fun cancelUploadView() {
        uploadRevision++
        uploadObserver?.cancel()
        uploadObserver = null
        uploadJob?.cancel()
        uploadJob = null
        mutable.update {
            it.copy(uploadWorking = false, uploadStatus = UploadStatus(canSend = false))
        }
    }

    private fun observeUpload() {
        cancelUploadView()
        val saved = mutable.value.summary ?: return
        if (!saved.readable || saved.recoveryAvailable) return
        val revision = uploadRevision
        uploadObserver =
            viewModelScope.launch {
                try {
                    repository.uploadStatus(saved.id).collect { status ->
                        if (revision == uploadRevision)
                            mutable.update { it.copy(uploadStatus = status) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (revision == uploadRevision)
                        mutable.update {
                            it.copy(
                                uploadStatus =
                                    UploadStatus(
                                        "Could not read upload status",
                                        "Reopen this recording to try again.",
                                        false,
                                    )
                            )
                        }
                }
            }
    }

    private fun uploadWork(id: String, send: Boolean) {
        val value = mutable.value
        if (
            value.live.id != null ||
                value.screen != Screen.SUMMARY ||
                value.summary?.id != id ||
                value.summary.recoveryAvailable ||
                !value.summary.readable ||
                uploadJob?.isActive == true
        )
            return
        val revision = uploadRevision
        uploadJob =
            viewModelScope.launch {
                mutable.update { it.copy(uploadWorking = true, message = "") }
                try {
                    if (send) repository.uploadRun(id) else repository.checkUpload(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (revision == uploadRevision)
                        notice(
                            "Could not schedule upload. Check your Runna connection; the recording stays on watch."
                        )
                } finally {
                    if (revision == uploadRevision)
                        mutable.update { it.copy(uploadWorking = false) }
                }
            }
    }

    private fun cancelPhoneWork() {
        phoneRevision++
        phoneJob?.cancel()
        phoneJob = null
        mutable.update { it.copy(phoneWorking = false, phoneStatus = "") }
    }

    private fun phoneWork(send: Boolean) {
        val saved = mutable.value.summary ?: return
        if (
            mutable.value.live.id != null ||
                saved.recoveryAvailable ||
                !saved.readable ||
                phoneJob?.isActive == true
        )
            return
        val revision = ++phoneRevision
        phoneJob =
            viewModelScope.launch {
                mutable.update { it.copy(phoneWorking = true) }
                try {
                    val result =
                        if (send) repository.sendToPhone(saved.id)
                        else repository.phoneBackupStatus(saved.id)
                    currentCoroutineContext().ensureActive()
                    if (revision == phoneRevision) mutable.update { it.copy(phoneStatus = result) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (revision == phoneRevision)
                        mutable.update {
                            it.copy(
                                phoneStatus =
                                    "Could not ${if(send)"send backup" else "check receipt"}. Recording remains on watch; retry when paired."
                            )
                        }
                } finally {
                    if (revision == phoneRevision) mutable.update { it.copy(phoneWorking = false) }
                }
            }
    }

    private fun cancelPlanRefresh() {
        planRevision++
        planJob?.cancel()
        planJob = null
        mutable.update { it.copy(plansRefreshing = false) }
    }

    private fun setCatalog(catalog: PlanCatalog) {
        mutable.update {
            it.copy(
                plans = catalog.plans,
                planFetchedAt = catalog.fetchedAt,
                canRefreshPlans = catalog.canRefresh,
            )
        }
    }

    private fun refreshPlans() {
        if (mutable.value.live.id != null || planJob?.isActive == true) return
        val revision = ++planRevision
        lastPlanAttempt = System.currentTimeMillis()
        planJob =
            viewModelScope.launch {
                mutable.update { it.copy(plansRefreshing = true, message = "") }
                try {
                    val catalog = repository.refreshPlans()
                    currentCoroutineContext().ensureActive()
                    if (revision == planRevision) setCatalog(catalog)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (revision == planRevision)
                        notice(
                            "Could not refresh. Downloaded workouts are still available; check your Runna connection."
                        )
                } finally {
                    if (revision == planRevision)
                        mutable.update { it.copy(plansRefreshing = false) }
                }
            }
    }

    private fun accountWork(block: suspend () -> String) {
        accountJob?.cancel()
        val revision = ++accountRevision
        accountJob =
            viewModelScope.launch {
                mutable.update { it.copy(accountWorking = true, message = "") }
                try {
                    val result = block()
                    if (revision == accountRevision) mutable.update { it.copy(connection = result) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (revision == accountRevision) notice(e.message ?: "Connection failed")
                } finally {
                    if (revision == accountRevision)
                        mutable.update { it.copy(accountWorking = false) }
                }
            }
    }

    private fun ask(
        commit: Commit,
        title: String,
        message: String,
        label: String,
        id: String? = null,
    ) {
        mutable.update { it.copy(confirmation = Confirmation(commit, title, message, label, id)) }
    }

    private suspend fun navigate(screen: Screen) {
        if (mutable.value.live.id != null) return
        when (screen) {
            Screen.SUMMARY -> {
                phoneWork(false)
                observeUpload()
            }
            Screen.READINESS -> {
                val plan = repository.readiness()
                val checks = readiness?.inspect() ?: emptyList()
                currentCoroutineContext().ensureActive()
                if (mutable.value.live.id != null) return
                mutable.update {
                    it.copy(
                        planReadiness = plan,
                        readinessChecks = checks,
                        cueTestStatus = "",
                        cueTestResults = emptyList(),
                    )
                }
            }
            Screen.HISTORY -> {
                val runs = repository.historyPage(0, 50)
                currentCoroutineContext().ensureActive()
                mutable.update { it.copy(runs = runs, hasMoreRuns = runs.size == 50) }
            }
            Screen.PLANS -> {
                val catalog = repository.catalog()
                currentCoroutineContext().ensureActive()
                setCatalog(catalog)
            }
            Screen.CONNECTION -> {
                val status = account.status()
                currentCoroutineContext().ensureActive()
                mutable.update { it.copy(connection = status) }
            }
            Screen.ZONES ->
                mutable.update { it.copy(zonesDraft = it.preferences.zones.joinToString(",")) }
            else -> Unit
        }
        currentCoroutineContext().ensureActive()
        if (mutable.value.live.id != null) return
        mutable.update { it.copy(screen = screen, message = "") }
        if (screen == Screen.PLANS && mutable.value.canRefreshPlans) {
            val now = System.currentTimeMillis()
            val fetched = mutable.value.planFetchedAt ?: 0
            if (now - fetched >= 15 * 60 * 1000L && now - lastPlanAttempt >= 60 * 1000L)
                refreshPlans()
        }
    }

    fun dispatch(action: Action) {
        val value = mutable.value
        if (
            value.touchLocked &&
                action !in setOf(Action.UnlockTouch, Action.CancelCueTest) &&
                action !is Action.Notice
        )
            return
        when (action) {
            Action.ReviewRoute ->
                value.summary
                    ?.takeIf {
                        value.live.id == null &&
                            value.screen == Screen.SUMMARY &&
                            it.readable &&
                            !it.recoveryAvailable
                    }
                    ?.let { saved ->
                        navigation {
                            val route = repository.route(saved.id)
                            currentCoroutineContext().ensureActive()
                            if (mutable.value.live.id == null)
                                mutable.update { it.copy(route = route, screen = Screen.ROUTE) }
                        }
                    }
            Action.ReviewRun ->
                value.summary
                    ?.takeIf {
                        value.live.id == null &&
                            value.screen == Screen.SUMMARY &&
                            it.readable &&
                            !it.recoveryAvailable
                    }
                    ?.let { saved ->
                        navigation {
                            val review = repository.review(saved.id)
                            currentCoroutineContext().ensureActive()
                            if (mutable.value.live.id == null)
                                mutable.update { it.copy(review = review, screen = Screen.REVIEW) }
                        }
                    }
            Action.LockTouch ->
                if (value.live.id != null && !value.live.busy && value.confirmation == null)
                    mutable.update { it.copy(touchLocked = true) }
            Action.UnlockTouch -> mutable.update { it.copy(touchLocked = false) }
            Action.CycleAutoLap ->
                work {
                    val p = repository.overview().preferences
                    repository.preferences(
                        p.copy(
                            autoLap =
                                AutoLap.entries[(p.autoLap.ordinal + 1) % AutoLap.entries.size]
                        )
                    )
                    refresh()
                }
            Action.TestCue -> testCue()
            Action.CancelCueTest -> {
                navigationJob?.cancel()
                cancelCueTest()
            }
            Action.TogglePaceMute ->
                if (value.live.id != null && !value.live.busy) recorder.command("pace_mute")
            is Action.ToggleCue -> changeCues { it.toggle(action.flag) }
            Action.CycleCueDistance ->
                changeCues {
                    it.copy(
                        distance =
                            DistanceCue.entries[
                                    (it.distance.ordinal + 1) % DistanceCue.entries.size]
                    )
                }
            Action.CycleCueTime ->
                changeCues {
                    val values = listOf(0, 5, 10, 15)
                    it.copy(
                        timeMinutes = values[(values.indexOf(it.timeMinutes) + 1) % values.size]
                    )
                }
            Action.CyclePaceRepeat ->
                changeCues {
                    val values = listOf(30, 60, 120)
                    it.copy(
                        paceRepeatSeconds =
                            values[(values.indexOf(it.paceRepeatSeconds) + 1) % values.size]
                    )
                }

            is Action.PreviewPlan ->
                if (value.live.id == null)
                    navigation {
                        val preview = repository.previewPlan(action.id)
                        currentCoroutineContext().ensureActive()
                        if (mutable.value.live.id != null) return@navigation
                        mutable.update { it.copy(preview = preview, screen = Screen.PREVIEW) }
                    }
            Action.UsePreview ->
                value.preview
                    ?.takeIf {
                        value.live.id == null &&
                            value.screen == Screen.PREVIEW &&
                            it.id != null &&
                            it.stages.isNotEmpty() &&
                            it.reason.isBlank() &&
                            !value.working
                    }
                    ?.let { preview ->
                        work {
                            recorder.awaitPreparationCancelled()
                            check(mutable.value.live.id == null) {
                                "Finish the run before changing workouts"
                            }
                            repository.selectPreview(preview)
                            refresh()
                            mutable.update { it.copy(screen = Screen.READY) }
                            recorder.start(true, mutable.value.preferences.target)
                        }
                    }

            Action.UploadRun ->
                value.summary
                    ?.takeIf {
                        value.screen == Screen.SUMMARY &&
                            value.live.id == null &&
                            it.readable &&
                            !it.recoveryAvailable &&
                            value.uploadStatus.canSend &&
                            !value.uploadWorking
                    }
                    ?.let {
                        ask(
                            Commit.UPLOAD,
                            "Upload to Runna?",
                            "Send this recording to the Runna account linked on this watch. The original stays here. Strava sharing is off.",
                            "Upload",
                            it.id,
                        )
                    }
            Action.CheckUpload ->
                value.summary
                    ?.takeIf { value.uploadStatus.canCheck }
                    ?.let { uploadWork(it.id, false) }
            Action.SendToPhone -> if (value.screen == Screen.SUMMARY) phoneWork(true)
            Action.CheckPhoneReceipt -> if (value.screen == Screen.SUMMARY) phoneWork(false)
            Action.RefreshPlans -> if (value.screen == Screen.PLANS) refreshPlans()
            Action.Cancel -> mutable.update { it.copy(confirmation = null, message = "") }
            is Action.Notice -> notice(action.value)
            is Action.Zones -> mutable.update { it.copy(zonesDraft = action.value, message = "") }
            Action.RetryRecording ->
                if (value.live.id != null && !value.live.busy)
                    value.live.failedCommand
                        ?.takeIf {
                            it in setOf("pause", "resume", "finish", "discard", "save_local")
                        }
                        ?.let { recorder.command(it) }
            Action.SaveLocally ->
                if (value.live.id != null && !value.live.busy && value.live.failedCommand != null)
                    ask(
                        Commit.SAVE_LOCAL,
                        "Save available data?",
                        "Stop recording in Pace Watch and keep available data. Watch sensors may still be running. Restart the watch if they will not stop.",
                        "Save locally",
                        value.live.id,
                    )
            Action.Pause ->
                if (value.live.id != null && !value.live.paused) recorder.command("pause")
            Action.Resume ->
                if (value.live.id != null && value.live.paused) recorder.command("resume")
            Action.Start ->
                if (
                    value.localContentReady &&
                        value.live.id == null &&
                        !value.working &&
                        !value.live.busy
                )
                    reviewStart()
            Action.Prepare ->
                if (
                    value.localContentReady &&
                        value.live.id == null &&
                        !value.working &&
                        !value.live.busy
                )
                    recorder.start(true, value.preferences.target)
            Action.RetryLocalLoad ->
                if (!value.localContentReady && !value.working && value.live.id == null)
                    work { refresh() }
            Action.Finish ->
                if (value.live.id != null && value.live.paused)
                    ask(
                        Commit.FINISH,
                        "Finish this run?",
                        "Save your recording on this watch.",
                        "Save",
                        value.live.id,
                    )
            Action.Discard ->
                if (value.live.id != null && value.live.paused)
                    ask(
                        Commit.DISCARD,
                        "Discard this run?",
                        "Delete this recording from the watch. This cannot be undone.",
                        "Discard",
                        value.live.id,
                    )
            Action.Skip ->
                if (value.live.id != null && !value.live.paused) {
                    if (value.live.hasStep)
                        ask(
                            Commit.SKIP,
                            "Skip this section?",
                            "Keep recorded data and move to the next section.",
                            "Skip",
                            value.live.id,
                        )
                    else recorder.command("lap")
                }
            Action.Delete ->
                value.summary?.let {
                    ask(
                        Commit.DELETE,
                        "Delete saved run?",
                        "Deletes this watch recording and its local backup package. Check the phone receipt first if you need a backup. Cancels pending upload work here. Activities already sent to Runna or your phone remain there.",
                        "Delete",
                        it.id,
                    )
                }
            Action.Recover ->
                value.summary
                    ?.takeIf { it.recoveryAvailable && value.live.id == null }
                    ?.let {
                        ask(
                            Commit.RECOVER,
                            "Recover this run?",
                            "Save the data already stored on this watch, through the last checkpoint.",
                            "Save",
                            it.id,
                        )
                    }
            Action.LoadMoreHistory ->
                if (value.screen == Screen.HISTORY && !value.working && value.hasMoreRuns)
                    navigation {
                        val next = repository.historyPage(value.runs.size, 50)
                        currentCoroutineContext().ensureActive()
                        mutable.update {
                            it.copy(
                                runs = (it.runs + next).distinctBy { run -> run.id },
                                hasMoreRuns = next.size == 50,
                            )
                        }
                    }
            Action.SignOut ->
                ask(
                    Commit.SIGN_OUT,
                    "Sign out?",
                    "Remove Runna access from this watch?",
                    "Sign out",
                )
            Action.Confirm -> {
                val pending = value.confirmation ?: return
                mutable.update { it.copy(confirmation = null) }
                when (pending.commit) {
                    Commit.START ->
                        if (value.live.id == null && !value.live.busy) {
                            val previous = cancelCueTest()
                            navigation {
                                previous?.join()
                                if (mutable.value.live.id == null && !mutable.value.live.busy)
                                    recorder.startReviewed(
                                        requireNotNull(pending.target),
                                        requireNotNull(pending.revision),
                                    )
                            }
                        }
                    Commit.SAVE_LOCAL ->
                        if (
                            value.live.id == pending.id &&
                                value.live.id != null &&
                                !value.live.busy &&
                                value.live.failedCommand != null
                        )
                            recorder.command("save_local")
                    Commit.FINISH ->
                        if (
                            value.live.id != null &&
                                value.live.id == pending.id &&
                                !value.live.busy &&
                                value.live.paused
                        )
                            recorder.command("finish")
                    Commit.DISCARD ->
                        if (
                            value.live.id != null &&
                                value.live.id == pending.id &&
                                !value.live.busy &&
                                value.live.paused
                        )
                            recorder.command("discard")
                    Commit.SKIP ->
                        if (
                            value.live.id != null &&
                                value.live.id == pending.id &&
                                !value.live.busy &&
                                !value.live.paused
                        )
                            recorder.command("lap")
                    Commit.UPLOAD -> uploadWork(requireNotNull(pending.id), true)
                    Commit.DELETE ->
                        work {
                            cancelUploadView()
                            repository.delete(requireNotNull(pending.id))
                            navigate(Screen.HISTORY)
                        }
                    Commit.RECOVER ->
                        work {
                            recorder.releaseInterrupted()
                            val saved = repository.recover(requireNotNull(pending.id))
                            mutable.update { it.copy(summary = saved, screen = Screen.SUMMARY) }
                            phoneWork(false)
                            observeUpload()
                        }
                    Commit.SIGN_OUT -> accountWork { account.signOut() }
                }
            }
            Action.Back ->
                if (value.confirmation != null) dispatch(Action.Cancel)
                else if (value.live.id == null)
                    navigation {
                        navigate(
                            when {
                                value.screen in setOf(Screen.REVIEW, Screen.ROUTE) -> Screen.SUMMARY
                                value.screen == Screen.PREVIEW && value.preview?.id != null ->
                                    Screen.PLANS
                                value.screen in
                                    setOf(
                                        Screen.ZONES,
                                        Screen.TARGET,
                                        Screen.CONNECTION,
                                        Screen.CUES,
                                    ) -> Screen.SETTINGS
                                else -> Screen.READY
                            }
                        )
                    }
            is Action.Navigate -> navigation { navigate(action.screen) }
            is Action.OpenRun ->
                if (value.live.id == null)
                    navigation {
                        val saved =
                            value.runs.firstOrNull { it.id == action.id && !it.readable }
                                ?: repository.run(action.id)
                        currentCoroutineContext().ensureActive()
                        mutable.update { it.copy(summary = saved, screen = Screen.SUMMARY) }
                        phoneWork(false)
                        observeUpload()
                    }
            is Action.SelectPlan ->
                if (value.live.id == null)
                    work {
                        cancelPlanRefresh()
                        recorder.awaitPreparationCancelled()
                        repository.selectPlan(action.id)
                        refresh()
                        mutable.update { it.copy(screen = Screen.READY) }
                        recorder.start(true, mutable.value.preferences.target)
                    }
            Action.ToggleMiles ->
                work {
                    repository.preferences(
                        repository.overview().preferences.let { it.copy(miles = !it.miles) }
                    )
                    refresh()
                }
            Action.ToggleCountdown ->
                work {
                    repository.preferences(
                        repository.overview().preferences.let { it.copy(countdown = !it.countdown) }
                    )
                    refresh()
                }
            Action.ToggleVoice ->
                work {
                    repository.preferences(
                        repository.overview().preferences.let { it.copy(voice = !it.voice) }
                    )
                    refresh()
                }
            is Action.Target ->
                work {
                    require(action.value in 120..1200)
                    repository.preferences(
                        repository.overview().preferences.copy(target = action.value)
                    )
                    refresh()
                    navigate(Screen.SETTINGS)
                }
            Action.SaveZones ->
                work {
                    val parts = value.zonesDraft.split(",").map { it.trim().toIntOrNull() }
                    require(
                        parts.size == 4 &&
                            parts.all { it != null && it in 25..250 } &&
                            parts.filterNotNull().zipWithNext().all { it.first < it.second }
                    ) {
                        "Enter four increasing BPM values, 25-250"
                    }
                    repository.preferences(
                        repository.overview().preferences.copy(zones = parts.filterNotNull())
                    )
                    refresh()
                    navigate(Screen.SETTINGS)
                }
            Action.ClearZones ->
                work {
                    repository.preferences(
                        repository.overview().preferences.copy(zones = emptyList())
                    )
                    refresh()
                    navigate(Screen.SETTINGS)
                }
            Action.Connect ->
                if (
                    value.live.id == null &&
                        value.screen == Screen.CONNECTION &&
                        !value.accountWorking
                ) {
                    mutable.update {
                        it.copy(
                            connection =
                                "On your phone: Runna account > Find watch. Keep this screen open."
                        )
                    }
                    accountWork { account.connect().also { resumeUploads() } }
                }
            Action.CheckConnection -> accountWork { account.check().also { resumeUploads() } }
        }
    }
}
