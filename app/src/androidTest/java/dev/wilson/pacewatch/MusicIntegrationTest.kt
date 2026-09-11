package dev.wilson.pacewatch

import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.platform.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicIntegrationTest {
    @Test
    fun controlsRespectPlayerActionsAndMissingMetadata() {
        fun state(playing: Boolean, actions: Long) =
            PlaybackState.Builder()
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    0,
                    1f,
                )
                .setActions(actions)
                .build()
        val playOnly = musicSnapshot(state(false, PlaybackState.ACTION_PLAY), null, "Test player")
        assertTrue(playOnly.canToggle)
        assertFalse(playOnly.canNext)
        assertFalse(playOnly.canPrevious)
        assertEquals("", playOnly.title)
        assertFalse(musicSnapshot(state(true, PlaybackState.ACTION_PLAY), null, "Test").canToggle)
        val paused = musicSnapshot(state(false, PlaybackState.ACTION_PAUSE), null, "Test")
        assertFalse(paused.canToggle)
        val metadata =
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "A long running track")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Test artist")
                .build()
        val all =
            musicSnapshot(
                state(
                    true,
                    PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                ),
                metadata,
                "Test",
            )
        assertTrue(all.playing)
        assertTrue(all.canToggle)
        assertTrue(all.canNext)
        assertTrue(all.canPrevious)
        assertEquals("A long running track", all.title)
        assertEquals("Test artist", all.artist)
        assertFalse(musicSnapshot(null, null, "").canToggle)
    }

    @Test
    fun realMediaSessionReceivesCommandsAndUpdatesWithoutPolling() {
        val played = CountDownLatch(1)
        val next = CountDownLatch(1)
        var music: WatchMusic? = null
        var session: MediaSession? = null
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            try {
                activity.onActivity { host ->
                    val player = MediaSession(host, "Pace music test")
                    session = player
                    player.setCallback(
                        object : MediaSession.Callback() {
                            override fun onPlay() {
                                played.countDown()
                                player.setPlaybackState(
                                    PlaybackState.Builder()
                                        .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                                        .setActions(PlaybackState.ACTION_PAUSE)
                                        .build()
                                )
                            }

                            override fun onSkipToNext() {
                                next.countDown()
                            }
                        },
                        Handler(Looper.getMainLooper()),
                    )
                    player.setPlaybackState(
                        PlaybackState.Builder()
                            .setState(PlaybackState.STATE_PAUSED, 0, 1f)
                            .setActions(
                                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_SKIP_TO_NEXT
                            )
                            .build()
                    )
                    music = WatchMusic(host).also { it.refresh(listOf(player.controller)) }
                    music!!.act(MusicAction.NEXT)
                    music!!.act(MusicAction.TOGGLE)
                }
                assertTrue(played.await(3, TimeUnit.SECONDS))
                assertTrue(next.await(3, TimeUnit.SECONDS))
                runBlocking { withTimeout(3000) { music!!.state.first { it.playing } } }
                activity.onActivity {
                    assertTrue(music!!.state.value.playing)
                    assertFalse(music!!.state.value.canNext)
                    music!!.refresh(emptyList())
                    assertEquals("", music!!.state.value.player)
                }
            } finally {
                activity.onActivity {
                    music?.stop()
                    session?.release()
                }
            }
        }
    }

    @Test
    fun replacedCueCannotReleaseNewCueAndCleanupReleasesFocus() {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { host ->
                val focus =
                    CueAudioFocus(
                        host.getSystemService(AudioManager::class.java),
                        Handler(Looper.getMainLooper()),
                    ) {}
                try {
                    val first = focus.begin()
                    assertNotNull("Foreground activity should obtain audio focus", first)
                    val second = focus.begin()
                    assertNotNull(second)
                    assertNotEquals(first, second)
                    focus.finish(first)
                    assertEquals(second, focus.active)
                    focus.finish(second)
                    assertNull(focus.active)
                    assertNotNull(focus.begin())
                    focus.close()
                    assertNull(focus.active)
                } finally {
                    focus.close()
                }
            }
        }
    }
}
