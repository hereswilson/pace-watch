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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.*
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.presentation.*
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch

private val Lime: Color
    @Composable get() = MaterialTheme.colorScheme.primary
private val Muted: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val Blue: Color
    @Composable get() = MaterialTheme.colorScheme.secondary
private val Lavender: Color
    @Composable get() = MaterialTheme.colorScheme.tertiary
private val Amber: Color
    get() = WarningColor
private val Coral: Color
    @Composable get() = MaterialTheme.colorScheme.error

@Composable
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
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onBackground,
    height: Int = 0,
    oneLine: Boolean = false,
) {
    val unitColor = color
    val annotated =
        remember(text, style, unitColor) {
            // Keep /mi and /km together when enlarged text wraps on a small display.
            val display = text.replace("/mi", "/\u2060mi").replace("/km", "/\u2060km")
            buildAnnotatedString {
                append(display)
                if (style.fontSize.value >= 16) {
                    Regex("(?<=[\\d-]\\s)(?:/\u2060mi|/\u2060km|mi|km|bpm|spm|moving)$")
                        .find(display)
                        ?.let {
                            addStyle(
                                SpanStyle(
                                    fontSize =
                                        (style.fontSize.value *
                                                if (style.fontSize.value >= 23) .55 else .75)
                                            .sp,
                                    color = unitColor,
                                    fontWeight = FontWeight.Normal,
                                ),
                                it.range.first,
                                display.length,
                            )
                        }
                    if (text.startsWith("Now "))
                        addStyle(
                            SpanStyle(
                                fontSize = (style.fontSize.value * .75).sp,
                                color = unitColor,
                            ),
                            0,
                            3,
                        )
                }
            }
        }
    Box(Modifier.fillMaxWidth().heightIn(min = height.dp), contentAlignment = Alignment.Center) {
        Text(
            annotated,
            style = style.copy(fontFeatureSettings = "tnum"),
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
                .width(if (narrow) 116.dp else ControlWidth)
                .heightIn(min = ControlHeight),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor =
                    if (primary) MaterialTheme.colorScheme.primary
                    else if (danger) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceContainer,
                contentColor =
                    if (primary) MaterialTheme.colorScheme.onPrimary
                    else if (danger) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Text(
            text,
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    toggle: () -> Unit,
) {
    SwitchButton(
        checked = checked,
        onCheckedChange = { toggle() },
        enabled = enabled,
        modifier = Modifier.padding(top = 4.dp).width(ControlWidth).heightIn(min = ControlHeight),
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
    )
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
                .padding(horizontal = PageInset)
                .padding(top = if (showTime) 30.dp else 16.dp, bottom = PageBottomInset),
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
    WatchTheme {
        AppScaffold(
            timeText = {
                if (!ambient && !state.touchLocked && state.screen != Screen.RUNNING) TimeText()
            }
        ) {
            if (ambient) {
                Column(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(30.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Metric(clock, MaterialTheme.typography.numeralExtraSmall)
                    Spacer(Modifier.height(20.dp))
                    Metric(
                        if (state.live.id == null) "PACE WATCH"
                        else if (state.live.paused) "RUN PAUSED" else "RUN ACTIVE",
                        MaterialTheme.typography.titleMedium,
                    )
                    Metric(
                        if (state.touchLocked) "Controls locked" else "Raise wrist for metrics",
                        MaterialTheme.typography.bodyMedium,
                    )
                }
            } else if (state.touchLocked) {
                LockedRun(state, onAction)
            } else if (state.confirmation != null) {
                val c = state.confirmation
                BackHandler { onAction(Action.Cancel) }
                Page {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        Metric(c.title, MaterialTheme.typography.titleMedium, height = 28)
                    }
                    Metric(c.message, MaterialTheme.typography.bodyMedium, Muted, height = 44)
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
            } else if (state.live.id != null && state.live.failedCommand != null) {
                Page {
                    Metric(
                        if (state.live.failedCommand == "save_local") "Local save failed"
                        else "Run control failed",
                        MaterialTheme.typography.titleMedium,
                        Amber,
                        28,
                    )
                    Status(state)
                    ActionButton(
                        if (state.live.failedCommand == "save_local") "Retry local save"
                        else "Retry ${state.live.failedCommand}",
                        enabled = !state.live.busy,
                    ) {
                        onAction(Action.RetryRecording)
                    }
                    if (state.live.failedCommand != "save_local")
                        ActionButton("Save available data", enabled = !state.live.busy) {
                            onAction(Action.SaveLocally)
                        }
                    Metric(
                        "Your recorded data is retained.",
                        MaterialTheme.typography.bodyMedium,
                        Muted,
                        40,
                    )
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
                                Metric(
                                    if (state.live.ended) "STOPPED" else "PAUSED",
                                    MaterialTheme.typography.titleMedium,
                                    Amber,
                                    28,
                                )
                                if (state.live.storageFailed || state.live.ended) Status(state)
                                Metric(
                                    RunText.distance(state.live.distance, state.preferences),
                                    MaterialTheme.typography.numeralMedium,
                                    height = 32,
                                )
                                Metric(
                                    "${RunText.duration(state.live.moving)} moving",
                                    MaterialTheme.typography.titleMedium,
                                    Muted,
                                    24,
                                )
                                if (!state.live.ended)
                                    ActionButton(
                                        "Resume",
                                        primary = true,
                                        enabled = !state.live.busy,
                                    ) {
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
                                if (!state.live.storageFailed && !state.live.ended) Status(state)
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
                                Metric("PACE WATCH", MaterialTheme.typography.bodySmall, Muted, 22)
                                if (!state.localContentReady) {
                                    Metric(
                                        if (state.working) "Loading workout"
                                        else "Workout unavailable",
                                        MaterialTheme.typography.titleLarge,
                                        height = 34,
                                    )
                                    Status(state)
                                    if (!state.working)
                                        ActionButton("Retry loading", primary = true) {
                                            onAction(Action.RetryLocalLoad)
                                        }
                                } else {
                                    Metric(
                                        state.selected?.title ?: "Free run",
                                        MaterialTheme.typography.titleLarge,
                                        height = 34,
                                    )
                                    Metric(
                                        state.selected?.let {
                                            "${it.sections} sections | Available offline"
                                        }
                                            ?: "Open distance | ${RunText.pace(1000.0/state.preferences.target,state.preferences)} /${RunText.unit(state.preferences)}",
                                        MaterialTheme.typography.bodySmall,
                                        Muted,
                                        28,
                                    )
                                    Status(state)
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
                                    Metric(
                                        "During a run, swipe up for totals or left for music.",
                                        MaterialTheme.typography.bodySmall,
                                        Muted,
                                        40,
                                    )
                                    Spacer(Modifier.height(24.dp))
                                }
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
                                Metric(
                                    "PRE-RUN CHECKS",
                                    MaterialTheme.typography.titleMedium,
                                    height = 32,
                                )
                                Metric(
                                    state.planReadiness?.title ?: "Checking workout",
                                    MaterialTheme.typography.numeralExtraSmall,
                                    height = 28,
                                )
                                Metric(
                                    state.planReadiness?.warning?.ifBlank {
                                        if (state.planReadiness.revision.isEmpty())
                                            "Free run; no workout to download"
                                        else "Saved workout ready offline"
                                    } ?: "",
                                    MaterialTheme.typography.bodyMedium,
                                    if (state.planReadiness?.warning.isNullOrBlank()) Muted
                                    else Amber,
                                    32,
                                )
                                Metric(
                                    state.live.gps,
                                    MaterialTheme.typography.titleMedium,
                                    if (state.live.gps == "GPS good") Lime else Amber,
                                    28,
                                )
                                Status(state)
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
                                    MaterialTheme.typography.bodySmall,
                                    Muted,
                                    32,
                                )
                                if (state.cueTestStatus.isNotBlank())
                                    Metric(
                                        state.cueTestStatus,
                                        MaterialTheme.typography.bodyMedium,
                                        Blue,
                                        32,
                                    )
                                state.cueTestResults.forEach { result ->
                                    Metric(
                                        result.label,
                                        MaterialTheme.typography.bodyLarge,
                                        height = 28,
                                    )
                                    Metric(
                                        result.detail,
                                        MaterialTheme.typography.bodyMedium,
                                        if (result.ready == false) Amber else Blue,
                                        32,
                                    )
                                }
                                state.readinessChecks.forEach { check ->
                                    Metric(
                                        check.label,
                                        MaterialTheme.typography.bodyLarge,
                                        height = 28,
                                    )
                                    Metric(
                                        check.detail,
                                        MaterialTheme.typography.bodyMedium,
                                        if (check.ready == false) Amber else Muted,
                                        32,
                                    )
                                }
                                ActionButton("Refresh checks", enabled = !state.working) {
                                    onAction(Action.Navigate(Screen.READINESS))
                                }
                                ActionButton("Back") { onAction(Action.Back) }
                            }
                        Screen.SETTINGS ->
                            Page {
                                Metric(
                                    "SETTINGS",
                                    MaterialTheme.typography.titleMedium,
                                    height = 32,
                                )
                                ActionButton("Heart-rate zones") {
                                    onAction(Action.Navigate(Screen.ZONES))
                                }
                                ActionButton("Runna connection") {
                                    onAction(Action.Navigate(Screen.CONNECTION))
                                }
                                SettingSwitch(
                                    "Voice cues",
                                    state.preferences.voice,
                                    !state.working,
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
                                    MaterialTheme.typography.bodySmall,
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
                                Metric("RUNNA", MaterialTheme.typography.titleMedium, height = 32)
                                Metric(
                                    state.connection,
                                    MaterialTheme.typography.bodyMedium,
                                    Muted,
                                    64,
                                )
                                Status(state)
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
                                    ActionButton("Back") { onAction(Action.Back) }
                                }
                            }
                        Screen.ZONES ->
                            Page {
                                Metric(
                                    "HR ZONE BOUNDARIES",
                                    MaterialTheme.typography.titleMedium,
                                    height = 32,
                                )
                                Metric(
                                    "BPM boundaries for zones 2-5. Comma-separated; new runs only.",
                                    MaterialTheme.typography.bodyMedium,
                                    Muted,
                                    64,
                                )
                                Box(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = ControlHeight)
                                        .clip(MaterialTheme.shapes.medium)
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicTextField(
                                        value = state.zonesDraft,
                                        onValueChange = { onAction(Action.Zones(it)) },
                                        singleLine = true,
                                        keyboardOptions =
                                            KeyboardOptions(imeAction = ImeAction.Done),
                                        textStyle =
                                            MaterialTheme.typography.bodyMedium.copy(
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center,
                                            ),
                                        modifier =
                                            Modifier.fillMaxWidth().semantics {
                                                contentDescription =
                                                    "Heart-rate boundaries for zones 2 through 5, in beats per minute"
                                            },
                                        decorationBox = { inner ->
                                            Box(
                                                Modifier.fillMaxWidth()
                                                    .heightIn(min = ControlHeight),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (state.zonesDraft.isEmpty())
                                                    Metric(
                                                        "Z2, Z3, Z4, Z5",
                                                        MaterialTheme.typography.bodyMedium,
                                                        Muted,
                                                    )
                                                inner()
                                            }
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
                                Metric(
                                    "FREE RUN TARGET",
                                    MaterialTheme.typography.titleMedium,
                                    height = 32,
                                )
                                Metric(
                                    "Current: ${RunText.pace(1000.0/state.preferences.target,state.preferences)} /${RunText.unit(state.preferences)}",
                                    MaterialTheme.typography.bodyMedium,
                                    Muted,
                                )
                                RunText.targetChoices(state.preferences).forEach { (label, value) ->
                                    ActionButton(label, enabled = !state.working) {
                                        onAction(Action.Target(value))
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
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 28.dp)
            .padding(top = 16.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Metric("TOUCH LOCKED", MaterialTheme.typography.bodyMedium, Amber, 18)
        Column(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Metric(
                if (s.paused) "RUN PAUSED" else s.sectionTitle,
                MaterialTheme.typography.bodyMedium,
                height = 18,
            )
            Metric(
                if (s.hasStep) "SECTION AVERAGE" else "RUN AVERAGE",
                MaterialTheme.typography.bodySmall,
                Muted,
                11,
            )
            Metric(
                "${RunText.pace(s.averageSpeed,p)} /${RunText.unit(p)}",
                MaterialTheme.typography.numeralMedium,
                if (RunText.outside(s)) Amber else Lime,
                30,
            )
            Metric(
                "Now ${RunText.pace(s.currentSpeed,p)} /${RunText.unit(p)}",
                MaterialTheme.typography.titleMedium,
                height = 20,
            )
            Metric(
                RunText.distance(s.distance, p),
                MaterialTheme.typography.titleMedium,
                height = 20,
            )
            Metric(RunText.remaining(s, p), MaterialTheme.typography.bodySmall, height = 16)
            Metric(
                if (s.paused) "Unlock to resume or finish" else RunText.cue(s),
                MaterialTheme.typography.bodySmall,
                Blue,
                16,
            )
            Status(state)
        }
        Button(
            onClick = {},
            onLongClick = { onAction(Action.UnlockTouch) },
            onLongClickLabel = "Unlock run controls",
            modifier =
                Modifier.width(ControlWidth).heightIn(min = ControlHeight).graphicsLayer {
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                },
            contentPadding = PaddingValues(8.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
        ) {
            Text(
                "Hold to unlock",
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun Status(state: UiState) {
    val message =
        if (state.live.ended) state.live.status
        else if (state.live.storageFailed) "Storage error: recent data is not saved"
        else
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
    val working = state.working || state.accountWorking && state.screen == Screen.CONNECTION
    if (message.isNotBlank() || working) {
        val requester = remember { BringIntoViewRequester() }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val clearance = with(LocalDensity.current) { FeedbackClearance.toPx() }
        Box(
            Modifier.onSizeChanged { size = it }
                .bringIntoViewRequester(requester)
                .semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (message.isNotBlank())
                    Metric(message, MaterialTheme.typography.bodySmall, Amber, 24)
                if (working) Metric("Working...", MaterialTheme.typography.bodySmall, Muted, 24)
            }
        }
        LaunchedEffect(message, working, size, clearance) {
            if (
                state.live.id == null &&
                    size.height > 0 &&
                    ((state.screen in setOf(Screen.READY, Screen.SUMMARY, Screen.READINESS) &&
                        state.message.isNotBlank()) ||
                        (state.screen in setOf(Screen.READY, Screen.SUMMARY, Screen.READINESS) &&
                            working))
            )
                requester.bringIntoView(
                    Rect(0f, -clearance, size.width.toFloat(), size.height + clearance)
                )
        }
    }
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
                        val delta = it.verticalScrollPixels
                        if (
                            pager.currentPage == 0 &&
                                (if (delta > 0) mainScroll.canScrollForward
                                else mainScroll.canScrollBackward)
                        ) {
                            mainScroll.scrollBy(delta)
                        } else pager.animateScrollToPage(if (delta > 0) 1 else 0)
                    }
                    true
                }
                .focusRequester(focus)
                .focusable(),
    ) { page ->
        if (page == 0) {
            ScreenScaffold(scrollState = mainScroll, timeText = {}) {
                Column(
                    Modifier.fillMaxSize()
                        .padding(horizontal = PageInset)
                        .padding(top = 14.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        Modifier.weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .verticalScroll(mainScroll),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Metric(
                            if (s.hasStep)
                                "${s.sectionIndex+1}/${s.sectionCount}  ${s.sectionTitle}"
                            else s.sectionTitle,
                            MaterialTheme.typography.bodySmall,
                            height = 14,
                            oneLine = true,
                        )
                        Metric(
                            if (s.hasStep) "SECTION AVERAGE" else "RUN AVERAGE",
                            MaterialTheme.typography.bodySmall,
                            Muted,
                            12,
                        )
                        Metric(
                            "${RunText.pace(s.averageSpeed,p)} /${RunText.unit(p)}",
                            MaterialTheme.typography.numeralLarge,
                            if (RunText.outside(s)) Amber else Lime,
                            34,
                        )
                        Metric(RunText.target(s, p), MaterialTheme.typography.bodySmall, Blue, 16)
                        Metric(
                            "Now ${RunText.pace(s.currentSpeed,p)} /${RunText.unit(p)}",
                            MaterialTheme.typography.numeralExtraSmall,
                            height = 23,
                        )
                        Metric(
                            RunText.remaining(s, p),
                            MaterialTheme.typography.bodySmall,
                            height = 18,
                        )
                    }
                    val cue = RunText.cue(s)
                    Metric(
                        cue,
                        MaterialTheme.typography.bodySmall,
                        if (s.storageFailed || cue in listOf("Speed up", "Slow down")) Amber
                        else if (s.currentSpeed == null) Muted else Lime,
                        15,
                    )
                    ActionButton("Pause", primary = true, narrow = true, enabled = !s.busy) {
                        onAction(Action.Pause)
                    }
                }
            }
        } else
            Page(showTime = false) {
                Metric("RUN TOTALS", MaterialTheme.typography.bodySmall, Muted, 24)
                Metric(
                    RunText.distance(s.distance, p),
                    MaterialTheme.typography.numeralMedium,
                    height = 34,
                )
                Metric(
                    "${RunText.duration(s.moving)} moving",
                    MaterialTheme.typography.numeralSmall,
                    height = 30,
                )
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
                    MaterialTheme.typography.titleMedium,
                    if (s.heart != null) Lavender else Muted,
                    28,
                )
                Metric(
                    if ("heart" !in s.bio.supported) ""
                    else if (s.bio.boundaries.isEmpty()) "HR zones not set"
                    else s.zone?.let { "Heart rate zone $it" } ?: "Zone --",
                    MaterialTheme.typography.bodySmall,
                    zoneColor(s.zone),
                    20,
                )
                Metric(
                    if ("cadence" in s.bio.supported) "${RunText.number(s.cadence)} spm"
                    else "Cadence unavailable",
                    MaterialTheme.typography.numeralExtraSmall,
                    if (s.cadence != null) Blue else Muted,
                    28,
                )
                if (s.automaticLapCount > 0)
                    Metric(
                        "${s.automaticLapCount} auto laps completed",
                        MaterialTheme.typography.bodyMedium,
                        Blue,
                        28,
                    )
                Metric(s.sectionTitle, MaterialTheme.typography.bodyMedium, height = 28)
                Metric(
                    if (s.hasStep) "Section: ${RunText.distance(s.sectionDistance,p)}"
                    else "${s.laps} laps recorded",
                    MaterialTheme.typography.bodyMedium,
                    height = 36,
                )
                if (s.hasStep) {
                    Metric("UP NEXT", MaterialTheme.typography.bodySmall, Muted, 24)
                    val next = s.nextStage
                    if (next == null)
                        Metric(
                            "Last prescribed section",
                            MaterialTheme.typography.bodyMedium,
                            Lime,
                            36,
                        )
                    else {
                        Metric(next.title, MaterialTheme.typography.titleMedium, height = 32)
                        Metric(
                            if (next.meters > 0) RunText.distance(next.meters, p)
                            else RunText.duration((next.seconds * 1000).toLong()),
                            MaterialTheme.typography.bodyMedium,
                            height = 28,
                        )
                        Metric(
                            if (next.slow == null && next.fast == null) "No pace target"
                            else
                                RunText.target(
                                    RecordingSnapshot(slow = next.slow, fast = next.fast),
                                    p,
                                ),
                            MaterialTheme.typography.bodyMedium,
                            Blue,
                            36,
                        )
                    }
                }
                Metric(
                    s.gps,
                    MaterialTheme.typography.bodyMedium,
                    if (s.gps == "GPS good") Lime else Amber,
                    28,
                )
                s.gpsAccuracy?.let {
                    Metric(
                        "Estimated accuracy: ${it.toInt()} m",
                        MaterialTheme.typography.bodySmall,
                        Muted,
                        24,
                    )
                }
                Metric(
                    "Reported position accuracy, not satellite signal strength.",
                    MaterialTheme.typography.bodySmall,
                    Muted,
                    32,
                )
                Metric(
                    "HR avg ${RunText.number(s.bio.heartAverage)} / max ${RunText.number(s.bio.heartMax)} bpm",
                    MaterialTheme.typography.bodyMedium,
                    Lavender,
                    32,
                )
                Metric(
                    "Cadence avg ${RunText.number(s.bio.cadenceAverage)} spm",
                    MaterialTheme.typography.bodyMedium,
                    Blue,
                    28,
                )
                Metric(
                    if ("steps" in s.bio.supported) "${s.bio.steps?:"--"} steps"
                    else "Steps unavailable",
                    MaterialTheme.typography.bodyMedium,
                    height = 28,
                )
                Metric(
                    if ("calories" in s.bio.supported)
                        "${RunText.number(s.bio.calories)} kcal estimated"
                    else "Calories unavailable",
                    MaterialTheme.typography.bodyMedium,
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
        MaterialTheme.typography.titleMedium,
        if (saved?.recoveryAvailable == true) Amber else Lime,
        28,
    )
    if (saved?.bio?.sensorStopUnconfirmed == true) {
        Metric(
            "Saved locally. Sensor stop was not confirmed.",
            MaterialTheme.typography.bodyMedium,
            Amber,
            56,
        )
    }
    if (saved?.recoveryAvailable == true) {
        Metric(
            "Stored data is available to recover.",
            MaterialTheme.typography.bodyMedium,
            Muted,
            40,
        )
        ActionButton("Recover & save", primary = true, enabled = !state.working) {
            onAction(Action.Recover)
        }
    }
    if (saved == null || !saved.readable)
        Metric(
            "Could not read this recording. The file has been retained.",
            MaterialTheme.typography.bodyMedium,
            Amber,
            64,
        )
    else {
        Metric(
            RunText.distance(saved.distance, p),
            MaterialTheme.typography.numeralMedium,
            height = 40,
        )
        Metric(RunText.duration(saved.moving), MaterialTheme.typography.numeralSmall, height = 30)
        Metric(
            "${RunText.pace(saved.averageSpeed,p)} /${RunText.unit(p)} average",
            MaterialTheme.typography.bodyMedium,
            Muted,
            28,
        )
    }
    ActionButton("Done", primary = true) { onAction(Action.Navigate(Screen.READY)) }
    if (state.summary?.let { it.readable && !it.recoveryAvailable } == true) {
        ActionButton("Review splits") { onAction(Action.ReviewRun) }
        ActionButton("View route") { onAction(Action.ReviewRoute) }
    }
    Status(state)
    Spacer(Modifier.height(24.dp))
    saved?.bio?.let { b ->
        Metric("RUN METRICS", MaterialTheme.typography.bodyMedium, height = 28)
        Metric(
            "HR avg ${RunText.number(b.heartAverage)} / max ${RunText.number(b.heartMax)} bpm",
            MaterialTheme.typography.bodyMedium,
            Lavender,
            32,
        )
        Metric(
            "Cadence avg ${RunText.number(b.cadenceAverage)} spm",
            MaterialTheme.typography.bodyMedium,
            Blue,
            32,
        )
        Metric("${b.steps?:"--"} steps", MaterialTheme.typography.bodyMedium, height = 28)
        Metric(
            "${RunText.number(b.calories)} kcal estimated",
            MaterialTheme.typography.bodyMedium,
            Muted,
            28,
        )
        if (b.boundaries.size == 4) {
            Metric("TIME IN HR ZONES", MaterialTheme.typography.bodySmall, Muted, 28)
            b.zoneTimes.forEachIndexed { i, time ->
                Metric(
                    "Zone ${i+1}: ${RunText.duration(time)}",
                    MaterialTheme.typography.bodyMedium,
                    zoneColor(i + 1),
                    24,
                )
            }
            Metric(
                "Based on recorded HR; missing readings and pauses excluded.",
                MaterialTheme.typography.bodySmall,
                Muted,
                40,
            )
        } else
            Metric(
                "HR zones were not configured for this run.",
                MaterialTheme.typography.bodySmall,
                Muted,
                40,
            )
    }
    if (saved?.readable == true && !saved.recoveryAvailable) {
        Metric("RUNNA", MaterialTheme.typography.bodyMedium, Lime, 28)
        Metric(state.uploadStatus.message, MaterialTheme.typography.bodyLarge, height = 40)
        Metric(state.uploadStatus.detail, MaterialTheme.typography.bodyMedium, Muted)
        Spacer(Modifier.height(8.dp))
        if (state.uploadStatus.canSend)
            ActionButton("Upload to Runna", enabled = !state.uploadWorking) {
                onAction(Action.UploadRun)
            }
        if (state.uploadStatus.canCheck)
            ActionButton("Check / retry", enabled = !state.uploadWorking) {
                onAction(Action.CheckUpload)
            }
        if (state.uploadWorking)
            Metric("Scheduling...", MaterialTheme.typography.bodySmall, Muted, 28)
        Spacer(Modifier.height(24.dp))
        Metric("PHONE BACKUP", MaterialTheme.typography.bodyMedium, Blue, 28)
        Metric(
            if (state.phoneWorking) "Working..."
            else state.phoneStatus.ifBlank { "Not sent to phone" },
            MaterialTheme.typography.bodyMedium,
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
            MaterialTheme.typography.bodySmall,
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
}

@Composable
private fun History(state: UiState, onAction: (Action) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val list = rememberLazyListState()
    val clearance = with(LocalDensity.current) { FeedbackClearance.roundToPx() }
    LaunchedEffect(state.message) {
        if (state.message.isNotBlank())
            list.animateScrollToItem(1 + state.runs.size.coerceAtLeast(1), -clearance)
    }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = PageInset, vertical = 32.dp),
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
                Metric("SAVED RUNS", MaterialTheme.typography.titleMedium, height = 32)
            }
            if (state.runs.isEmpty())
                item(key = "empty") {
                    Metric("No completed runs yet.", MaterialTheme.typography.bodyMedium, Muted, 48)
                }
            items(state.runs, key = { it.id }, contentType = { "recording" }) { run ->
                val date =
                    if (run.start > 0)
                        SimpleDateFormat("MMM d, HH:mm", locale).format(Date(run.start))
                    else "Unknown date"
                ActionButton(
                    "$date\n${run.title}" + if (run.recoveryAvailable) " (interrupted)" else ""
                ) {
                    onAction(Action.OpenRun(run.id))
                }
            }
            item(key = "feedback") { Status(state) }
            if (state.hasMoreRuns)
                item(key = "more") {
                    ActionButton("More runs", enabled = !state.working) {
                        onAction(Action.LoadMoreHistory)
                    }
                }
            item(key = "back") { ActionButton("Back") { onAction(Action.Back) } }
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
        Metric("MUSIC", MaterialTheme.typography.titleMedium, Blue, 20)
        if (state.player.isNotBlank()) {
            Metric(state.player, MaterialTheme.typography.bodySmall, Muted, 16, oneLine = true)
            Text(
                state.title.ifBlank { "No track information" },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            )
            Metric(state.artist, MaterialTheme.typography.bodySmall, Muted, 18, oneLine = true)
            BoxWithConstraints(Modifier.padding(top = 6.dp).fillMaxWidth()) {
                val compact = maxWidth < 173.dp
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (compact)
                        MusicButton(
                            if (state.playing) "Pause" else "Play",
                            state.canToggle,
                            Modifier.width(ControlWidth),
                        ) {
                            onMusic(MusicAction.TOGGLE)
                        }
                    Row(
                        Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MusicButton("Prev", state.canPrevious, Modifier.weight(1f)) {
                            onMusic(MusicAction.PREVIOUS)
                        }
                        if (!compact)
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
                }
            }
            Metric("Music on this watch", MaterialTheme.typography.bodySmall, Muted, 18)
            ActionButton("Back", narrow = true, click = back)
            ActionButton("Open player") { onMusic(MusicAction.OPEN_PLAYER) }
        } else {
            Metric(
                if (state.access) "Start music in your player" else "Control watch music",
                MaterialTheme.typography.titleLarge,
                height = 40,
            )
            Metric(
                if (state.access) "Return here for playback controls."
                else
                    "Optional notification access lets Pace Watch find music controls. Notifications are not read or stored.",
                MaterialTheme.typography.bodySmall,
                Muted,
                if (state.access) 40 else 76,
            )
            if (!state.access) ActionButton("Enable music controls") { onMusic(MusicAction.ACCESS) }
        }
        if (state.message.isNotBlank())
            Metric(state.message, MaterialTheme.typography.bodySmall, Amber, 48)
        ActionButton("Open Spotify") { onMusic(MusicAction.SPOTIFY) }
        ActionButton("Open YouTube Music") { onMusic(MusicAction.YOUTUBE_MUSIC) }
        Metric(
            "Choose playlists and downloads in your music app. Connect headphones to the watch for music and pace cues together.",
            MaterialTheme.typography.bodySmall,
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
            modifier.heightIn(min = ControlHeight).semantics {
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
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Plans(state: UiState, onAction: (Action) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = PageInset, vertical = 32.dp),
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
                Metric("UPCOMING WORKOUTS", MaterialTheme.typography.titleMedium, height = 32)
                Metric(
                    state.planFetchedAt?.let {
                        "Downloaded " + SimpleDateFormat("MMM d, HH:mm", locale).format(Date(it))
                    } ?: "Download freshness unknown",
                    MaterialTheme.typography.bodySmall,
                    Muted,
                    30,
                )
                if (state.plansRefreshing)
                    Metric("Refreshing workouts...", MaterialTheme.typography.bodySmall, Blue, 24)
                ActionButton(
                    "Refresh workouts",
                    enabled = state.canRefreshPlans && !state.plansRefreshing,
                ) {
                    onAction(Action.RefreshPlans)
                }
                if (!state.canRefreshPlans)
                    Metric(
                        "Connect Runna to refresh",
                        MaterialTheme.typography.bodySmall,
                        Muted,
                        24,
                    )
                Status(state)
                ActionButton("Free run") { onAction(Action.SelectPlan(null)) }
                if (state.plans.isEmpty())
                    Metric(
                        "No scheduled runs downloaded.",
                        MaterialTheme.typography.bodyMedium,
                        Muted,
                        48,
                    )
            }
            items(state.plans, key = { "workout:" + it.id }, contentType = { "workout" }) { plan ->
                ActionButton(
                    "${plan.date} ${plan.title}" + (if (plan.available) "" else " (unavailable)")
                ) {
                    onAction(Action.PreviewPlan(plan.id))
                }
                if (!plan.available && state.message == plan.reason)
                    Metric(plan.reason, MaterialTheme.typography.bodySmall, Amber, 40)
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
            contentPadding = PaddingValues(horizontal = PageInset, vertical = 32.dp),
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
                Metric(preview.title, MaterialTheme.typography.titleLarge, height = 32)
                if (preview.reason.isNotBlank() || preview.stages.isEmpty())
                    Metric(
                        preview.reason.ifBlank { "Workout details are unavailable" },
                        MaterialTheme.typography.bodyMedium,
                        Amber,
                        56,
                    )
                else {
                    Metric(
                        "${preview.stages.size} sections",
                        MaterialTheme.typography.bodyMedium,
                        Muted,
                        28,
                    )
                    Metric(
                        when {
                            preview.totalMeters != null ->
                                "Total ${RunText.distance(preview.totalMeters!!,state.preferences)}"
                            preview.totalSeconds != null ->
                                "Total ${RunText.duration((preview.totalSeconds!!*1000).toLong())}"
                            else ->
                                "Distance sections: ${RunText.distance(preview.knownMeters,state.preferences)}\nTimed sections: ${RunText.duration((preview.knownSeconds*1000).toLong())}"
                        },
                        MaterialTheme.typography.bodyMedium,
                        height = 48,
                    )
                    if (preview.totalMeters == null)
                        Metric(
                            "Total distance depends on your pace.",
                            MaterialTheme.typography.bodySmall,
                            Muted,
                            36,
                        )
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
                Metric(
                    "${index+1}. ${stage.title}",
                    MaterialTheme.typography.titleMedium,
                    height = 32,
                )
                Metric(
                    if (stage.meters > 0) RunText.distance(stage.meters, state.preferences)
                    else RunText.duration((stage.seconds * 1000).toLong()),
                    MaterialTheme.typography.bodyLarge,
                    height = 28,
                )
                Metric(
                    if (stage.slow == null && stage.fast == null) "No pace target"
                    else
                        RunText.target(
                            RecordingSnapshot(slow = stage.slow, fast = stage.fast),
                            state.preferences,
                        ),
                    MaterialTheme.typography.bodyMedium,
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
    Metric(title.uppercase(), MaterialTheme.typography.bodyMedium, Blue, 28)
    SettingSwitch("$title voice", state.preferences.cues.enabled(voice), !state.working) {
        onAction(Action.ToggleCue(voice))
    }
    SettingSwitch("$title vibration", state.preferences.cues.enabled(vibration), !state.working) {
        onAction(Action.ToggleCue(vibration))
    }
}

@Composable
private fun ColumnScope.CueSettingsPage(state: UiState, onAction: (Action) -> Unit) {
    val p = state.preferences
    val c = p.cues
    Metric("COACHING CUES", MaterialTheme.typography.titleMedium, height = 32)
    SettingSwitch("All voice", p.voice, !state.working) { onAction(Action.ToggleVoice) }
    Metric(
        "Voice master affects every category. Vibration is independent.",
        MaterialTheme.typography.bodySmall,
        Muted,
        48,
    )
    CueGroup("Pace", CueFlag.PACE_VOICE, CueFlag.PACE_VIBRATION, state, onAction)
    ActionButton("Repeat pace: ${c.paceRepeatSeconds}s") { onAction(Action.CyclePaceRepeat) }
    Metric(
        "Repeated guidance for sustained deviation. New deviations still need 8 seconds.",
        MaterialTheme.typography.bodySmall,
        Muted,
        56,
    )
    CueGroup("Section", CueFlag.SECTION_VOICE, CueFlag.SECTION_VIBRATION, state, onAction)
    SettingSwitch("Section countdown", p.countdown, !state.working) {
        onAction(Action.ToggleCountdown)
    }
    Metric(
        "Countdown currently applies to timed stages.",
        MaterialTheme.typography.bodySmall,
        Muted,
        40,
    )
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
    Metric(
        "Moving time only. Delayed or overlapping reminders are not replayed.",
        MaterialTheme.typography.bodySmall,
        Muted,
        48,
    )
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
        Metric(row.title, MaterialTheme.typography.titleMedium, height = 30)
        Metric(
            "${RunText.distance(row.distance,p)} | ${RunText.duration(row.moving)}",
            MaterialTheme.typography.bodyMedium,
            Muted,
            26,
        )
        Metric("AVERAGE PACE", MaterialTheme.typography.bodySmall, Muted, 16)
        Metric(
            "${RunText.pace(speed,p)} /${RunText.unit(p)}",
            MaterialTheme.typography.numeralMedium,
            height = 30,
        )
        val slow = row.slow
        val fast = row.fast
        if (slow != null || fast != null) {
            Metric(
                RunText.target(RecordingSnapshot(slow = row.slow, fast = row.fast), p),
                MaterialTheme.typography.bodySmall,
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
                MaterialTheme.typography.bodyMedium,
                if (speed == null) Muted
                else if (slow != null && speed < slow || fast != null && speed > fast) Amber
                else Lime,
                28,
            )
        } else Metric("No recorded pace target", MaterialTheme.typography.bodySmall, Muted, 24)
        Spacer(Modifier.height(12.dp))
    }
    ScreenScaffold(scrollState = list) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = PageInset, vertical = 32.dp),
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
                Box(Modifier.padding(horizontal = 16.dp)) {
                    Metric("SPLIT REVIEW", MaterialTheme.typography.titleMedium, height = 32)
                }
                if (review.notice.isNotBlank())
                    Metric(review.notice, MaterialTheme.typography.bodyMedium, Amber, 40)
                Metric("Sections / manual laps", MaterialTheme.typography.bodyMedium, Blue, 30)
            }
            if (review.splits.isEmpty())
                item {
                    Metric("No recorded splits", MaterialTheme.typography.bodyMedium, Muted, 36)
                }
            items(review.splits) { Split(it) }
            if (review.automatic.isNotEmpty()) {
                item { Metric("AUTOMATIC LAPS", MaterialTheme.typography.bodyMedium, Blue, 32) }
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
        Metric("RECORDED ROUTE", MaterialTheme.typography.titleMedium, height = 32)
        Metric("North up | GPS trace", MaterialTheme.typography.bodySmall, color = Muted)
        if (route.points.isNotEmpty()) {
            val routeColor = Blue
            val startColor = Lime
            val endColor = Coral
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
                    if (!b.breakBefore) drawLine(routeColor, at(a), at(b), 2.dp.toPx())
                }
                route.points.firstOrNull()?.let { drawCircle(startColor, 4.dp.toPx(), at(it)) }
                route.points.lastOrNull()?.let { drawCircle(endColor, 3.dp.toPx(), at(it)) }
            }
            Metric("${route.recordedPoints} GPS points", MaterialTheme.typography.bodyMedium)
            Metric(
                "First point green | last pink",
                MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        if (route.notice.isNotBlank())
            Metric(route.notice, MaterialTheme.typography.bodyMedium, color = Amber)
        ActionButton("Back to summary") { onAction(Action.Back) }
    }
}
