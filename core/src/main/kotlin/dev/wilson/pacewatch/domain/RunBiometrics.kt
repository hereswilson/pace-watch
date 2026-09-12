package dev.wilson.pacewatch.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * Recorder-owned aggregates. Compact mode retains completed totals and a provisional sample tail.
 */
class RunBiometrics(
    supported: Set<String> = emptySet(),
    zones: List<Int> = emptyList(),
    private val retainHistory: Boolean = true,
) {
    val supported = supported.toSet()
    val zones = zones.toList()
    private val heartSamples = mutableListOf<Pair<Long, Double>>()
    private val cadenceSamples = mutableListOf<Pair<Long, Double>>()
    val heart: List<Pair<Long, Double>>
        get() = heartSamples

    val cadence: List<Pair<Long, Double>>
        get() = cadenceSamples

    private val pendingCadence = mutableListOf<Pair<Long, Double>>()
    val cadencePending: List<Pair<Long, Double>>
        get() = if (retainHistory) cadenceSamples else pendingCadence

    var cadenceOffset = 0
        private set

    val totalCadenceCount
        get() = cadenceOffset + cadencePending.size

    fun acknowledgeCadence(through: Int) {
        require(through in cadenceOffset..totalCadenceCount)
        if (!retainHistory) {
            pendingCadence.subList(0, through - cadenceOffset).clear()
            cadenceOffset = through
        }
    }

    var steps: Long? = null
        private set

    var calories: Double? = null
        private set

    var nativeElevationGainMeters: Double? = null
        private set

    init {
        require(
            zones.isEmpty() ||
                zones.size == 4 &&
                    zones.all { it in 25..250 } &&
                    zones.zipWithNext().all { it.first < it.second }
        )
    }

    fun sample(series: List<Pair<Long, Double>>, at: Long, value: Double) {
        val target =
            when {
                series === heartSamples -> heartSamples
                series === cadenceSamples -> cadenceSamples
                else -> error("Unknown sample series")
            }
        val range = if (series === heart) 25.0..250.0 else 0.0..300.0
        if (
            value.isFinite() &&
                value in range &&
                (target.lastOrNull()?.first ?: Long.MIN_VALUE) < at
        ) {
            target.add(at to value)
            if (!retainHistory && series === cadenceSamples) pendingCadence.add(at to value)
        }
    }

    fun totals(stepCount: Long?, kcal: Double?, elevationGainMeters: Double? = null) {
        if (stepCount != null && stepCount >= 0 && stepCount >= (steps ?: 0)) steps = stepCount
        if (kcal != null && kcal.isFinite() && kcal >= 0 && kcal >= (calories ?: 0.0))
            calories = kcal
        if (
            elevationGainMeters != null &&
                elevationGainMeters.isFinite() &&
                elevationGainMeters >= 0 &&
                elevationGainMeters >= (nativeElevationGainMeters ?: 0.0)
        )
            nativeElevationGainMeters = elevationGainMeters
    }

    fun fresh(series: List<Pair<Long, Double>>, at: Long) =
        series.lastOrNull()?.takeIf { at - it.first in 0..15000 }?.second

    fun zone(bpm: Double) = if (zones.isEmpty()) null else 1 + zones.count { bpm >= it }

    private data class Totals(
        var weighted: Double = 0.0,
        var coverage: Long = 0,
        var maximum: Double? = null,
        val zones: LongArray = LongArray(5),
    ) {
        fun detached() = copy(zones = zones.copyOf())
    }

    private class Prefix(var count: Int = 0, val totals: Totals = Totals())

    private var heartPrefix = Prefix()
    private var cadencePrefix = Prefix()
    private var revision: Int? = null
    private var lastSummary = Long.MIN_VALUE

    /**
     * Cache only intervals closed by the next sample; the last sample stays provisional. A
     * pause/resume/finish revision or a historical query invalidates the cached prefix. Retained
     * mode without a revision uses the full scan, kept as a correctness reference. Compact mode
     * requires monotonic summaries and control events appended at the current time; later pauses
     * cannot change intervals already closed in the past.
     */
    fun summary(at: Long, moving: (Long) -> Long, timelineRevision: Int? = null): JSONObject {
        if (!retainHistory)
            require(at >= lastSummary) { "Compacted summaries must advance in time" }
        val cached = timelineRevision != null || !retainHistory
        if (
            retainHistory &&
                timelineRevision != null &&
                (revision != timelineRevision || at < lastSummary)
        ) {
            heartPrefix = Prefix()
            cadencePrefix = Prefix()
        }
        if (cached) {
            revision = timelineRevision
            lastSummary = at
        }
        val result =
            JSONObject()
                .put("version", 1)
                .put("supported", JSONArray(supported.toList()))
                .put("zoneBoundariesBpm", JSONArray(zones))
        fun stats(series: List<Pair<Long, Double>>, prefix: String, cache: Prefix): Totals {
            fun accumulate(totals: Totals, i: Int) {
                val (t, value) = series[i]
                if (t <= at && (moving(minOf(t + 1, at)) > moving(t) || moving(t) > moving(t - 1)))
                    totals.maximum = maxOf(totals.maximum ?: value, value)
                val end = minOf(at, t + 15000, series.getOrNull(i + 1)?.first ?: at)
                val duration = if (end > t) (moving(end) - moving(t)).coerceAtLeast(0) else 0
                if (duration > 0) {
                    totals.weighted += value * duration
                    totals.coverage += duration
                    totals.maximum = maxOf(totals.maximum ?: value, value)
                    if (prefix == "heart") zone(value)?.let { totals.zones[it - 1] += duration }
                }
            }
            while (cache.count < series.lastIndex && series[cache.count + 1].first <= at) {
                accumulate(cache.totals, cache.count)
                cache.count++
            }
            val totals = cache.totals.detached()
            for (i in cache.count until series.size) accumulate(totals, i)
            result
                .put(
                    prefix + "Average",
                    if (totals.coverage > 0) totals.weighted / totals.coverage else JSONObject.NULL,
                )
                .put(prefix + "Max", totals.maximum ?: JSONObject.NULL)
                .put(prefix + "CoverageMs", totals.coverage)
            return totals
        }
        val heartTotals = stats(heart, "heart", if (!cached) Prefix() else heartPrefix)
        stats(cadence, "cadence", if (!cached) Prefix() else cadencePrefix)
        if (!retainHistory) {
            heartSamples.subList(0, heartPrefix.count).clear()
            heartPrefix.count = 0
            cadenceSamples.subList(0, cadencePrefix.count).clear()
            cadencePrefix.count = 0
        }
        return result
            .put("zoneTimeMs", JSONArray(heartTotals.zones.toList()))
            .put("steps", steps ?: JSONObject.NULL)
            .put("calories", calories ?: JSONObject.NULL)
            .put("nativeElevationGainMeters", nativeElevationGainMeters ?: JSONObject.NULL)
    }
}
