package dev.wilson.pacewatch.platform

import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// The system requires notification access to discover media sessions. We never read,
// retain, or forward notifications; this service deliberately has no notification callbacks.
class MusicAccessService : NotificationListenerService()

/** Activity-scoped observer. No polling, playback ownership, network, or stored metadata. */
class WatchMusic(private val activity: Activity) {
    private val manager = activity.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(activity, MusicAccessService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val mutable = MutableStateFlow(MusicState())
    val state = mutable.asStateFlow()
    private var controller: MediaController? = null
    private var listening = false
    private val changes = MediaSessionManager.OnActiveSessionsChangedListener {
        refresh(it.orEmpty())
    }
    private val callback =
        object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = publish()

            override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

            override fun onSessionDestroyed() {
                stop()
                start()
            }
        }

    fun start() {
        stop()
        val allowed =
            activity
                .getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(component)
        mutable.value = MusicState(access = allowed)
        if (!allowed) return
        try {
            manager.addOnActiveSessionsChangedListener(changes, component, handler)
            listening = true
            refresh(manager.getActiveSessions(component))
        } catch (_: SecurityException) {
            denied()
        }
    }

    fun stop() {
        if (listening) manager.removeOnActiveSessionsChangedListener(changes)
        listening = false
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun denied() {
        stop()
        mutable.value =
            MusicState(message = "Music access is unavailable. Open your player instead.")
    }

    internal fun refresh(sessions: List<MediaController>) {
        val next =
            sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: sessions.firstOrNull { it.sessionToken == controller?.sessionToken }
                ?: sessions.firstOrNull()
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            next?.registerCallback(callback, handler)
        }
        publish()
    }

    private fun publish() {
        try {
            val c = controller
            val label =
                c?.let {
                        runCatching {
                                activity.packageManager
                                    .getApplicationLabel(
                                        activity.packageManager.getApplicationInfo(
                                            it.packageName,
                                            0,
                                        )
                                    )
                                    .toString()
                            }
                            .getOrDefault(it.packageName)
                    }
                    .orEmpty()
            mutable.value = musicSnapshot(c?.playbackState, c?.metadata, label)
        } catch (_: SecurityException) {
            denied()
        }
    }

    fun act(action: MusicAction) {
        try {
            val c = controller
            val s = state.value
            when (action) {
                MusicAction.ACCESS ->
                    open(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                        "This watch has no notification-access screen. Open your music player instead.",
                    )
                MusicAction.SPOTIFY -> launch("com.spotify.music")
                MusicAction.YOUTUBE_MUSIC -> launch("com.google.android.apps.youtube.music")
                MusicAction.OPEN_PLAYER -> {
                    val pending = c?.sessionActivity
                    if (pending != null) pending.send() else if (c != null) launch(c.packageName)
                }
                MusicAction.TOGGLE ->
                    if (s.canToggle) {
                        if (s.playing) c?.transportControls?.pause()
                        else c?.transportControls?.play()
                    }
                MusicAction.PREVIOUS -> if (s.canPrevious) c?.transportControls?.skipToPrevious()
                MusicAction.NEXT -> if (s.canNext) c?.transportControls?.skipToNext()
            }
        } catch (_: SecurityException) {
            denied()
        } catch (_: Exception) {
            mutable.value =
                state.value.copy(message = "Player unavailable. Open the music app and try again.")
        }
    }

    private fun launch(packageName: String) {
        val intent = activity.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null)
            mutable.value =
                state.value.copy(
                    message = "Install this music app from the watch Play Store first."
                )
        else open(intent, "This player could not be opened.")
    }

    private fun open(intent: Intent, failure: String) {
        try {
            activity.startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            mutable.value = state.value.copy(message = failure)
        }
    }
}

internal fun musicSnapshot(
    playback: PlaybackState?,
    metadata: MediaMetadata?,
    label: String,
): MusicState {
    val playing =
        playback?.state in
            setOf(
                PlaybackState.STATE_PLAYING,
                PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_CONNECTING,
            )
    val actions = playback?.actions ?: 0L
    fun supports(action: Long) = actions and action != 0L
    return MusicState(
        access = true,
        player = label,
        title =
            metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
        artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
        playing = playing,
        canToggle =
            supports(PlaybackState.ACTION_PLAY_PAUSE) ||
                supports(if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY),
        canPrevious = supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
        canNext = supports(PlaybackState.ACTION_SKIP_TO_NEXT),
    )
}
