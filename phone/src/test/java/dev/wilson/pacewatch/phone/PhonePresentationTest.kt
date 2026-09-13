package dev.wilson.pacewatch.phone

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.presentation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class PhonePresentationTest {
    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun cleanup() {
        Dispatchers.resetMain()
    }

    @Test
    fun saveOnlyClaimsSuccessAfterRepositoryFinishes() {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val repository =
            object : PhoneBackupRepository {
                override suspend fun list(offset: Int) = emptyList<PhoneBackup>()

                override suspend fun save(
                    backup: PhoneBackup,
                    format: BackupFormat,
                    destination: String,
                ) {
                    calls++
                    gate.await()
                }
            }
        val vm = PhoneViewModel(repository)
        val backup = PhoneBackup("id", "digest", "Run", 0, 0.0, 0)
        vm.save(backup, BackupFormat.TCX, "content://destination")
        vm.save(backup, BackupFormat.TCX, "content://destination")
        assertEquals(1, calls)
        assertTrue(vm.state.value.busy)
        assertFalse(vm.state.value.message.contains("Document saved"))
        gate.complete(Unit)
        assertFalse(vm.state.value.busy)
        assertTrue(vm.state.value.message.contains("Document saved"))
    }

    @Test
    fun restoredDocumentResultWaitsForInitialRefreshAndSavesExactlyOnce() {
        val refresh = CompletableDeferred<Unit>()
        val written = CompletableDeferred<Unit>()
        val backup = PhoneBackup("id", "digest", "Run", 0, 0.0, 0)
        var calls = 0
        val vm =
            PhoneViewModel(
                object : PhoneBackupRepository {
                    override suspend fun list(offset: Int): List<PhoneBackup> {
                        refresh.await()
                        return listOf(backup)
                    }

                    override suspend fun save(
                        backup: PhoneBackup,
                        format: BackupFormat,
                        destination: String,
                    ) {
                        assertEquals("content://chosen-document", destination)
                        calls++
                        written.await()
                    }
                }
            )
        vm.refresh()
        vm.save(backup, BackupFormat.TCX, "content://chosen-document")
        vm.save(backup, BackupFormat.TCX, "content://chosen-document")
        assertEquals(0, calls)
        refresh.complete(Unit)
        assertEquals("Restored document result must not be discarded by refresh", 1, calls)
        assertTrue(vm.state.value.busy)
        assertEquals(listOf(backup), vm.state.value.backups)
        written.complete(Unit)
        assertFalse(vm.state.value.busy)
        assertTrue(vm.state.value.message.contains("Document saved"))
    }

    @Test
    fun failedDestinationDoesNotClaimSuccess() {
        val vm =
            PhoneViewModel(
                object : PhoneBackupRepository {
                    override suspend fun list(offset: Int) = emptyList<PhoneBackup>()

                    override suspend fun save(
                        backup: PhoneBackup,
                        format: BackupFormat,
                        destination: String,
                    ) {
                        error("provider failed")
                    }
                }
            )
        vm.save(
            PhoneBackup("id", "digest", "Run", 0, 0.0, 0),
            BackupFormat.ZIP,
            "content://destination",
        )
        assertTrue(vm.state.value.message.contains("phone backup is safe"))
        assertFalse(vm.state.value.busy)
    }
}
