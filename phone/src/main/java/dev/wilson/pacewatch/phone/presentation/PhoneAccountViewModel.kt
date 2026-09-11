package dev.wilson.pacewatch.phone.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PhoneAccountState(
    val account: PhoneAccount = PhoneAccount(),
    val busy: Boolean = false,
    val message: String = "",
    val problem: PhoneAccountProblem? = null,
    val watches: List<PhoneWatch> = emptyList(),
    val linking: Boolean = false,
)

class PhoneAccountViewModel(private val repository: PhoneAccountRepository) : ViewModel() {
    private val mutable = MutableStateFlow(PhoneAccountState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var revision = 0

    init {
        operation { mutable.update { it.copy(account = repository.current()) } }
    }

    private fun operation(replace: Boolean = false, action: suspend () -> Unit) {
        val previous = job
        if (previous?.isActive == true && !replace) return
        val generation = ++revision
        if (replace) previous?.cancel()
        mutable.update { it.copy(busy = true, problem = null, message = "") }
        job =
            viewModelScope.launch {
                try {
                    if (replace) previous?.join()
                    mutable.update { it.copy(busy = true) }
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PhoneAccountFailure) {
                    if (generation == revision) mutable.update { it.copy(problem = e.problem) }
                } catch (_: Exception) {
                    if (generation == revision)
                        mutable.update { it.copy(problem = PhoneAccountProblem.SERVICE) }
                } finally {
                    if (generation == revision) mutable.update { it.copy(busy = false) }
                }
            }
    }

    /**
     * Ownership of the input array transfers here; it is erased after completion or cancellation.
     */
    fun signIn(email: String, password: CharArray) {
        if (job?.isActive == true) {
            password.fill('\u0000')
            return
        }
        operation {
            try {
                val account = repository.signIn(email, password)
                currentCoroutineContext().ensureActive()
                mutable.update {
                    it.copy(
                        account = account,
                        message = "Runna account verified and saved on this phone.",
                    )
                }
            } finally {
                password.fill('\u0000')
            }
        }
        job?.invokeOnCompletion { password.fill('\u0000') }
    }

    fun check() {
        operation {
            val account = repository.check()
            currentCoroutineContext().ensureActive()
            mutable.update { it.copy(account = account, message = "Connection verified.") }
        }
    }

    fun findWatches() {
        operation {
            val watches = repository.watches()
            currentCoroutineContext().ensureActive()
            mutable.update {
                it.copy(
                    watches = watches,
                    message =
                        if (watches.isEmpty())
                            "No watch is ready. On your watch, choose Runna connection > Receive from phone, then Find watch again."
                        else "Choose the watch you want to link.",
                )
            }
        }
    }

    fun linkWatch(target: PhoneWatch) {
        if (!mutable.value.account.connected || target !in mutable.value.watches) return
        operation {
            mutable.update { it.copy(linking = true) }
            try {
                val result = repository.linkWatch(target.id)
                currentCoroutineContext().ensureActive()
                mutable.update { it.copy(message = result, watches = emptyList()) }
            } finally {
                mutable.update { it.copy(linking = false) }
            }
        }
    }

    fun cancel() {
        val wasLinking = mutable.value.linking
        operation(replace = true) {
            mutable.update {
                it.copy(
                    account = repository.current(),
                    message =
                        if (wasLinking)
                            "Request cancelled. A transfer already sent may still finish; check the watch."
                        else "Cancelled.",
                    linking = false,
                )
            }
        }
    }

    fun signOut() {
        operation(replace = true) {
            repository.signOut()
            mutable.update {
                it.copy(
                    account = PhoneAccount(),
                    message = "Signed out on this phone.",
                    watches = emptyList(),
                    linking = false,
                )
            }
        }
    }
}
