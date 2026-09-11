package dev.wilson.pacewatch.contracts

data class PhoneBackup(
    val id: String,
    val digest: String,
    val title: String,
    val start: Long,
    val distance: Double,
    val moving: Long,
)

enum class BackupFormat(val extension: String, val mime: String) {
    TCX("tcx", "application/vnd.garmin.tcx+xml"),
    ZIP("zip", "application/zip"),
}

interface PhoneBackupRepository {
    suspend fun list(offset: Int): List<PhoneBackup>

    suspend fun save(backup: PhoneBackup, format: BackupFormat, destination: String)
}
