package dev.wilson.pacewatch

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import dev.wilson.pacewatch.presentation.*
import dev.wilson.pacewatch.ui.PaceApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Composition root: wires platform permissions/lifecycle to the state holder and UI. */
open class MainActivity : ComponentActivity() {
    protected open fun dependencies() = appDependencies(this)

    protected open val previewAmbient
        get() = false

    protected open val previewMusic: dev.wilson.pacewatch.contracts.MusicState?
        get() = null

    protected open fun dispatchMusic(action: dev.wilson.pacewatch.contracts.MusicAction) {
        music.act(action)
    }

    protected open fun initialScreen(): Screen? = null

    private val graph by lazy { dependencies() }
    private val model: RunViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                RunViewModel(graph.recorder, graph.workouts, graph.connection, graph.readiness) as T
        }
    }
    private val music by lazy { dev.wilson.pacewatch.platform.WatchMusic(this) }
    private var ambient by mutableStateOf(false)
    private var clock by mutableStateOf("")

    private fun updateClock() {
        clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }

    private val observer by lazy {
        AmbientLifecycleObserver(
            this,
            object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                override fun onEnterAmbient(
                    ambientDetails: AmbientLifecycleObserver.AmbientDetails
                ) {
                    ambient = true
                    updateClock()
                }

                override fun onExitAmbient() {
                    ambient = false
                }

                override fun onUpdateAmbient() {
                    updateClock()
                }
            },
        )
    }
    // This host extends ComponentActivity, never FragmentActivity; the old transitive Fragment is
    // unused.
    @android.annotation.SuppressLint("InvalidFragmentVersionForActivityResult")
    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            model.dispatch(Action.Notice("Permissions updated. Tap Start run."))
        }

    protected open fun dispatch(action: Action) {
        if (
            action is Action.Start ||
                action is Action.Prepare ||
                action is Action.SelectPlan ||
                action is Action.UsePreview
        ) {
            if (
                android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED &&
                    dev.wilson.pacewatch.data.LocalSettings(this).claimNotificationPrompt()
            ) {
                permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                return
            }
            val needed =
                listOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACTIVITY_RECOGNITION,
                )
            val missing =
                needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                permissions.launch(missing.toTypedArray())
                return
            }
            val prompt = getSharedPreferences("optional-permissions", MODE_PRIVATE)
            if (
                checkSelfPermission(Manifest.permission.BODY_SENSORS) !=
                    PackageManager.PERMISSION_GRANTED && !prompt.getBoolean("heartAsked", false)
            ) {
                prompt.edit().putBoolean("heartAsked", true).apply()
                permissions.launch(arrayOf(Manifest.permission.BODY_SENSORS))
                return
            }
        }
        model.dispatch(action)
    }

    protected fun dispatchPreview(action: Action) {
        model.dispatch(action)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateClock()
        lifecycle.addObserver(observer)
        initialScreen()?.let { model.dispatch(Action.Navigate(it)) }
        if (intent.component?.className?.endsWith("RunnaConnectionActivity") == true)
            model.dispatch(Action.Navigate(Screen.CONNECTION))
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            BackHandler(enabled = state.screen != Screen.READY || state.confirmation != null) {
                if (state.live.id != null && state.confirmation == null) moveTaskToBack(true)
                else dispatch(Action.Back)
            }
            val musicState by music.state.collectAsStateWithLifecycle()
            PaceApp(
                state,
                ambient || previewAmbient,
                clock,
                ::dispatch,
                previewMusic ?: musicState,
                ::dispatchMusic,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        music.start()
    }

    override fun onStop() {
        model.dispatch(Action.CancelCueTest)
        music.stop()
        super.onStop()
        if (!isChangingConfigurations && !ambient && graph.recorder.state.value.id == null)
            graph.recorder.cancelPreparation()
    }

    override fun onDestroy() {
        lifecycle.removeObserver(observer)
        super.onDestroy()
    }
}
