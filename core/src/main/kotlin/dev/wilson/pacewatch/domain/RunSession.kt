package dev.wilson.pacewatch.domain

import java.util.UUID
import kotlin.math.*
import org.json.JSONArray
import org.json.JSONObject

/** SI units throughout. Times are Unix milliseconds in exported recordings. */
class RunSession(
    val start: Long,
    val device: String,
    val targetSecondsPerKm: Int = 360,
    val plan: WorkoutPlan? = null,
    val biometrics: RunBiometrics = RunBiometrics(),
    val retainHistory: Boolean = true,
    timestamped: Boolean = false,
    autoLapMeters: Double? = null,
) {
    companion object {
        const val SAMPLE_ENTRY_LIMIT = 4096
        private const val ROUTE_METRIC_WINDOW_MS = 15000L
    }

    var sensorStopUnconfirmed = false

    var bufferLimitReached = false
        private set

    val bufferedSampleEntries: Int
        get() =
            points.length() +
                hearts.length() +
                biometrics.cadencePending.size +
                biometrics.heart.size +
                biometrics.cadence.size +
                pendingLocations.size +
                distances.size +
                speeds.size

    /** Caller reserves the whole batch before touching cumulative metrics or retained samples. */
    fun acceptSampleBatch(incomingEntries: Long, at: Long): Boolean {
        require(incomingEntries >= 0)
        if (ended) return false
        if (incomingEntries <= SAMPLE_ENTRY_LIMIT.toLong() - bufferedSampleEntries) return true
        val stopAt =
            maxOf(
                at,
                start,
                lapStart,
                if (events.length() == 0) start
                else events.getJSONArray(events.length() - 1).getLong(0),
            )
        pause(stopAt)
        finish(stopAt)
        bufferLimitReached = true
        return false
    }

    val automaticLaps = autoLapMeters?.let { DistanceLaps(start, it) }
    var automaticLapError: String? = null
        private set

    val id: String = UUID.randomUUID().toString()
    var stepIndex = 0
        private set

    private var stepStartMoving = 0L
    private var stepStartDistance = 0.0
    val currentPace = CurrentPace()
    val sectionCountdown = SectionCountdown()
    val cuePolicy = CuePolicy()
    var paceMuted = false
    val distanceTracker = DistanceTracker()

    fun sectionDistance() = max(0.0, distance - stepStartDistance)

    fun sectionAverageSpeed(at: Long): Double? {
        val elapsed = moving(at) - stepStartMoving
        val covered = distance - stepStartDistance
        return if (currentStep != null && elapsed >= 5000 && covered > 0)
            covered / (elapsed / 1000.0)
        else null
    }

    fun speedSample(at: Long, value: Double) {
        val lastEvent =
            if (events.length() > 0) events.getJSONArray(events.length() - 1).getLong(0) else start
        if (!paused && !ended && at >= lastEvent) currentPace.add(at, value)
    }

    val currentStep
        get() = plan?.steps?.getOrNull(stepIndex)

    fun remainingStepMeters() =
        currentStep?.let {
            if (it.meters > 0) max(0.0, it.meters - (distance - stepStartDistance)) else null
        }

    fun remainingStepSeconds(at: Long) =
        currentStep?.let {
            if (it.seconds > 0) max(0.0, it.seconds - (moving(at) - stepStartMoving) / 1000.0)
            else null
        }

    private var sectionStartedAt = start
    // Timestamped measurements are retained until their section has been resolved. GPS can
    // arrive separately; older pruned measurements become unknown rather than fabricated.
    private val distances = java.util.TreeMap<Long, Double>().apply { put(start, 0.0) }
    private val speeds = java.util.TreeMap<Long, Double>()
    private var timestampedMetrics = timestamped

    fun metricsAt(at: Long, meters: Double?, metersPerSecond: Double?) {
        if (at < start || ended) return
        timestampedMetrics = true
        if (meters != null && meters.isFinite() && meters >= 0) {
            val before = distances.lowerEntry(at)?.value ?: 0.0
            val after = distances.higherEntry(at)?.value ?: Double.POSITIVE_INFINITY
            if (meters >= before && meters <= after) {
                distances[at] = meters
                if (automaticLapError == null)
                    try {
                        automaticLaps?.sample(at, meters, ::moving)
                    } catch (_: IllegalArgumentException) {
                        automaticLapError =
                            "Automatic laps stopped: distance exceeded supported size"
                    }
            }
        }
        if (metersPerSecond != null && metersPerSecond.isFinite() && metersPerSecond >= 0)
            speeds[at] = metersPerSecond
        metrics(meters, metersPerSecond)
    }

    private fun distanceAt(at: Long): Double? {
        val low = distances.floorEntry(at) ?: return null
        if (low.key == at) return low.value
        val high = distances.ceilingEntry(at) ?: return null
        val duration = moving(high.key) - moving(low.key)
        return if (duration > 0)
            low.value +
                (high.value - low.value) * (moving(at) - moving(low.key)).toDouble() / duration
        else low.value
    }

    private fun timeAtMoving(target: Long, until: Long): Long {
        var lo = sectionStartedAt
        var hi = until
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            if (moving(mid) >= target) hi = mid else lo = mid + 1
        }
        return lo
    }

    fun advanceStep(at: Long, force: Boolean = false): Boolean {
        try {
            flushLocations()
            return advanceSections(at, force)
        } finally {
            val cutoff =
                if ((currentStep?.seconds ?: 0.0) > 0)
                    minOf(
                        at - 120000,
                        timeAtMoving(stepStartMoving + (currentStep!!.seconds * 1000).toLong(), at),
                    )
                else at - 120000
            fun prune(values: java.util.TreeMap<Long, Double>) {
                val keep = values.floorKey(cutoff) ?: return
                values.headMap(keep, false).clear()
            }
            prune(distances)
            prune(speeds)
            val expired = pendingLocations.headMap(at - 120000, false)
            droppedRouteSamples += expired.size
            expired.clear()
        }
    }

    private fun advanceSections(at: Long, force: Boolean): Boolean {
        if (ended || paused || currentStep == null) return false
        var advanced = false
        do {
            val step = currentStep ?: break
            val elapsed = moving(at) - stepStartMoving
            val covered = distance - stepStartDistance
            if (
                !force &&
                    !(step.meters > 0 && covered >= step.meters ||
                        step.seconds > 0 && elapsed >= step.seconds * 1000)
            )
                break
            val boundaryTime: Long
            val boundaryDistance: Double
            if (force) {
                boundaryTime = at
                boundaryDistance = distance
            } else if (step.seconds > 0) {
                boundaryTime = timeAtMoving(stepStartMoving + (step.seconds * 1000).toLong(), at)
                boundaryDistance =
                    distanceAt(boundaryTime)
                        ?: if (!timestampedMetrics && elapsed > 0)
                            stepStartDistance + covered * step.seconds * 1000 / elapsed
                        else distances.floorEntry(boundaryTime)?.value ?: stepStartDistance
            } else {
                boundaryDistance = stepStartDistance + step.meters
                if (timestampedMetrics) {
                    var lo = maxOf(sectionStartedAt, distances.firstKey())
                    var hi = minOf(at, distances.lastKey())
                    if ((distanceAt(hi) ?: 0.0) < boundaryDistance) break
                    while (lo < hi) {
                        val mid = lo + (hi - lo) / 2
                        if ((distanceAt(mid) ?: 0.0) >= boundaryDistance) hi = mid else lo = mid + 1
                    }
                    boundaryTime = lo
                } else
                    boundaryTime =
                        timeAtMoving(
                            stepStartMoving + (elapsed * step.meters / covered).toLong(),
                            at,
                        )
            }
            lapAt(boundaryTime, boundaryDistance)
            stepIndex++
            stepStartMoving = moving(boundaryTime)
            stepStartDistance = boundaryDistance
            sectionStartedAt = boundaryTime
            advanced = true
        } while (!force)
        return advanced
    }

    var paused = false
        private set

    var ended = false
        private set

    var distance = 0.0
        private set

    var speed = 0.0
        private set

    var heartRate: Double? = null
        private set

    var lastSample = 0L
        private set

    var points = JSONArray()
        private set

    var hearts = JSONArray()
        private set

    var pointOffset = 0
        private set

    var heartOffset = 0
        private set

    val totalPointCount
        get() = pointOffset + points.length()

    val totalHeartCount
        get() = heartOffset + hearts.length()

    var firstPoint: JSONObject? = null
        private set

    var lastPoint: JSONObject? = null
        private set

    fun acknowledgeSamples(pointsThrough: Int, heartsThrough: Int) {
        require(
            pointsThrough in pointOffset..totalPointCount &&
                heartsThrough in heartOffset..totalHeartCount
        )
        if (retainHistory) return
        fun suffix(array: JSONArray, from: Int) =
            JSONArray().apply { for (i in from until array.length()) put(array.get(i)) }
        points = suffix(points, pointsThrough - pointOffset)
        pointOffset = pointsThrough
        hearts = suffix(hearts, heartsThrough - heartOffset)
        heartOffset = heartsThrough
    }

    val events = JSONArray()
    val laps = JSONArray()
    private var lapStart = start
    private var lapDistance = 0.0
    private var lapMoving = 0L
    var maxSpeed = 0.0
        private set

    private var lastHeart = 0L
    var minElevation = Double.POSITIVE_INFINITY
        private set

    var maxElevation = Double.NEGATIVE_INFINITY
        private set

    private var gpsClimb = 0.0
    /** Native cumulative gain takes precedence, including a measured zero; never add the two. */
    val climb: Double
        get() = biometrics.nativeElevationGainMeters ?: gpsClimb

    private var lastElevation: Double? = null
    var endTime: Long? = null
        private set

    fun moving(at: Long): Long {
        var total = 0L
        var from = start
        var active = true
        for (i in 0 until events.length()) {
            val e = events.getJSONArray(i)
            val t = e.getLong(0).coerceAtMost(at)
            if (active) total += max(0, t - from)
            active = e.getInt(1) == 1
            from = t
            if (e.getLong(0) > at) break
        }
        if (active) total += max(0, (endTime ?: at).coerceAtMost(at) - from)
        return total
    }

    private fun validControlTime(at: Long): Boolean =
        at >= start &&
            at >= lapStart &&
            (events.length() == 0 || at >= events.getJSONArray(events.length() - 1).getLong(0))

    fun pause(at: Long) {
        if (!paused && !ended && validControlTime(at)) {
            events.put(JSONArray().put(at).put(0))
            paused = true
            speed = 0.0
            currentPace.reset()
            cuePolicy.onPause(this, at)
        }
    }

    fun resume(at: Long) {
        if (paused && !ended && validControlTime(at)) {
            events.put(JSONArray().put(at).put(1))
            paused = false
        }
    }

    fun metrics(meters: Double?, metersPerSecond: Double?) {
        if (ended) return
        if (meters != null && meters.isFinite() && meters >= distance) distance = meters
        if (
            !paused && metersPerSecond != null && metersPerSecond.isFinite() && metersPerSecond >= 0
        ) {
            speed = metersPerSecond
            maxSpeed = max(maxSpeed, speed)
        }
    }

    fun hr(at: Long, bpm: Double) {
        if (ended || at <= lastHeart || at < start || !bpm.isFinite() || bpm !in 25.0..250.0) return
        biometrics.sample(biometrics.heart, at, bpm)
        heartRate = bpm
        lastHeart = at
        hearts.put(JSONArray().put(at).put(bpm.toInt()))
    }

    private data class Fix(
        val at: Long,
        val lat: Double,
        val lon: Double,
        val elevation: Double,
        val accuracy: Double,
    )

    private val pendingLocations = java.util.TreeMap<Long, Fix>()
    var droppedRouteSamples = 0
        private set

    fun flushLocations() {
        val iterator = pendingLocations.entries.iterator()
        while (iterator.hasNext()) {
            val fix = iterator.next().value
            val before = distances.floorEntry(fix.at)
            val after = distances.ceilingEntry(fix.at)
            // A wide bracket cannot locate this fix reliably within the covered distance.
            if (
                before != null && after != null && after.key - before.key > ROUTE_METRIC_WINDOW_MS
            ) {
                droppedRouteSamples++
                iterator.remove()
                continue
            }
            val meters = distanceAt(fix.at) ?: break
            val speedPoint =
                speeds
                    .floorEntry(fix.at)
                    ?.takeIf { fix.at - it.key <= ROUTE_METRIC_WINDOW_MS }
                    ?.value
            val low = distances.lowerEntry(fix.at) ?: distances.floorEntry(fix.at)
            val high =
                distances.ceilingEntry(fix.at)?.takeIf { it.key != low?.key }
                    ?: distances.higherEntry(fix.at)
            val duration =
                if (low != null && high != null) moving(high.key) - moving(low.key) else 0L
            if (
                speedPoint == null &&
                    low != null &&
                    high != null &&
                    high.key - low.key > ROUTE_METRIC_WINDOW_MS
            ) {
                droppedRouteSamples++
                iterator.remove()
                continue
            }
            val rate =
                speedPoint
                    ?: if (duration > 0) (high!!.value - low!!.value) / (duration / 1000.0)
                    else if (fix.at == start) 0.0 else break
            appendLocation(fix.at, fix.lat, fix.lon, fix.elevation, fix.accuracy, meters, rate)
            iterator.remove()
        }
    }

    fun location(at: Long, lat: Double, lon: Double, elevation: Double, accuracy: Double?) {
        if (
            ended ||
                at < start ||
                at <= lastSample ||
                !lat.isFinite() ||
                !lon.isFinite() ||
                lat !in -90.0..90.0 ||
                lon !in -180.0..180.0 ||
                elevation.isInfinite() ||
                accuracy == null ||
                !accuracy.isFinite() ||
                accuracy !in 0.0..50.0
        )
            return
        if (timestampedMetrics) {
            pendingLocations.putIfAbsent(at, Fix(at, lat, lon, elevation, accuracy))
            flushLocations()
        } else appendLocation(at, lat, lon, elevation, accuracy, distance, speed)
    }

    private fun appendLocation(
        at: Long,
        lat: Double,
        lon: Double,
        elevation: Double,
        accuracy: Double,
        pointDistance: Double,
        pointSpeed: Double,
    ) {
        if (
            ended ||
                at < start ||
                at <= lastSample ||
                !lat.isFinite() ||
                !lon.isFinite() ||
                lat !in -90.0..90.0 ||
                lon !in -180.0..180.0
        )
            return
        if (elevation.isInfinite() || !accuracy.isFinite() || accuracy < 0 || accuracy > 50) return
        // Historical batches use the recorded pause timeline, not callback arrival state.
        var active = true
        var pausedSincePreviousFix = false
        for (i in 0 until events.length()) {
            val e = events.getJSONArray(i)
            if (e.getLong(0) <= at) {
                active = e.getInt(1) == 1
                if (!active && e.getLong(0) >= lastSample) pausedSincePreviousFix = true
            }
        }
        if (!active) return
        val previous = lastPoint
        val continuousFix =
            previous != null && !pausedSincePreviousFix && at - lastSample <= ROUTE_METRIC_WINDOW_MS
        if (continuousFix) {
            // A generous running bound, expanded by both reported horizontal errors.
            // This filters route coordinates only; Health Services owns distance and pace.
            val allowance =
                20.0 * ((at - lastSample) / 1000.0) + previous!!.getDouble("accuracy") + accuracy
            if (
                geodesicMeters(
                    previous.getDouble("latitude"),
                    previous.getDouble("longitude"),
                    lat,
                    lon,
                ) > allowance
            ) {
                droppedRouteSamples++
                return
            }
        }
        lastSample = at
        // SDK NaN and the observed legacy MAX_VALUE mean unavailable altitude.
        val height = elevation.takeIf { it.isFinite() && it != Double.MAX_VALUE }
        if (height != null) {
            minElevation = minOf(minElevation, height)
            maxElevation = max(maxElevation, height)
            if (continuousFix) lastElevation?.let { if (height > it) gpsClimb += height - it }
        }
        lastElevation = height
        val point =
            JSONObject()
                .put("timestamp", at)
                .put("movingTime", moving(at))
                .put("latitude", lat)
                .put("longitude", lon)
                .put("distance", pointDistance)
                .put("speed", pointSpeed)
                .put("elevation", height)
                .put("accuracy", accuracy)
        if (totalPointCount == 0) {
            point.put("event", "start")
            firstPoint = point
        }
        points.put(point)
        lastPoint = point
    }

    private fun geodesicMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dLat = sin((p2 - p1) / 2)
        val dLon = sin(Math.toRadians(lon2 - lon1) / 2)
        val haversine = dLat * dLat + cos(p1) * cos(p2) * dLon * dLon
        return 2 * 6_371_000.0 * asin(sqrt(haversine.coerceIn(0.0, 1.0)))
    }

    fun openLap(at: Long): JSONObject? {
        val active = moving(at) - lapMoving
        if (active <= 0) return null
        return JSONObject()
            .put("startTimestamp", lapStart)
            .put("distance", distance - lapDistance)
            .put("movingTime", active)
            .put("totalTime", at - lapStart)
            .put("averageSpeed", (distance - lapDistance) / (active / 1000.0))
    }

    fun lap(at: Long) {
        if (validControlTime(at)) lapAt(at, distance)
    }

    private fun lapAt(at: Long, boundaryDistance: Double) {
        if (ended) return
        val active = moving(at) - lapMoving
        if (active <= 0) return
        laps.put(
            JSONObject()
                .put("startTimestamp", lapStart)
                .put("distance", boundaryDistance - lapDistance)
                .put("movingTime", active)
                .put("totalTime", at - lapStart)
                .put("averageSpeed", (boundaryDistance - lapDistance) / (active / 1000.0))
        )
        lapStart = at
        lapDistance = boundaryDistance
        lapMoving = moving(at)
    }

    fun finish(at: Long) {
        if (!ended && validControlTime(at)) {
            flushLocations()
            droppedRouteSamples += pendingLocations.size
            pendingLocations.clear()
            lap(at)
            endTime = at
            ended = true
            if (totalPointCount > 1) lastPoint?.put("event", "end")
        }
    }
}
