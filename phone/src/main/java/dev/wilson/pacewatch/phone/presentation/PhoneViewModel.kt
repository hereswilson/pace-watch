package dev.wilson.pacewatch.phone.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PhoneState(
    val backups: List<PhoneBackup> = emptyList(),
    val busy: Boolean = false,
    val more: Boolean = false,
    val message: String = "",
)

class PhoneViewModel(private val repository: PhoneBackupRepository) : ViewModel() {
    private val mutable = MutableStateFlow(PhoneState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var saving = false

    fun refresh(more: Boolean = false) {
        if (job?.isActive == true) return
        job =
            viewModelScope.launch {
                mutable.update { it.copy(busy = true) }
                try {
                    val page = repository.list(if (more) mutable.value.backups.size else 0)
                    mutable.update {
                        it.copy(
                            backups = if (more) it.backups + page else page,
                            more = page.size == 50,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice("Could not read phone backups")
                } finally {
                    mutable.update { it.copy(busy = false) }
                }
            }
    }

    fun notice(message: String) {
        mutable.update { it.copy(message = message) }
    }

    fun save(backup: PhoneBackup, format: BackupFormat, destination: String) {
        if (saving) return
        saving = true
        val previous = job
        job =
            viewModelScope.launch {
                try {
                    // A restored picker result can arrive during the initial backup refresh.
                    previous?.join()
                    mutable.update { it.copy(busy = true, message = "Saving document...") }
                    repository.save(backup, format, destination)
                    notice("Document saved. Your phone backup is retained.")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice(
                        "Could not finish saving. The destination may be incomplete; your phone backup is safe."
                    )
                } finally {
                    saving = false
                    mutable.update { it.copy(busy = false) }
                }
            }
    }
}
