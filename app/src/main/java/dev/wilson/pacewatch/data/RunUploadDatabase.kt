package dev.wilson.pacewatch.data

import androidx.room.*

/**
 * Independent delivery ledger; deleting a local recording must not erase duplicate-prevention
 * history.
 */
@Entity(tableName = "run_uploads", indices = [Index(value = ["phase", "id"])])
internal data class RunUploadRow(
    @PrimaryKey val id: String,
    val subject: String,
    val workoutId: String,
    val start: Long,
    val moving: Long,
    val distance: Double,
    val size: Long,
    val sha256: String,
    val md5: String,
    val phase: String = "queued",
    val attempts: Int = 0,
    val checks: Int = 0,
    val problem: String = "",
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun identity() = UploadIdentity(id, workoutId, start, moving, distance)
}

@Dao
internal interface RunUploadDao {
    @Query("SELECT * FROM run_uploads WHERE id=:id") fun get(id: String): RunUploadRow?

    @Query("SELECT * FROM run_uploads WHERE id=:id")
    fun observe(id: String): kotlinx.coroutines.flow.Flow<RunUploadRow?>

    @Insert(onConflict = OnConflictStrategy.ABORT) fun insert(row: RunUploadRow)

    @Update fun update(row: RunUploadRow): Int

    @Query(
        "SELECT id FROM run_uploads WHERE phase IN ('queued','uploading','checking') AND id>:after ORDER BY id LIMIT :limit"
    )
    fun pending(after: String, limit: Int): List<String>
}

@Database(entities = [RunUploadRow::class], version = 1, exportSchema = true)
internal abstract class RunUploadDatabase : RoomDatabase() {
    abstract fun uploads(): RunUploadDao
}

internal fun openRunUploadDatabase(
    context: android.content.Context,
    name: String,
): RunUploadDatabase =
    Room.databaseBuilder(context.applicationContext, RunUploadDatabase::class.java, name)
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA synchronous=FULL")
                }
            }
        )
        .build()
