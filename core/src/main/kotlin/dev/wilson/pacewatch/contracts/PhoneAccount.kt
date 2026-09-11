package dev.wilson.pacewatch.contracts

/** A saved, previously verified account; connected does not imply live network or watch linking. */
data class PhoneAccount(val connected: Boolean = false, val checkedAt: Long = 0)

enum class PhoneAccountProblem {
    INPUT,
    CREDENTIALS,
    ADDITIONAL_STEP,
    TRY_LATER,
    NETWORK,
    SERVICE,
    INVALID_RESPONSE,
    STORAGE,
    LINK_UNCONFIRMED,
}

class PhoneAccountFailure(val problem: PhoneAccountProblem) : Exception(problem.name)

data class PhoneWatch(val id: String, val name: String)

interface PhoneAccountRepository {
    suspend fun watches(): List<PhoneWatch> = emptyList()

    suspend fun linkWatch(id: String): String =
        throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)

    suspend fun current(): PhoneAccount

    suspend fun signIn(email: String, password: CharArray): PhoneAccount

    suspend fun check(): PhoneAccount

    suspend fun signOut()
}
