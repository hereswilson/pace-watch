package dev.wilson.pacewatch.data

import androidx.room.*

@Entity(tableName = "recorded_runs", indices = [Index(value = ["updatedAt", "id"])])
data class RecordedRun(
    @PrimaryKey val id: String,
    val start: Long,
    val updatedAt: Long,
    val title: String,
    val distance: Double,
    val moving: Long,
    val averageSpeed: Double,
    val biometrics: String,
    val envelope: String,
    val openLap: String?,
    val state: String,
    val revision: Long,
    val pointCount: Int,
    val heartCount: Int,
    val cadenceCount: Int,
    val legacy: Boolean = false,
    val signature: String = "",
    val readable: Boolean = true,
)

@Entity(
    tableName = "recorded_samples",
    primaryKeys = ["runId", "kind", "sequence"],
    foreignKeys =
        [
            ForeignKey(
                entity = RecordedRun::class,
                parentColumns = ["id"],
                childColumns = ["runId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class RecordedSample(val runId: String, val kind: Int, val sequence: Int, val json: String)

data class RunListing(
    val id: String,
    val start: Long,
    val updatedAt: Long,
    val title: String,
    val distance: Double,
    val moving: Long,
    val averageSpeed: Double,
    val biometrics: String,
    val state: String,
    val readable: Boolean,
)

data class RunIdentity(
    val id: String,
    val legacy: Boolean,
    val signature: String,
    val state: String,
)

data class RecordingBatch(
    val run: RecordedRun,
    val samples: List<RecordedSample>,
    val baseRevision: Long,
    val basePoints: Int,
    val baseHearts: Int,
    val baseCadence: Int,
)

@Dao
abstract class RecordingDao {
    @Query("SELECT * FROM recorded_runs WHERE id=:id") abstract fun run(id: String): RecordedRun?

    @Query("SELECT id,legacy,signature,state FROM recorded_runs")
    abstract fun identities(): List<RunIdentity>

    @Query(
        "SELECT id,start,updatedAt,title,distance,moving,averageSpeed,biometrics,state,readable FROM recorded_runs WHERE state!='deleting' ORDER BY updatedAt DESC,id DESC LIMIT :limit OFFSET :offset"
    )
    abstract fun history(offset: Int, limit: Int): List<RunListing>

    @Query(
        "SELECT * FROM recorded_samples WHERE runId=:id AND kind=:kind AND sequence>:after ORDER BY sequence LIMIT :limit"
    )
    abstract fun samples(id: String, kind: Int, after: Int, limit: Int): List<RecordedSample>

    @Insert(onConflict = OnConflictStrategy.ABORT) abstract fun insert(run: RecordedRun)

    @Update abstract fun update(run: RecordedRun)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertSamples(samples: List<RecordedSample>)

    @Query("UPDATE recorded_runs SET state=:state WHERE id=:id")
    abstract fun state(id: String, state: String)

    @Query("DELETE FROM recorded_runs WHERE id=:id") abstract fun delete(id: String)

    @Query("SELECT COUNT(*) FROM recorded_samples WHERE runId=:id")
    abstract fun sampleCount(id: String): Int

    /**
     * Metadata and its exact sample suffix commit together. Retries of a revision are idempotent.
     */
    @Transaction
    open fun append(batch: RecordingBatch) {
        val old = run(batch.run.id)
        if (old != null && batch.run.revision <= old.revision) return
        check(old == null || old.state == "recording") { "Recording is already sealed" }
        check((old?.revision ?: 0) == batch.baseRevision) { "Out-of-order recording batch" }
        check(
            (old?.pointCount ?: 0) == batch.basePoints &&
                (old?.heartCount ?: 0) == batch.baseHearts &&
                (old?.cadenceCount ?: 0) == batch.baseCadence
        )
        check(batch.run.revision == batch.baseRevision + 1)
        for ((kind, counts) in
            listOf(
                    batch.basePoints to batch.run.pointCount,
                    batch.baseHearts to batch.run.heartCount,
                    batch.baseCadence to batch.run.cadenceCount,
                )
                .withIndex()) {
            val rows = batch.samples.filter { it.kind == kind }
            check(rows.size == counts.second - counts.first)
            rows.forEachIndexed { i, row ->
                check(row.runId == batch.run.id && row.sequence == counts.first + i)
            }
        }
        check(batch.samples.all { it.kind in 0..2 })
        if (old == null) insert(batch.run) else update(batch.run)
        insertSamples(batch.samples)
    }
}

@Database(entities = [RecordedRun::class, RecordedSample::class], version = 1, exportSchema = true)
abstract class RecordingDatabase : RoomDatabase() {
    abstract fun recordings(): RecordingDao
}
