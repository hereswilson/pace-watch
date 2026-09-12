package dev.wilson.pacewatch.phone

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.*
import androidx.work.WorkManager
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.data.PhoneStore
import dev.wilson.pacewatch.phone.platform.BackupListener
import dev.wilson.pacewatch.phone.presentation.*
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** Composition host owns Android document destinations; presentation only sees contract values. */
class MainActivity : ComponentActivity() {
    private lateinit var model: PhoneViewModel
    private lateinit var content: LinearLayout
    private var pending: Pair<PhoneBackup, BackupFormat>? = null
    private val createDocument =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data
            val selection = pending
            pending = null
            if (result.resultCode == RESULT_OK && uri != null && selection != null)
                model.save(selection.first, selection.second, uri.toString())
            else if (selection != null) model.notice("Save cancelled. Phone backup retained.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        pending =
            savedInstanceState?.let { bundle ->
                bundle.getString("id")?.let { id ->
                    PhoneBackup(
                        id,
                        bundle.getString("digest")!!,
                        bundle.getString("title").orEmpty(),
                        bundle.getLong("start"),
                        bundle.getDouble("distance"),
                        bundle.getLong("moving"),
                    ) to BackupFormat.valueOf(bundle.getString("format")!!)
                }
            }
        model =
            ViewModelProvider(
                this,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(c: Class<T>) =
                        PhoneViewModel(PhoneStore(applicationContext)) as T
                },
            )[PhoneViewModel::class.java]
        content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(40), dp(24), dp(32))
            }
        setInsetContent(
            ScrollView(this).apply {
                isFillViewport = true
                setBackgroundColor(Color.rgb(15, 19, 23))
                addView(content)
            }
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect { render(it) } }
        }
        WorkManager.getInstance(this)
            .getWorkInfosForUniqueWorkLiveData(BackupListener.WORK)
            .observe(this) { work ->
                val latest = work.maxByOrNull { it.outputData.getLong("completedAt", 0) }
                if (work.none { !it.state.isFinished } && latest?.state?.isFinished == true) {
                    model.refresh()
                    latest.outputData.getString("message")?.let { model.notice(it) }
                }
            }
        model.refresh()
        BackupListener.schedule(this)
    }

    override fun onSaveInstanceState(out: Bundle) {
        pending?.let { (b, f) ->
            out.putString("id", b.id)
            out.putString("digest", b.digest)
            out.putString("title", b.title)
            out.putLong("start", b.start)
            out.putDouble("distance", b.distance)
            out.putLong("moving", b.moving)
            out.putString("format", f.name)
        }
        super.onSaveInstanceState(out)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun text(
        value: String,
        size: Float,
        color: Int = Color.WHITE,
        heading: Boolean = false,
    ) {
        content.addView(
            TextView(this).apply {
                text = value
                textSize = size
                isAccessibilityHeading = heading
                setTextColor(color)
                setPadding(0, dp(8), 0, dp(8))
            }
        )
    }

    private fun button(title: String, enabled: Boolean = true, action: () -> Unit) {
        content.addView(
            Button(this).apply {
                text = title
                isAllCaps = false
                isEnabled = enabled
                minHeight = dp(52)
                setOnClickListener { action() }
            },
            LinearLayout.LayoutParams(-1, -2),
        )
    }

    private fun render(state: PhoneState) {
        content.removeAllViews()
        text("Pace Watch", 28f, heading = true)
        text("Your runs, backed up on this phone", 16f, Color.rgb(180, 196, 205))
        text(
            "On your watch, open a saved run and choose Send to phone. Keep both devices paired. Receipt confirms local storage here; it does not upload to Runna.",
            15f,
        )
        button("Runna account") {
            startActivity(android.content.Intent(this, AccountActivity::class.java))
        }
        button("Check for watch transfers", !state.busy) {
            BackupListener.schedule(this)
            model.refresh()
            model.notice("Checking for queued watch transfers…")
        }
        if (state.busy) text("Working…", 16f)
        if (state.message.isNotBlank()) text(state.message, 16f, Color.rgb(182, 239, 143))
        if (state.backups.isEmpty()) text("No phone backups yet", 20f)
        for (backup in state.backups) {
            content.addView(
                View(this).apply { setBackgroundColor(Color.DKGRAY) },
                LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(24) },
            )
            text(backup.title, 22f, heading = true)
            text(
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(backup.start)),
                14f,
            )
            text(
                "${"%.2f".format(backup.distance/1000)} km • ${backup.moving/60000} min moving",
                16f,
            )
            button("Save TCX", !state.busy) { choose(backup, BackupFormat.TCX) }
            button("Save full backup ZIP", !state.busy) { choose(backup, BackupFormat.ZIP) }
        }
        if (state.more) button("More backups", !state.busy) { model.refresh(true) }
    }

    private fun choose(backup: PhoneBackup, format: BackupFormat) {
        pending = backup to format
        createDocument.launch(
            android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                type = format.mime
                putExtra(
                    android.content.Intent.EXTRA_TITLE,
                    "pace-watch-${backup.id}.${format.extension}",
                )
            }
        )
    }
}
