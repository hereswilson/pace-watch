package dev.wilson.pacewatch.phone

import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** Synthetic-only screen review; never constructs an HTTP or secure-storage adapter. */
class AccountPreviewActivity : AccountActivity() {
    override val protectScreen = false

    override fun repository(): PhoneAccountRepository =
        object : PhoneAccountRepository {
            private var value = PhoneAccount()
            private var discoveries = 0
            private var links = 0

            override suspend fun watches(): List<PhoneWatch> {
                if (intent.getStringExtra("scenario") == "link-recovery") {
                    when (++discoveries) {
                        1 -> return emptyList()
                        2 -> throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
                    }
                }
                return listOf(PhoneWatch("synthetic-watch", "Samsung test watch"))
            }

            override suspend fun linkWatch(id: String): String {
                if (intent.getStringExtra("scenario") == "link-recovery") {
                    when (++links) {
                        1 -> throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
                        2 -> awaitCancellation()
                    }
                }
                delay(600)
                return "Runna linked to Samsung test watch. The watch verified and saved the session."
            }

            override suspend fun current() = value

            override suspend fun signIn(email: String, password: CharArray): PhoneAccount {
                if (email == "wait@example.com") awaitCancellation()
                delay(800)
                if (email == "offline@example.com")
                    throw PhoneAccountFailure(PhoneAccountProblem.NETWORK)
                if (email == "reject@example.com")
                    throw PhoneAccountFailure(PhoneAccountProblem.CREDENTIALS)
                PhoneAccountProblem.entries
                    .firstOrNull { email == "failure-${it.name.lowercase()}@example.com" }
                    ?.let { throw PhoneAccountFailure(it) }
                if (email.isBlank() || password.isEmpty())
                    throw PhoneAccountFailure(PhoneAccountProblem.INPUT)
                value = PhoneAccount(true, 1789100000000)
                return value
            }

            override suspend fun check(): PhoneAccount {
                delay(300)
                return value
            }

            override suspend fun signOut() {
                value = PhoneAccount()
            }
        }
}
