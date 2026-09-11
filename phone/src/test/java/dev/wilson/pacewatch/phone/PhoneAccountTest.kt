package dev.wilson.pacewatch.phone

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.presentation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneAccountTest {
    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun cleanup() {
        Dispatchers.resetMain()
    }

    private class Fake : PhoneAccountRepository {
        var value = PhoneAccount()
        var calls = 0
        var gate = CompletableDeferred<Unit>()
        var failure: Exception? = null
        var ignoreCancellation = false
        var links = 0
        val linkGate = CompletableDeferred<Unit>()

        override suspend fun watches() = listOf(PhoneWatch("watch", "Test watch"))

        override suspend fun linkWatch(id: String): String {
            links++
            linkGate.await()
            return "Watch confirmed storage"
        }

        override suspend fun current() = value

        override suspend fun signIn(email: String, password: CharArray): PhoneAccount {
            calls++
            if (ignoreCancellation) withContext(NonCancellable) { gate.await() } else gate.await()
            failure?.let { throw it }
            value = PhoneAccount(true, 1234)
            return value
        }

        override suspend fun check() = value

        override suspend fun signOut() {
            value = PhoneAccount()
        }
    }

    @Test
    fun loginCoalescesAndNeverPutsCredentialsInState() {
        val repo = Fake()
        val vm = PhoneAccountViewModel(repo)
        val password = "secret-one".toCharArray()
        val duplicate = "secret-two".toCharArray()
        vm.signIn("me@example.com", password)
        vm.signIn("me@example.com", duplicate)
        assertEquals(1, repo.calls)
        assertTrue(duplicate.all { it == '\u0000' })
        assertFalse(vm.state.value.account.connected)
        repo.gate.complete(Unit)
        assertTrue(vm.state.value.account.connected)
        assertFalse(vm.state.value.busy)
        assertTrue(password.all { it == '\u0000' })
        assertFalse(vm.state.value.toString().contains("secret"))
    }

    @Test
    fun errorsRetainPriorAccountAndErasePassword() {
        val repo = Fake()
        repo.value = PhoneAccount(true, 100)
        repo.failure = PhoneAccountFailure(PhoneAccountProblem.CREDENTIALS)
        val vm = PhoneAccountViewModel(repo)
        val password = "secret".toCharArray()
        vm.signIn("me@example.com", password)
        repo.gate.complete(Unit)
        assertTrue(vm.state.value.account.connected)
        assertEquals(PhoneAccountProblem.CREDENTIALS, vm.state.value.problem)
        assertTrue(password.all { it == '\u0000' })
    }

    @Test
    fun signOutCancelsPendingLoginAndCannotBeReversedByLateResult() {
        val repo = Fake()
        val vm = PhoneAccountViewModel(repo)
        val password = "secret".toCharArray()
        vm.signIn("me@example.com", password)
        vm.signOut()
        repo.gate.complete(Unit)
        assertFalse(vm.state.value.account.connected)
        assertFalse(vm.state.value.busy)
        assertTrue(password.all { it == '\u0000' })
        assertEquals("Signed out on this phone.", vm.state.value.message)
    }

    @Test
    fun cancelErasesInputAndRestoresStoredStatus() {
        val repo = Fake()
        val vm = PhoneAccountViewModel(repo)
        val password = "secret".toCharArray()
        vm.signIn("me@example.com", password)
        vm.cancel()
        assertTrue(password.all { it == '\u0000' })
        assertFalse(vm.state.value.busy)
        assertFalse(vm.state.value.account.connected)
    }

    @Test
    fun signOutWaitsForCancelledOperationWithoutAcceptingItsLateSuccess() {
        val repo = Fake()
        repo.ignoreCancellation = true
        val vm = PhoneAccountViewModel(repo)
        val password = "secret".toCharArray()
        vm.signIn("me@example.com", password)
        vm.signOut()
        assertTrue(vm.state.value.busy)
        assertFalse(vm.state.value.account.connected)
        repo.gate.complete(Unit)
        assertFalse(vm.state.value.busy)
        assertFalse(vm.state.value.account.connected)
        assertFalse(repo.value.connected)
        assertTrue(password.all { it == '\u0000' })
    }

    @Test
    fun watchLinkRequiresDiscoveredTargetAndConfirmedReceipt() {
        val repo = Fake()
        repo.value = PhoneAccount(true, 100)
        val vm = PhoneAccountViewModel(repo)
        val target = PhoneWatch("watch", "Test watch")
        vm.linkWatch(target)
        assertEquals(0, repo.links)
        vm.findWatches()
        vm.linkWatch(target)
        vm.linkWatch(target)
        assertEquals(1, repo.links)
        assertTrue(vm.state.value.busy)
        assertTrue(vm.state.value.linking)
        assertFalse(vm.state.value.message.contains("confirmed"))
        repo.linkGate.complete(Unit)
        assertEquals("Watch confirmed storage", vm.state.value.message)
        assertTrue(vm.state.value.watches.isEmpty())
    }

    @Test
    fun cancelledWatchLinkDoesNotClaimSuccess() {
        val repo = Fake()
        repo.value = PhoneAccount(true, 100)
        val vm = PhoneAccountViewModel(repo)
        vm.findWatches()
        vm.linkWatch(PhoneWatch("watch", "Test watch"))
        vm.cancel()
        repo.linkGate.complete(Unit)
        assertTrue(vm.state.value.message.contains("check the watch"))
        assertFalse(vm.state.value.linking)
        assertFalse(vm.state.value.message.contains("confirmed storage"))
    }
}
