# Route quality policy

M1 remains in progress. Horizontal outliers, unavailable altitude, vertical confidence, conservative ascent and scoped persistence/TCX behavior are locally verified below. Legacy JSON upload treatment and wider compatibility remain open. These policies do not certify physical sensor accuracy.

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

## GPS ascent continuity

The fallback now shares the horizontal route continuity boundary: accepted fixes must be no more than 15 seconds apart with no recorded pause between them. A first fix after a pause or a longer gap establishes a new altitude anchor without counting the unobserved height difference as active ascent. Later continuous ascent accumulates again; native cumulative elevation remains authoritative. This is a conservative estimate that can undercount real ascent during GPS outages, not an interpolation claim. It changes neither route point altitude nor native distance/pace.

Two pre-fix regression cases each measured 50 metres where only 2 metres of continuous active ascent were observed. Their subsequent checks cover resumed ascent, the inclusive 15-second boundary, retained route points and native totals. Evidence is recorded in verification/elevation-continuity.json. Noise/spike filtering and vertical confidence remain open.

The next missing-altitude contract must span ingestion, local storage and both exporters. The installed Health Services 1.0.0 class confirms ALTITUDE_UNAVAILABLE is NaN (build/verification/elevation-continuity/location-data-contract.txt); [LocationData documentation](https://developer.android.com/reference/kotlin/androidx/health/services/client/data/LocationData) identifies that sentinel as missing altitude. The current finite-elevation guard drops otherwise valid horizontal coordinates, while TCX currently requires a finite altitude for every GPS point. A replacement must preserve usable horizontal data without inventing an altitude or claiming unverified Runna acceptance of omitted/null altitude. Vertical confidence uses its own field, not horizontal accuracy.

## Missing altitude representation

The missing-altitude contract below supersedes the loss described in the previous section. The SDK's NaN altitude sentinel and the observed legacy Double.MAX_VALUE sentinel retain an otherwise eligible coordinate with its elevation field omitted. Infinite altitude remains invalid input. Horizontal bounds, accuracy, outlier checks, timestamp alignment and native distance/pace remain unchanged. Missing altitude does not affect observed min/max and clears the GPS ascent anchor; the next measured height establishes a new anchor, and subsequent continuous ascent can accumulate.

When no finite altitude was observed, summary minElevation and maxElevation are omitted. totalElevationGain is omitted if neither altitude nor a native gain total was received; an actual native zero remains zero. This avoids presenting missing data as sea level or a measured zero ascent. Existing finite-altitude records retain numeric heights. The schema remains in the canonical recording JSON, so the same omissions also reach the upload payload. Historical captured-watch-upload.json has 1,588 waypoints and no waypoint or summary elevation fields, with a matching linked activity in the retained cache. This corroborates the prior upload report; it does not prove fresh acceptance or current Pace Insights. I1 remains open.

TCX keeps time, position and native distance for omitted or explicit-null altitude, omitting only AltitudeMeters. Invalid non-null numeric altitude remains rejected. Garmin's [official TCX v2 schema](https://www8.garmin.com/xmlschemas/TrainingCenterDatabasev2.xsd) defines AltitudeMeters with minOccurs=0; the retrieved schema is retained under build/verification/missing-altitude. This is local export compatibility evidence, not Runna upload evidence.

Vertical noise/spikes and confidence filtering remain separate unfinished M1 requirements. No physical-watch altitude accuracy or grade increase follows from preserving missing values.

A nullable prototype passed local tests but was replaced before commit after the historical upload evidence was inspected. The final canonical representation uses omission. Both sets of red evidence and the prototype results are retained so their scopes cannot be confused.

Final checks: 17 core and 177 app JVM tests, 38 Android replay/storage/recovery/TCX tests, debug/release build and lint, and the isolated optimized normal recording/save/restart/reopen journey pass. [Source/artifact identities, red failures and scope](verification/missing-altitude.json). Existing archived files are not rewritten; invalid heights in old stored data remain an explicit M1 obligation.

## Legacy TCX altitude

Derived TCX export also treats the observed legacy Double.MAX_VALUE height as unavailable. This applies when old saved JSON still contains that sentinel: omit AltitudeMeters, retain position/time/native distance and leave the original file byte-for-byte unchanged. The export path regenerates TCX through an atomic temporary file on each request, so an old derived TCX is not reused as a cache hit. Null and omitted heights retain their existing handling; valid measured heights are retained, and non-finite invalid non-null values still fail validation.

A native regression confirmed that the old exporter emitted two altitude elements instead of one when the first waypoint was unavailable and the second measured 102 metres. The same test verifies the source bytes and each trackpoint's position, altitude presence and exact distance. This is a derivative-export fix, not a migration of stored JSON. UploadFiles.snapshot still preserves source bytes and binds checksums to that immutable copy; legacy JSON upload treatment remains open separately.

Legacy TCX checks pass: debug build/lint and 30 native storage/export tests. [Red failure, exact artifacts and validation scope](verification/legacy-altitude.json). Final optimized-release export acceptance remains part of G1.

## Vertical confidence and GPS ascent estimate

This policy supersedes the earlier finite-height-only fallback and the whole-fix rejection of infinite altitude. Horizontal acceptance is independent of height quality. The adapter now passes the separate Health Services vertical error radius through pending timestamp alignment. Missing, non-finite, negative, sentinel or greater-than-20-metre vertical errors do not produce a recorded altitude. Exactly 20 metres is eligible. NaN, either infinity and legacy MAX_VALUE altitude omit height without removing eligible coordinates. No vertical confidence is invented from horizontal accuracy. See the [SDK LocationAccuracy contract](https://developer.android.com/reference/kotlin/androidx/health/services/client/data/LocationAccuracy).

Among continuous accepted horizontal fixes, compare a candidate height with the last trusted height. Omit it when the absolute change exceeds 3 metres/second times elapsed time plus both reported vertical error radii. Rejected spikes do not update extrema or the trusted anchor, so a subsequent nearby valid height can recover. A pause or more than 15 seconds without a trusted height resets both references. Missing/unusable height/confidence or a rejected spike clears the ascent baseline, while retaining the trusted height for plausibility checks through a brief outage. The next plausible height starts a new ascent baseline without counting unobserved climbing.

Cumulative GPS ascent uses a hysteresis band: move its baseline only when the absolute height change exceeds the larger of 3 metres and both error radii added together; count positive movement only. Accepted min/max and waypoint height still represent the eligible measurements, rather than the hysteresis baseline. Native cumulative elevation remains authoritative, including measured zero. Missing all usable GPS heights and native gain continues to omit elevation summary fields.

The 20-metre ceiling, 3 m/s bound and 3-metre minimum band are explicit conservative local policies, not Google-prescribed limits or statistical accuracy guarantees. The bounded estimator can miss short hills and leave uncounted tails; correlated drift, inaccurate reported confidence and bad first/reacquired heights remain limitations. It uses constant state and no new threads, sampling requests or history buffers. Physical validation/tuning stays deferred, and final performance acceptance stays P2. The policy does not claim to repair archived JSON heights or prove fresh Runna acceptance.

Vertical-policy verification: 24 core and 177 app JVM tests, 39 native replay/storage/export tests, debug/release builds and lint, and the isolated optimized normal recording/save/restart/reopen journey pass. The confidence-loss adversarial test initially exposed a bypass and now verifies rejection and recovery through the real SDK adapter as well. [Retained failures, final source/APK identities and limits](verification/elevation-quality.json). M1 remains open for legacy JSON upload handling; no category grade raised.


## Legacy upload snapshots

New upload snapshots normalize the known legacy elevation sentinels before their checksums are calculated. Original recordings and already-frozen queue entries are never rewritten. Valid recordings remain byte-identical snapshots. Affected snapshots omit unavailable waypoint heights and saturated summary extrema; valid heights and unrelated metadata survive. GPS-derived gain is omitted when legacy elevation makes it unreliable. An independently retained, valid native gain survives only when it matches the summary, including an actual zero.

Normalization streams the JSON structure through Android's existing reader/writer, with bounded output, depth and scalar limits. Oversized scalar values are rejected after JsonReader reads them; this is not a guarantee of constant memory for arbitrary input. Failure or cancellation preserves the original and previous published snapshot, cleans temporary files, and allows retry. The final corrected bytes determine size, SHA-256 and signing MD5. Eighteen native upload queue tests pass, including synthetic signing/multipart upload and queue immutability. [Evidence](verification/legacy-upload.json).

This treats the observed sentinel defect; it does not reconstruct historical heights, modify frozen uploads, or establish fresh service acceptance. Current live Runna validation remains I1, optimized final runtime acceptance G1 and workload performance P2.
