package dev.wilson.pacewatch.phone.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.wilson.pacewatch.contracts.*
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Private phone session; never placed in backups, preferences, activity extras or log messages. */
internal class PhoneAccountStore(
    context: Context,
    private val auth: RunnaPasswordAuth = RunnaPasswordAuth(),
) : PhoneAccountRepository {
    companion object {
        private val lock = Mutex()
        private const val ALIAS = "pacewatch.phone.runna.v1"
    }

    private val sender = PhoneAccountSender(context)
    private val storage = AtomicFile(File(context.noBackupFilesDir, "runna-account.enc"))

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let {
            return it
        }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }
            .generateKey()
    }

    private fun load(): Pair<PhoneRunnaSession, Long>? {
        if (!storage.baseFile.exists()) return null
        require(storage.baseFile.length() in 29..131072)
        val bytes = storage.readFully()
        require(bytes.size in 29..131072)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(false),
            GCMParameterSpec(128, bytes.copyOfRange(0, 12)),
        )
        cipher.updateAAD(ALIAS.toByteArray())
        val data =
            JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        val checked = data.getLong("checkedAt")
        require(checked > 0)
        return RunnaPasswordAuth.session(
            data.get("idToken") as String,
            data.get("refreshToken") as String,
        ) to checked
    }

    private fun save(session: PhoneRunnaSession, checkedAt: Long) {
        val bytes =
            JSONObject()
                .put("idToken", session.idToken)
                .put("refreshToken", session.refreshToken)
                .put("checkedAt", checkedAt)
                .toString()
                .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(ALIAS.toByteArray())
        val encrypted = cipher.iv + cipher.doFinal(bytes)
        val stream = storage.startWrite()
        try {
            stream.write(encrypted)
            storage.finishWrite(stream)
        } catch (e: Exception) {
            storage.failWrite(stream)
            throw e
        }
    }

    private suspend fun <T> access(action: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PhoneAccountFailure) {
                    throw e
                } catch (e: SignInFailure) {
                    throw PhoneAccountFailure(PhoneAccountProblem.valueOf(e.problem.name))
                } catch (_: Exception) {
                    throw PhoneAccountFailure(PhoneAccountProblem.STORAGE)
                }
            }
        }

    override suspend fun current(): PhoneAccount = access {
        load()?.let { PhoneAccount(true, it.second) } ?: PhoneAccount()
    }

    override suspend fun signIn(email: String, password: CharArray): PhoneAccount = access {
        val session = auth.signIn(email, password)
        auth.verify(session)
        currentCoroutineContext().ensureActive()
        val checked = System.currentTimeMillis()
        save(session, checked)
        PhoneAccount(true, checked)
    }

    override suspend fun check(): PhoneAccount = access {
        val stored = load() ?: throw PhoneAccountFailure(PhoneAccountProblem.CREDENTIALS)
        val renewed = auth.renew(stored.first)
        auth.verify(renewed)
        currentCoroutineContext().ensureActive()
        val checked = System.currentTimeMillis()
        save(renewed, checked)
        PhoneAccount(true, checked)
    }

    override suspend fun watches() = sender.watches()

    override suspend fun linkWatch(id: String): String = access {
        val stored = load() ?: throw PhoneAccountFailure(PhoneAccountProblem.CREDENTIALS)
        val session = auth.renew(stored.first)
        auth.verify(session)
        currentCoroutineContext().ensureActive()
        save(session, System.currentTimeMillis())
        sender.send(
            id,
            JSONObject()
                .put("issuer", RunnaPasswordAuth.ISSUER)
                .put("clientId", RunnaPasswordAuth.CLIENT)
                .put("idToken", session.idToken)
                .put("refreshToken", session.refreshToken),
        )
    }

    override suspend fun signOut(): Unit = access {
        // Local only: does not revoke the user's other Runna sessions.
        storage.delete()
        check(!storage.baseFile.exists())
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(ALIAS)
        }
    }
}
