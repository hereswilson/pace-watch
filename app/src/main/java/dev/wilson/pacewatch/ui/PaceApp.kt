package dev.wilson.pacewatch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.*
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.presentation.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private val Lime = Color(0xFFC4F45B)
private val Muted = Color(0xFFA5ACB1)
private val Blue = Color(0xFF8BD5FF)
private val Lavender = Color(0xFFD1B3FF)
private val Amber = Color(0xFFFFB964)
private val Coral = Color(0xFFFFA3B2)

private fun zoneColor(zone: Int?) =
    when (zone) {
        1 -> Muted
        2 -> Blue
        3 -> Lime
        4 -> Amber
        5 -> Coral
        else -> Muted
    }

@Composable
private fun Metric(
    text: String,
    size: Int = 14,
    color: Color = Color.White,
    height: Int = 0,
    oneLine: Boolean = false,
) {
    val annotated =
        remember(text, size) {
            buildAnnotatedString {
                append(text)
                if (size >= 16) {
                    Regex("(?:/mi|/km|mi|km|bpm|spm|moving)$").find(text)?.let {
                        addStyle(
                            SpanStyle(
                                fontSize = (size * if (size >= 23) .55 else .75).sp,
                                color = Muted,
                                fontWeight = FontWeight.Normal,
                            ),
                            it.range.first,
                            text.length,
                        )
                    }
                    if (text.startsWith("Now "))
                        addStyle(SpanStyle(fontSize = (size * .75).sp, color = Muted), 0, 3)
                }
            }
        }
    Box(Modifier.fillMaxWidth().heightIn(min = height.dp), contentAlignment = Alignment.Center) {
        Text(
            annotated,
            fontSize = size.sp,
            lineHeight = (size * 1.1).sp,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.sp,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = if (oneLine) 1 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionButton(
    text: String,
    primary: Boolean = false,
    danger: Boolean = false,
    narrow: Boolean = false,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    Button(
        onClick = click,
        enabled = enabled,
        modifier =
            Modifier.padding(top = 4.dp)
                .width(if (narrow) 116.dp else 164.dp)
                .heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor =
                    if (primary) Lime else if (danger) Color(0xFF3A1C23) else Color(0xFF1D262F),
                contentColor = if (primary) Color.Black else if (danger) Coral else Color.White,
            ),
    ) {
        Text(
            text,
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 14.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun Page(showTime: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = scroll, timeText = if (showTime) null else ({})) {
        Column(
            Modifier.fillMaxSize()
                .onRotaryScrollEvent {
                    scope.launch { scroll.scrollBy(it.verticalScrollPixels) }
                    true
                }
                .focusRequester(focus)
                .focusable()
                .verticalScroll(scroll)
                .padding(horizontal = 26.dp)
                .padding(top = if (showTime) 30.dp else 16.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
fun PaceApp(
    state: UiState,
    ambient: Boolean,
    clock: String,
    onAction: (Action) -> Unit,
    music: MusicState = MusicState(),
    onMusic: (MusicAction) -> Unit = {},
) {
    var musicOpen by rememberSaveable { mutableStateOf(false) }
    val screens = rememberSaveableStateHolder()
    val screenKey =
        state.screen.name + if (state.screen == Screen.SUMMARY) ":${state.summary?.id}" else ""
    var previousScreen by remember { mutableStateOf(screenKey) }
    // Retain scroll while a confirmation overlays a screen, but start fresh when navigating.
    LaunchedEffect(screenKey) {
        if (previousScreen != screenKey) {
            screens.removeState(previousScreen)
            previousScreen = screenKey
        }
    }
    MaterialTheme(
        colorScheme =
            ColorScheme(
                primary = Lime,
                onPrimary = Color.Black,
                secondary = Blue,
                tertiary = Lavender,
                error = Coral,
                background = Color.Black,
            )
    ) {
        AppScaffold(
            timeText = {
                if (!ambient && !state.touchLocked && state.screen != Screen.RUNNING) TimeText()
            }
        ) {
            if (ambient) {
                Column(
                    Modifier.fillMaxSize().background(Color.Black).padding(30.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Metric(clock, 18)
                    Spacer(Modifier.height(20.dp))
                    Metric(
                        if (state.live.id == null) "PACE WATCH"
                        else if (state.live.paused) "RUN PAUSED" else "RUN ACTIVE",
                        16,
                    )
                    Metric(
                        if (state.touchLocked) "Controls locked" else "Raise wrist for metrics",
                        14,
                    )
                }
            } else if (state.touchLocked) {
                LockedRun(state, onAction)
            } else if (state.confirmation != null) {
                val c = state.confirmation
                BackHandler { onAction(Action.Cancel) }
                Page {
                    Metric(c.title, 18, height = 28)
                    Metric(c.message, 14, Muted, height = 44)
                    ActionButton(
                        c.label,
                        narrow = true,
                        primary = c.commit !in setOf(Commit.DELETE, Commit.DISCARD),
                        danger = c.commit in setOf(Commit.DELETE, Commit.DISCARD),
                    ) {
                        onAction(Action.Confirm)
                    }
                    ActionButton("Cancel", narrow = true) { onAction(Action.Cancel) }
                }
            } else if (musicOpen) {
                BackHandler { musicOpen = false }
                MusicPage(music, onMusic) { musicOpen = false }
            } else
                screens.SaveableStateProvider(screenKey) {
                    when (state.screen) {
                        Screen.RUNNING -> RunningWithMusic(state, onAction, music, onMusic)
                        Screen.PAUSED ->
                            Page {
                                Metric("PAUSED", 16, Amber, 28)
                                Metric(
                                    RunText.distance(state.live.distance, state.preferences),
                                    23,
                                    height = 32,
                                )
                                Metric(
                                    "${RunText.duration(state.live.moving)} moving",
                                    16,
                                    Muted,
                                    24,
                                )
                                ActionButton("Resume", primary = true, enabled = !state.live.busy) {
                                    onAction(Action.Resume)
                                }
                                ActionButton("Finish & save", enabled = !state.live.busy) {
                                    onAction(Action.Finish)
                                }
                                ActionButton("Music") { musicOpen = true }
                                ActionButton(
                                    if (state.live.paceMuted) "Unmute pace cues"
                                    else "Mute pace cues",
                                    enabled = !state.live.busy,
                                ) {
                                    onAction(Action.TogglePaceMute)
                                }
                                Status(state)
                                Spacer(Modifier.height(24.dp))
                                ActionButton(
                                    "Discard recording",
                                    danger = true,
                                    enabled = !state.live.busy,
                                ) {
                                    onAction(Action.Discard)
                                }
                            }
                        Screen.READY ->
                            Page {
                                Metric("PACE WATCH", 12, Muted, 22)
                                Metric(state.selected?.title ?: "Free run", 21, height = 34)
                                Metric(
                                    state.selected?.let {
                                        "${it.sections} sections | Available offline"
                                    }
                                        ?: "Open distance | ${RunText.pace(1000.0/state.preferences.target,state.preferences)} /${RunText.unit(state.preferences)}",
                                    12,
                                    Muted,
                                    28,
                                )
                                ActionButton(
                                    "Start run",
                                    primary = true,
                                    enabled = !state.working && !state.live.busy,
                                ) {
                                    onAction(Action.Start)
                                }
                                ActionButton(state.live.gps, enabled = !state.live.busy) {
                                    onAction(Action.Prepare)
                                }
                                ActionButton("Pre-run checks") {
                                    onAction(Action.Navigate(Screen.READINESS))
                                }
                                if (state.selected != null)
                                    ActionButton("Preview workout") {
                                        onAction(Action.PreviewPlan(null))
                                    }
                                Status(state)
                                Spacer(Modifier.height(24.dp))
                                ActionButton("Music") { musicOpen = true }
                                ActionButton("Choose workout") {
                                    onAction(Action.Navigate(Screen.PLANS))
                                }
                                ActionButton("Saved runs") {
                                    onAction(Action.Navigate(Screen.HISTORY))
                                }
                                ActionButton("Settings") {
                                    onAction(Action.Navigate(Screen.SETTINGS))
                                }
                            }
                        Screen.READINESS ->
                            Page {
                                Metric("PRE-RUN CHECKS", 16, height = 32)
                                Metric(
                                    state.planReadiness?.title ?: "Checking workout",
                                    18,
                                    height = 28,
                                )
                                Metric(
                                    state.planReadiness?.warning?.ifBlank {
                                        if (state.planReadiness.revision.isEmpty())
                                            "Free run; no workout to download"
                                        else "Saved workout ready offline"
                                    } ?: "",
                                    13,
                                    if (state.planReadiness?.warning.isNullOrBlank()) Muted
                                    else Amber,
                                    32,
                                )
                                Metric(
                                    state.live.gps,
                                    16,
                                    if (state.live.gps == "GPS good") Lime else Amber,
                                    28,
                                )
                                ActionButton(
                                    "Start run",
                                    primary = true,
                                    enabled = !state.working && !state.live.busy,
                                ) {
                                    onAction(Action.Start)
                                }
                                ActionButton("GPS check", enabled = !state.live.busy) {
                                    onAction(Action.Prepare)
                                }
                                ActionButton(
                                    if (state.cueTesting) "Stop cue test"
                                    else "Test voice & vibration",
                                    enabled = !state.working,
                                ) {
                                    onAction(
                                        if (state.cueTesting) Action.CancelCueTest
                                        else Action.TestCue
                                    )
                                }
                                Metric(
                                    "One test of both cues. Your cue settings stay the same.",
                                    12,
                                    Muted,
                                    32,
                                )
                                if (state.cueTestStatus.isNotBlank())
                                    Metric(state.cueTestStatus, 13, Blue, 32)
                                state.readinessChecks.forEach { check ->
                                    Metric(check.label, 15, height = 28)
                                    Metric(
                                        check.detail,
                                        13,
                                        if (check.ready == false) Amber else Muted,
                                        32,
                                    )
                                }
                                ActionButton("Refresh checks", enabled = !state.working) {
                                    onAction(Action.Navigate(Screen.READINESS))
                                }
                                Status(state)
                                ActionButton("Back") { onAction(Action.Back) }
                            }
                        Screen.SETTINGS ->
                            Page {
                                Metric("SETTINGS", 16, height = 32)
                                ActionButton("Heart-rate zones") {
                                    onAction(Action.Navigate(Screen.ZONES))
                                }
                                ActionButton("Runna connection") {
                                    onAction(Action.Navigate(Screen.CONNECTION))
                                }
                                ActionButton(
                                    "Voice cues: ${if(state.preferences.voice)"on" else "off"}"
                                ) {
                                    onAction(Action.ToggleVoice)
                                }
                                ActionButton(
                                    "Auto laps: ${when(state.preferences.autoLap){AutoLap.OFF->"off"
AutoLap.KM->"1 km"
AutoLap.MILE->"1 mile"}}"
                                ) {
                                    onAction(Action.CycleAutoLap)
                                }
                                Metric(
                                    "Auto laps apply to new runs. Workout sections stay separate.",
                                    12,
                                    Muted,
                                    32,
                                )
                                ActionButton("Cue settings") {
                                    onAction(Action.Navigate(Screen.CUES))
                                }
                                ActionButton(
                                    "Units: ${if(state.preferences.miles)"miles" else "km"}"
                                ) {
                                    onAction(Action.ToggleMiles)
                                }
                                ActionButton("Free run target") {
                                    onAction(Action.Navigate(Screen.TARGET))
                                }
                                ActionButton("Done") { onAction(Action.Navigate(Screen.READY)) }
                                Status(state)
                            }
                        Screen.HISTORY -> History(state, onAction)
                        Screen.ROUTE -> RoutePage(state, onAction)
                        Screen.REVIEW -> SplitReviewPage(state, onAction)
                        Screen.SUMMARY -> Page { Summary(state, onAction) }
                        Screen.PLANS -> Plans(state, onAction)
                        Screen.PREVIEW -> WorkoutPreviewPage(state, onAction)
                        Screen.CUES -> Page { CueSettingsPage(state, onAction) }
                        Screen.CONNECTION ->
                            Page {
                                Metric("RUNNA", 16, height = 32)
                                Metric(state.connection, 14, Muted, 64)
                                if (state.accountWorking) {
                                    ActionButton("Cancel") { onAction(Action.Back) }
                                } else {
                                    ActionButton("Receive from phone") { onAction(Action.Connect) }
                                    ActionButton("Check connection") {
                                        onAction(Action.CheckConnection)
                                    }
                                    ActionButton("Sign out", danger = true) {
                                        onAction(Action.SignOut)
                                    }
                                    Status(state)
                                    ActionButton("Back") { onAction(Action.Back) }
                                }
                            }
                        Screen.ZONES ->
                            Page {
                                Metric("HR ZONE BOUNDARIES", 14, height = 32)
                                Metric(
                                    "BPM boundaries for zones 2-5. Comma-separated; new runs only.",
                                    13,
                                    Muted,
                                    64,
                                )
                                Box(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .background(Color(0xFF1D262F))
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicTextField(
                                        value = state.zonesDraft,
                                        onValueChange = { onAction(Action.Zones(it)) },
                                        textStyle =
                                            TextStyle(
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                textAlign = TextAlign.Center,
                                            ),
                                        modifier = Modifier.fillMaxWidth(),
                                        decorationBox = { inner ->
                                            if (state.zonesDraft.isEmpty())
                                                Metric("Z2, Z3, Z4, Z5", 14, Muted)
                                            inner()
                                        },
                                    )
                                }
                                Status(state)
                                ActionButton("Save", primary = true) { onAction(Action.SaveZones) }
                                ActionButton("Clear") { onAction(Action.ClearZones) }
                                ActionButton("Cancel") { onAction(Action.Back) }
                            }
                        Screen.TARGET ->
                            Page {
                                Metric("FREE RUN TARGET", 14, height = 32)
                                (8..12).forEach { minute ->
                                    ActionButton("$minute:00 /mi") {
                                        onAction(Action.Target((minute * 60 / 1.609344).toInt()))
                                    }
                                }
                                ActionButton("Back") { onAction(Action.Back) }
                            }
                    }
                }
        }
    }
}

@Composable
private fun LockedRun(state: UiState, onAction: (Action) -> Unit) {
    BackHandler { /* A back gesture must not expose unlocked run controls. */ }
    val s = state.live
    val p = state.preferences
    Column(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 28.dp)
            .padding(top = 16.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Metric("TOUCH LOCKED", 13, Amber, 18)
        Column(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Metric(if (s.paused) "RUN PAUSED" else s.sectionTitle, 13, height = 18)
            Metric(if (s.hasStep) "SECTION AVERAGE" else "RUN AVERAGE", 9, Muted, 11)
            Metric(
                "${RunText.pace(s.averageSpeed,p)} /${RunText.unit(p)}",
                26,
                if (RunText.outside(s)) Amber else Lime,
                30,
            )
            Metric("Now ${RunText.pace(s.currentSpeed,p)} /${RunText.unit(p)}", 16, height = 20)
            Metric(RunText.distance(s.distance, p), 16, height = 20)
            Metric(RunText.remaining(s, p), 12, height = 16)
            Metric(if (s.paused) "Unlock to resume or finish" else RunText.cue(s), 12, Blue, 16)
            Status(state)
        }
        Button(
            onClick = {},
            onLongClick = { onAction(Action.UnlockTouch) },
            onLongClickLabel = "Unlock run controls",
            modifier =
                Modifier.width(164.dp).heightIn(min = 48.dp).graphicsLayer {
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                },
            contentPadding = PaddingValues(8.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1D262F),
                    contentColor = Color.White,
                ),
        ) {
            Text(
                "Hold to unlock",
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                fontSize = 14.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun Status(state: UiState) {
    val message =
        state.message.ifBlank {
            state.live.status
                .takeUnless {
                    it in
                        listOf(
                            "Ready",
                            "Recording",
                            "Paused",
                            "Saved on watch",
                            "Free run selected",
                        ) || it.startsWith("Selected:")
                }
                .orEmpty()
        }
    if (message.isNotBlank()) Metric(message, 12, Amber, 24)
    if (state.working || state.accountWorking && state.screen == Screen.CONNECTION)
        Metric("Working...", 12, Muted, 24)
}

@Composable
private fun Running(state: UiState, onAction: (Action) -> Unit, visible: Boolean = true) {
    val s = state.live
    val p = state.preferences
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(s.sectionIndex) { pager.scrollToPage(0) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(enabled = visible && pager.currentPage != 0) {
        scope.launch { pager.animateScrollToPage(0) }
    }
    val mainScroll = rememberScrollState()
    VerticalPager(
        state = pager,
        // Finish scrolling the pace page before a later gesture can move to totals.
        userScrollEnabled =
            pager.currentPage != 0 ||
                (!mainScroll.canScrollForward && !mainScroll.isScrollInProgress),
        modifier =
            Modifier.fillMaxSize()
                .onRotaryScrollEvent {
                    scope.launch {
                        pager.animateScrollToPage(if (it.verticalScrollPixels > 0) 1 else 0)
                    }
                    true
                }
                .focusRequester(focus)
                .focusable(),
    ) { page ->
        if (page == 0) {
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(mainScroll)
                    .padding(horizontal = 26.dp)
                    .padding(top = 20.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Metric(
                    if (s.hasStep) "${s.sectionIndex+1}/${s.sectionCount}  ${s.sectionTitle}"
                    else s.sectionTitle,
                    12,
                    height = 14,
                    oneLine = true,
                )
                Metric(if (s.hasStep) "SECTION AVERAGE" else "RUN AVERAGE", 9, Muted, 12)
                Metric(
                    "${RunText.pace(s.averageSpeed,p)} /${RunText.unit(p)}",
                    30,
                    if (RunText.outside(s)) Amber else Lime,
                    34,
                )
                Metric(RunText.target(s, p), 11, Blue, 16)
                Metric("Now ${RunText.pace(s.currentSpeed,p)} /${RunText.unit(p)}", 18, height = 23)
                Metric(RunText.remaining(s, p), 12, height = 18)
                val cue = RunText.cue(s)
                Metric(
                    cue,
                    11,
                    if (cue in listOf("Speed up", "Slow down")) Amber
                    else if (s.currentSpeed == null) Muted else Lime,
                    15,
                )
                ActionButton("Pause", primary = true, narrow = true, enabled = !s.busy) {
                    onAction(Action.Pause)
                }
                Metric("Up: totals | Left: music", 9, Muted, 14)
            }
        } else
            Page(showTime = false) {
                Metric("RUN TOTALS", 12, Muted, 24)
                Metric(RunText.distance(s.distance, p), 24, height = 34)
                Metric("${RunText.duration(s.moving)} moving", 20, height = 30)
                ActionButton("Lock touch", enabled = !s.busy) { onAction(Action.LockTouch) }
                ActionButton(
                    if (s.paceMuted) "Unmute pace cues" else "Mute pace cues",
                    enabled = !s.busy,
                ) {
                    onAction(Action.TogglePaceMute)
                }
                Metric(
                    if ("heart" in s.bio.supported) "${RunText.number(s.heart)} bpm"
                    else "Heart rate unavailable",
                    16,
                    if (s.heart != null) Lavender else Muted,
                    28,
                )
                Metric(
                    if ("heart" !in s.bio.supported) ""
                    else if (s.bio.boundaries.isEmpty()) "HR zones not set"
                    else s.zone?.let { "Heart rate zone $it" } ?: "Zone --",
                    12,
                    zoneColor(s.zone),
                    20,
                )
                Metric(
                    if ("cadence" in s.bio.supported) "${RunText.number(s.cadence)} spm"
                    else "Cadence unavailable",
                    18,
                    if (s.cadence != null) Blue else Muted,
                    28,
                )
                if (s.automaticLapCount > 0)
                    Metric("${s.automaticLapCount} auto laps completed", 13, Blue, 28)
                Metric(s.sectionTitle, 14, height = 28)
                Metric(
                    if (s.hasStep) "Section: ${RunText.distance(s.sectionDistance,p)}"
                    else "${s.laps} laps recorded",
                    13,
                    height = 36,
                )
                if (s.hasStep) {
                    Metric("UP NEXT", 12, Muted, 24)
                    val next = s.nextStage
                    if (next == null) Metric("Last prescribed section", 14, Lime, 36)
                    else {
                        Metric(next.title, 16, height = 32)
                        Metric(
                            if (next.meters > 0) RunText.distance(next.meters, p)
                            else RunText.duration((next.seconds * 1000).toLong()),
                            14,
                            height = 28,
                        )
                        Metric(
                            if (next.slow == null && next.fast == null) "No pace target"
                            else
                                RunText.target(
                                    RecordingSnapshot(slow = next.slow, fast = next.fast),
                                    p,
                                ),
                            13,
                            Blue,
                            36,
                        )
                    }
                }
                Metric(s.gps, 13, if (s.gps == "GPS good") Lime else Amber, 28)
                s.gpsAccuracy?.let { Metric("Estimated accuracy: ${it.toInt()} m", 12, Muted, 24) }
                Metric("Reported position accuracy, not satellite signal strength.", 11, Muted, 32)
                Metric(
                    "HR avg ${RunText.number(s.bio.heartAverage)} / max ${RunText.number(s.bio.heartMax)} bpm",
                    13,
                    Lavender,
                    32,
                )
                Metric("Cadence avg ${RunText.number(s.bio.cadenceAverage)} spm", 13, Blue, 28)
                Metric(
                    if ("steps" in s.bio.supported) "${s.bio.steps?:"--"} steps"
                    else "Steps unavailable",
                    14,
                    height = 28,
                )
                Metric(
                    if ("calories" in s.bio.supported)
                        "${RunText.number(s.bio.calories)} kcal estimated"
                    else "Calories unavailable",
                    14,
                    Muted,
                    28,
                )
                Status(state)
                ActionButton(if (s.hasStep) "Skip section" else "Mark lap") {
                    onAction(Action.Skip)
                }
                ActionButton("Back to pace") { scope.launch { pager.animateScrollToPage(0) } }
            }
    }
}

@Composable
private fun ColumnScope.Summary(state: UiState, onAction: (Action) -> Unit) {
    val saved = state.summary
    val p = state.preferences
    Metric(
        if (saved?.recoveryAvailable == true) "INTERRUPTED RUN" else "SAVED ON WATCH",
        13,
        if (saved?.recoveryAvailable == true) Amber else Lime,
        28,
    )
    if (saved?.recoveryAvailable == true) {
        Metric("Stored data is available to recover.", 13, Muted, 40)
        ActionButton("Recover & save", primary = true, enabled = !state.working) {
            onAction(Action.Recover)
        }
    }
    if (saved == null || !saved.readable)
        Metric("Could not read this recording. The file has been retained.", 14, Amber, 64)
    else {
        Metric(RunText.distance(saved.distance, p), 27, height = 40)
        Metric(RunText.duration(saved.moving), 20, height = 30)
        Metric("${RunText.pace(saved.averageSpeed,p)} /${RunText.unit(p)} average", 13, Muted, 28)
    }
    ActionButton("Done", primary = true) { onAction(Action.Navigate(Screen.READY)) }
    if (state.summary?.let { it.readable && !it.recoveryAvailable } == true) {
        ActionButton("Review splits") { onAction(Action.ReviewRun) }
        ActionButton("View route") { onAction(Action.ReviewRoute) }
    }
    Spacer(Modifier.height(24.dp))
    saved?.bio?.let { b ->
        Metric("RUN METRICS", 13, height = 28)
        Metric(
            "HR avg ${RunText.number(b.heartAverage)} / max ${RunText.number(b.heartMax)} bpm",
            14,
            Lavender,
            32,
        )
        Metric("Cadence avg ${RunText.number(b.cadenceAverage)} spm", 14, Blue, 32)
        Metric("${b.steps?:"--"} steps", 14, height = 28)
        Metric("${RunText.number(b.calories)} kcal estimated", 13, Muted, 28)
        if (b.boundaries.size == 4) {
            Metric("TIME IN HR ZONES", 12, Muted, 28)
            b.zoneTimes.forEachIndexed { i, time ->
                Metric("Zone ${i+1}: ${RunText.duration(time)}", 14, zoneColor(i + 1), 24)
            }
            Metric("Based on recorded HR; missing readings and pauses excluded.", 12, Muted, 40)
        } else Metric("HR zones were not configured for this run.", 12, Muted, 40)
    }
    if (saved?.readable == true && !saved.recoveryAvailable) {
        Metric("RUNNA", 13, Lime, 28)
        Metric(state.uploadStatus.message, 15, height = 40)
        Metric(state.uploadStatus.detail, 13, Muted)
        Spacer(Modifier.height(8.dp))
        if (state.uploadStatus.canSend)
            ActionButton("Upload to Runna", enabled = !state.uploadWorking) {
                onAction(Action.UploadRun)
            }
        if (state.uploadStatus.canCheck)
            ActionButton("Check / retry", enabled = !state.uploadWorking) {
                onAction(Action.CheckUpload)
            }
        if (state.uploadWorking) Metric("Scheduling...", 12, Muted, 28)
        Spacer(Modifier.height(24.dp))
        Metric("PHONE BACKUP", 13, Blue, 28)
        Metric(
            if (state.phoneWorking) "Working..."
            else state.phoneStatus.ifBlank { "Not sent to phone" },
            13,
            Muted,
            40,
        )
        ActionButton("Send to phone", enabled = !state.phoneWorking) {
            onAction(Action.SendToPhone)
        }
        ActionButton("Check phone receipt", enabled = !state.phoneWorking) {
            onAction(Action.CheckPhoneReceipt)
        }
        Metric(
            "Install Pace Watch on your paired phone to save TCX or a full backup.",
            12,
            Muted,
            56,
        )
    }
    ActionButton(
        "Delete from watch",
        danger = true,
        enabled = !state.phoneWorking && !state.uploadWorking,
    ) {
        onAction(Action.Delete)
    }
    Status(state)
}

@Composable
private fun History(state: UiState, onAction: (Action) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxSize()
                    .onRotaryScrollEvent {
                        scope.launch { list.scrollBy(it.verticalScrollPixels) }
                        true
                    }
                    .focusRequester(focus)
                    .focusable(),
        ) {
            item(key = "header") { Metric("SAVED RUNS", 16, height = 32) }
            if (state.runs.isEmpty())
                item(key = "empty") { Metric("No completed runs yet.", 14, Muted, 48) }
            items(state.runs, key = { it.id }, contentType = { "recording" }) { run ->
                val date =
                    if (run.start > 0)
                        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                            .format(Date(run.start))
                    else "Unknown date"
                ActionButton(
                    "$date\n${run.title}" + if (run.recoveryAvailable) " (interrupted)" else ""
                ) {
                    onAction(Action.OpenRun(run.id))
                }
            }
            if (state.hasMoreRuns)
                item(key = "more") {
                    ActionButton("More runs", enabled = !state.working) {
                        onAction(Action.LoadMoreHistory)
                    }
                }
            item(key = "back") {
                ActionButton("Back") { onAction(Action.Back) }
                Status(state)
            }
        }
    }
}

@Composable
private fun RunningWithMusic(
    state: UiState,
    onAction: (Action) -> Unit,
    music: MusicState,
    onMusic: (MusicAction) -> Unit,
) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.live.sectionIndex) { pager.scrollToPage(0) }
    BackHandler(enabled = pager.currentPage != 0) { scope.launch { pager.animateScrollToPage(0) } }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
        if (page == 0) Running(state, onAction, pager.currentPage == 0)
        else MusicPage(music, onMusic) { scope.launch { pager.animateScrollToPage(0) } }
    }
}

@Composable
private fun MusicPage(state: MusicState, onMusic: (MusicAction) -> Unit, back: () -> Unit) {
    Page(showTime = false) {
        Metric("MUSIC", 12, Blue, 20)
        if (state.player.isNotBlank()) {
            Metric(state.player, 11, Muted, 16, oneLine = true)
            Text(
                state.title.ifBlank { "No track information" },
                fontSize = 18.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            )
            Metric(state.artist, 12, Muted, 18, oneLine = true)
            Row(
                Modifier.padding(top = 6.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MusicButton("Prev", state.canPrevious, Modifier.weight(1f)) {
                    onMusic(MusicAction.PREVIOUS)
                }
                MusicButton(
                    if (state.playing) "Pause" else "Play",
                    state.canToggle,
                    Modifier.weight(1.25f),
                ) {
                    onMusic(MusicAction.TOGGLE)
                }
                MusicButton("Next", state.canNext, Modifier.weight(1f)) {
                    onMusic(MusicAction.NEXT)
                }
            }
            Metric("Music on this watch", 10, Muted, 18)
            ActionButton("Back to run", narrow = true, click = back)
            ActionButton("Open player") { onMusic(MusicAction.OPEN_PLAYER) }
        } else {
            Metric(
                if (state.access) "Start music in your player" else "Control watch music",
                17,
                height = 40,
            )
            Metric(
                if (state.access) "Return here for playback controls."
                else
                    "Optional notification access lets Pace Watch find music controls. Notifications are not read or stored.",
                12,
                Muted,
                if (state.access) 40 else 76,
            )
            if (!state.access) ActionButton("Enable music controls") { onMusic(MusicAction.ACCESS) }
        }
        if (state.message.isNotBlank()) Metric(state.message, 12, Amber, 48)
        ActionButton("Open Spotify") { onMusic(MusicAction.SPOTIFY) }
        ActionButton("Open YouTube Music") { onMusic(MusicAction.YOUTUBE_MUSIC) }
        Metric(
            "Choose playlists and downloads in your music app. Connect headphones to the watch for music and pace cues together.",
            12,
            Muted,
            72,
        )
        if (state.player.isBlank()) ActionButton("Back", narrow = true, click = back)
    }
}

@Composable
private fun MusicButton(label: String, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    Button(
        onClick = click,
        enabled = enabled,
        modifier =
            modifier.heightIn(min = 48.dp).semantics {
                contentDescription =
                    when (label) {
                        "Prev" -> "Previous track"
                        "Next" -> "Next track"
                        else -> "$label music"
                    }
            },
        contentPadding = PaddingValues(2.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Plans(state: UiState, onAction: (Action) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxSize()
                    .onRotaryScrollEvent {
                        scope.launch { list.scrollBy(it.verticalScrollPixels) }
                        true
                    }
                    .focusRequester(focus)
                    .focusable(),
        ) {
            item(key = "header") {
                Metric("UPCOMING WORKOUTS", 14, height = 32)
                Metric(
                    state.planFetchedAt?.let {
                        "Downloaded " +
                            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(it))
                    } ?: "Download freshness unknown",
                    11,
                    Muted,
                    30,
                )
                if (state.plansRefreshing) Metric("Refreshing workouts...", 12, Blue, 24)
                ActionButton(
                    "Refresh workouts",
                    enabled = state.canRefreshPlans && !state.plansRefreshing,
                ) {
                    onAction(Action.RefreshPlans)
                }
                if (!state.canRefreshPlans) Metric("Connect Runna to refresh", 11, Muted, 24)
                Status(state)
                ActionButton("Free run") { onAction(Action.SelectPlan(null)) }
                if (state.plans.isEmpty()) Metric("No scheduled runs downloaded.", 14, Muted, 48)
            }
            items(state.plans, key = { "workout:" + it.id }, contentType = { "workout" }) { plan ->
                ActionButton(
                    "${plan.date} ${plan.title}" + (if (plan.available) "" else " (unavailable)")
                ) {
                    onAction(Action.PreviewPlan(plan.id))
                }
                if (!plan.available && state.message == plan.reason)
                    Metric(plan.reason, 12, Amber, 40)
            }
            item(key = "back") { ActionButton("Back") { onAction(Action.Back) } }
        }
    }
}

@Composable
private fun WorkoutPreviewPage(state: UiState, onAction: (Action) -> Unit) {
    val preview = state.preview ?: return
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxSize()
                    .onRotaryScrollEvent {
                        scope.launch { list.scrollBy(it.verticalScrollPixels) }
                        true
                    }
                    .focusRequester(focus)
                    .focusable(),
        ) {
            item {
                Metric(preview.title, 19, height = 32)
                if (preview.reason.isNotBlank() || preview.stages.isEmpty())
                    Metric(
                        preview.reason.ifBlank { "Workout details are unavailable" },
                        14,
                        Amber,
                        56,
                    )
                else {
                    Metric("${preview.stages.size} sections", 13, Muted, 28)
                    Metric(
                        when {
                            preview.totalMeters != null ->
                                "Total ${RunText.distance(preview.totalMeters!!,state.preferences)}"
                            preview.totalSeconds != null ->
                                "Total ${RunText.duration((preview.totalSeconds!!*1000).toLong())}"
                            else ->
                                "Distance sections: ${RunText.distance(preview.knownMeters,state.preferences)}\nTimed sections: ${RunText.duration((preview.knownSeconds*1000).toLong())}"
                        },
                        14,
                        height = 48,
                    )
                    if (preview.totalMeters == null)
                        Metric("Total distance depends on your pace.", 12, Muted, 36)
                    if (preview.id != null)
                        ActionButton("Use workout", primary = true, enabled = !state.working) {
                            onAction(Action.UsePreview)
                        }
                }
                Status(state)
            }
            items(preview.stages.size, key = { it }) { index ->
                val stage = preview.stages[index]
                Spacer(Modifier.height(16.dp))
                Metric("${index+1}. ${stage.title}", 16, height = 32)
                Metric(
                    if (stage.meters > 0) RunText.distance(stage.meters, state.preferences)
                    else RunText.duration((stage.seconds * 1000).toLong()),
                    15,
                    height = 28,
                )
                Metric(
                    if (stage.slow == null && stage.fast == null) "No pace target"
                    else
                        RunText.target(
                            RecordingSnapshot(slow = stage.slow, fast = stage.fast),
                            state.preferences,
                        ),
                    13,
                    Blue,
                    36,
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                ActionButton("Back") { onAction(Action.Back) }
            }
        }
    }
}

@Composable
private fun ColumnScope.CueGroup(
    title: String,
    voice: CueFlag,
    vibration: CueFlag,
    state: UiState,
    onAction: (Action) -> Unit,
) {
    Spacer(Modifier.height(16.dp))
    Metric(title.uppercase(), 13, Blue, 28)
    ActionButton("$title voice: ${if(state.preferences.cues.enabled(voice))"on" else "off"}") {
        onAction(Action.ToggleCue(voice))
    }
    ActionButton(
        "$title vibration: ${if(state.preferences.cues.enabled(vibration))"on" else "off"}"
    ) {
        onAction(Action.ToggleCue(vibration))
    }
}

@Composable
private fun ColumnScope.CueSettingsPage(state: UiState, onAction: (Action) -> Unit) {
    val p = state.preferences
    val c = p.cues
    Metric("COACHING CUES", 16, height = 32)
    ActionButton("All voice: ${if(p.voice)"on" else "off"}") { onAction(Action.ToggleVoice) }
    Metric("Voice master affects every category. Vibration is independent.", 12, Muted, 48)
    CueGroup("Pace", CueFlag.PACE_VOICE, CueFlag.PACE_VIBRATION, state, onAction)
    ActionButton("Repeat pace: ${c.paceRepeatSeconds}s") { onAction(Action.CyclePaceRepeat) }
    Metric(
        "Repeated guidance for sustained deviation. New deviations still need 8 seconds.",
        12,
        Muted,
        56,
    )
    CueGroup("Section", CueFlag.SECTION_VOICE, CueFlag.SECTION_VIBRATION, state, onAction)
    ActionButton("Section countdown: ${if(p.countdown)"on" else "off"}") {
        onAction(Action.ToggleCountdown)
    }
    Metric("Countdown currently applies to timed stages.", 12, Muted, 40)
    CueGroup("Distance", CueFlag.DISTANCE_VOICE, CueFlag.DISTANCE_VIBRATION, state, onAction)
    ActionButton(
        "Distance: ${when(c.distance){DistanceCue.OFF->"off"
DistanceCue.KM->"every km"
DistanceCue.MILE->"every mile"}}"
    ) {
        onAction(Action.CycleCueDistance)
    }
    CueGroup("Time", CueFlag.TIME_VOICE, CueFlag.TIME_VIBRATION, state, onAction)
    ActionButton(if (c.timeMinutes == 0) "Time: off" else "Time: every ${c.timeMinutes} min") {
        onAction(Action.CycleCueTime)
    }
    Metric("Moving time only. Delayed or overlapping reminders are not replayed.", 12, Muted, 48)
    Status(state)
    ActionButton("Back") { onAction(Action.Back) }
}

@Composable
private fun SplitReviewPage(state: UiState, onAction: (Action) -> Unit) {
    val review = state.review ?: return
    val p = state.preferences
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    @Composable
    fun Split(row: RunSplit) {
        val speed =
            if (row.moving > 0 && row.distance > 0) row.distance / (row.moving / 1000.0) else null
        Metric(row.title, 16, height = 30)
        Metric(
            "${RunText.distance(row.distance,p)} | ${RunText.duration(row.moving)}",
            13,
            Muted,
            26,
        )
        Metric("AVERAGE PACE", 10, Muted, 16)
        Metric("${RunText.pace(speed,p)} /${RunText.unit(p)}", 23, height = 30)
        val slow = row.slow
        val fast = row.fast
        if (slow != null || fast != null) {
            Metric(
                RunText.target(RecordingSnapshot(slow = row.slow, fast = row.fast), p),
                12,
                Blue,
                26,
            )
            Metric(
                when {
                    speed == null -> "Pace unavailable"
                    slow != null && speed < slow -> "Slower than target"
                    fast != null && speed > fast -> "Faster than target"
                    else -> "In target range"
                },
                13,
                if (speed == null) Muted
                else if (slow != null && speed < slow || fast != null && speed > fast) Amber
                else Lime,
                28,
            )
        } else Metric("No recorded pace target", 12, Muted, 24)
        Spacer(Modifier.height(12.dp))
    }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxSize()
                    .onRotaryScrollEvent {
                        scope.launch { list.scrollBy(it.verticalScrollPixels) }
                        true
                    }
                    .focusRequester(focus)
                    .focusable(),
        ) {
            item {
                Metric("SPLIT REVIEW", 16, height = 32)
                if (review.notice.isNotBlank()) Metric(review.notice, 13, Amber, 40)
                Metric("Sections / manual laps", 13, Blue, 30)
            }
            if (review.splits.isEmpty()) item { Metric("No recorded splits", 14, Muted, 36) }
            items(review.splits) { Split(it) }
            if (review.automatic.isNotEmpty()) {
                item { Metric("AUTOMATIC LAPS", 14, Blue, 32) }
                items(review.automatic) { Split(it) }
            }
            item { ActionButton("Back") { onAction(Action.Back) } }
        }
    }
}

@Composable
private fun RoutePage(state: UiState, onAction: (Action) -> Unit) {
    val route = state.route ?: return
    Page {
        Metric("RECORDED ROUTE", 14, height = 32)
        Metric("North up | GPS trace", 12, color = Muted)
        if (route.points.isNotEmpty()) {
            androidx.compose.foundation.Canvas(
                Modifier.size(144.dp).semantics {
                    contentDescription =
                        "Recorded GPS trace. ${route.recordedPoints} usable points, ${route.gaps} gaps. First point green, last point pink."
                }
            ) {
                fun at(point: RoutePoint) =
                    androidx.compose.ui.geometry.Offset(
                        8.dp.toPx() + point.x * (size.width - 16.dp.toPx()),
                        8.dp.toPx() + point.y * (size.height - 16.dp.toPx()),
                    )
                for (i in 1 until route.points.size) {
                    val a = route.points[i - 1]
                    val b = route.points[i]
                    if (!b.breakBefore) drawLine(Blue, at(a), at(b), 2.dp.toPx())
                }
                route.points.firstOrNull()?.let { drawCircle(Lime, 4.dp.toPx(), at(it)) }
                route.points.lastOrNull()?.let { drawCircle(Coral, 3.dp.toPx(), at(it)) }
            }
            Metric("${route.recordedPoints} GPS points", 13)
            Metric("First point green | last pink", 12, color = Muted)
        }
        if (route.notice.isNotBlank()) Metric(route.notice, 13, color = Amber)
        ActionButton("Back to summary") { onAction(Action.Back) }
    }
}
