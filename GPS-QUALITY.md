# Route quality policy

M1 remains in progress. This increment addresses horizontal route outliers and explicit unknown accuracy. Elevation noise/spikes, persistence/export behavior and wider compatibility still need their own acceptance.

## Contract

Health Services distance and speed remain authoritative. Geographic coordinates never replace those measurements. Unknown horizontal accuracy enters the domain as null, not a fabricated 51-metre value. The existing conservative export policy rejects unknown, non-finite, negative or greater-than-50-metre horizontal errors; exactly 50 metres remains valid. GPS availability/unknown-accuracy status remains separate from route eligibility.

For successive accepted fixes no more than 15 seconds apart, reject geodesic displacement greater than 20 metres/second times elapsed time plus both reported horizontal error radii. This is a deliberately generous local running heuristic, not a claimed Google recommendation or a statistical guarantee. Compute spherical distance with a clamped haversine, including the date line and poles. Rejecting a fix does not advance the accepted anchor, alter native distance/pace or add elevation climb. Count it among dropped route samples. A later nearby valid fix can recover immediately.

Do not compare across a recorded pause or a gap longer than 15 seconds. Reacquire the anchor after that gap; route preview already handles temporal breaks separately. This avoids permanent rejection after a bad initial anchor, but a bad first/reacquired fix can still appear. Slow drift within the uncertainty allowance is outside this filter. The 20 m/s heuristic, 15-second window and 50-metre input limit must not be silently loosened to make test fixtures pass.

## Verification

Before implementation, two of four new core tests failed: a 111-km one-second jump and a hundreds-of-metres-per-second jump both entered the route. Date-line crossing and long-gap reacquisition passed as controls. Raw failing JUnit XML: build/verification/route-quality/red-core.xml. Final tests additionally cover paused relocation, unknown/invalid accuracy, native metric independence and immediate recovery. Native SensorReplayTest preserves its distance/pace assertions while now requiring the bad coordinate to be absent.

Final local checks pass: 13 core and 175 app JVM tests, plus 19 native replay/route-storage/TCX tests. The unchanged 11 backup JVM results were reused. Debug/release builds and lint pass. The separate host verifies a non-debuggable optimized normal recording/save/restart/reopen journey; injected outlier behavior is covered by JVM and debug-native tests. [Exact source/APK identities, failures and scope](verification/route-quality.json). Correction: the original reopened PNG is pixel-identical to the saved image; the earlier incomplete-capture assessment was wrong. See [pixel evidence](verification/capture-pixel-correction.json). No Samsung/outdoor test, measurement grade increase, elevation acceptance or final optimized-release performance claim follows from this increment.

## Native elevation gain

Health Services defines ELEVATION_GAIN_TOTAL as cumulative ascent since the active exercise began, excluding descent: [Android DataType reference](https://developer.android.com/reference/kotlin/androidx/health/services/client/data/DataType). The app requests this aggregate only when the running capability set advertises it. No model-name assumption, extra service query, sensor thread or new permission is introduced.

A received finite, nonnegative, nonregressing total takes precedence over the GPS-derived climb estimate. Repeated values are not added; a measured zero is valid and distinct from missing data. Missing/invalid/regressing updates retain the last accepted native total. The normal ended-session ingestion guard prevents late updates. No GPS/native summation or automatic return to the GPS estimate occurs after a native value arrives.

Local metrics store nativeElevationGainMeters as a number or null, identifying whether native gain was received. The existing Runna summary totalElevationGain carries the selected gain; no new fields are added to the Runna workout payload. Direct-save native testing checks both retained local provenance and the persisted workout summary.

The initial native test failed because a supported elevation aggregate was omitted from requested types. Final native tests additionally cover duplicate/regressing totals, unsupported capabilities, altitude spikes after native gain, saved values and ended-session immutability. JVM tests cover invalid values, null versus zero, and native precedence in the Runna envelope. Final checks pass: 177 app and 13 core JVM tests, 45 native capability/replay/database/export cases, debug/release build and lint, and the optimized normal recording/save/restart/reopen journey. Eleven unchanged backup JVM results were reused. Correction: original saved/reopened images are pixel-identical; no incomplete capture was demonstrated. [Pixel evidence](verification/capture-pixel-correction.json). Other U2 inventory cases remain open. [Artifacts, retained failure and exact scope](verification/native-elevation.json).

Remaining M1 work: the legacy GPS fallback still adds positive altitude deltas, and raw min/max elevations remain vulnerable to vertical noise/spikes. This increment does not certify those paths or actual Samsung elevation accuracy. The SDK exposes a separate vertical error radius, with Double.MAX_VALUE meaning unavailable; horizontal accuracy must not be reused as vertical confidence. See [LocationAccuracy](https://developer.android.com/reference/kotlin/androidx/health/services/client/data/LocationAccuracy).
