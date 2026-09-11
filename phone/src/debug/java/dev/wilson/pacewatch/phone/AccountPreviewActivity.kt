package dev.wilson.pacewatch.phone

import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.delay

/** Synthetic-only screen review; never constructs an HTTP or secure-storage adapter. */
class AccountPreviewActivity : AccountActivity() {
    override val protectScreen = false

    override fun repository(): PhoneAccountRepository =
        object : PhoneAccountRepository {
            private var value = PhoneAccount()

            override suspend fun watches() =
                listOf(PhoneWatch("synthetic-watch", "Samsung test watch"))

            override suspend fun linkWatch(id: String): String {
                delay(600)
                return "Runna linked to Samsung test watch. The watch verified and saved the session."
            }

            override suspend fun current() = value

            override suspend fun signIn(email: String, password: CharArray): PhoneAccount {
                delay(800)
                if (email == "reject@example.com")
                    throw PhoneAccountFailure(PhoneAccountProblem.CREDENTIALS)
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
