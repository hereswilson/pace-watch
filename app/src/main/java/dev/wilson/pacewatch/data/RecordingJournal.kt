package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.domain.RunSession
import org.json.JSONArray

/**
 * Recorder-thread cursor: captures only uncommitted samples and advances only after a successful
 * transaction.
 */
class RecordingJournal(private val session: RunSession) {
    private var revision = 0L
    private var points = 0
    private var hearts = 0
    private var cadence = 0

    fun capture(at: Long, batteryStart: Double, batteryEnd: Double): RecordingBatch {
        val s = session
        val header = s.envelope(at, batteryStart, batteryEnd, includeSamples = false)
        val summary = header.getJSONObject("workout").getJSONObject("summary")
        val bio = s.metricsReport(at).toString()
        val rows = ArrayList<RecordedSample>()
        for (i in points - s.pointOffset until s.points.length()) rows.add(
            RecordedSample(s.id, 0, s.pointOffset + i, s.points.getJSONObject(i).toString())
        )
        for (i in hearts - s.heartOffset until s.hearts.length()) rows.add(
            RecordedSample(s.id, 1, s.heartOffset + i, s.hearts.getJSONArray(i).toString())
        )
        val b = s.biometrics
        for (i in cadence - b.cadenceOffset until b.cadencePending.size) {
            val (t, value) = b.cadencePending[i]
            rows.add(
                RecordedSample(
                    s.id,
                    2,
                    b.cadenceOffset + i,
                    JSONArray().put(t).put(value).toString(),
                )
            )
        }
        val run =
            RecordedRun(
                s.id,
                s.start,
                s.endTime ?: at,
                s.plan?.title ?: "Pace Watch run",
                s.distance,
                s.moving(at),
                summary.optDouble("averageSpeed"),
                bio,
                header.toString(),
                if (s.ended) null else s.openLap(at)?.toString(),
                if (s.ended) "ready" else "recording",
                revision + 1,
                s.totalPointCount,
                s.totalHeartCount,
                b.totalCadenceCount,
            )
        return RecordingBatch(run, rows, revision, points, hearts, cadence)
    }

    fun acknowledge(batch: RecordingBatch) {
        check(batch.run.id == session.id && batch.baseRevision == revision)
        revision = batch.run.revision
        points = batch.run.pointCount
        hearts = batch.run.heartCount
        cadence = batch.run.cadenceCount
        session.acknowledgeSamples(points, hearts)
        session.biometrics.acknowledgeCadence(cadence)
    }
}
