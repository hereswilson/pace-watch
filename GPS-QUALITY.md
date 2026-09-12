# Route quality policy

M1 remains in progress. This increment addresses horizontal route outliers and explicit unknown accuracy. Elevation noise/spikes, persistence/export behavior and wider compatibility still need their own acceptance.

## Contract

Health Services distance and speed remain authoritative. Geographic coordinates never replace those measurements. Unknown horizontal accuracy enters the domain as null, not a fabricated 51-metre value. The existing conservative export policy rejects unknown, non-finite, negative or greater-than-50-metre horizontal errors; exactly 50 metres remains valid. GPS availability/unknown-accuracy status remains separate from route eligibility.

For successive accepted fixes no more than 15 seconds apart, reject geodesic displacement greater than 20 metres/second times elapsed time plus both reported horizontal error radii. This is a deliberately generous local running heuristic, not a claimed Google recommendation or a statistical guarantee. Compute spherical distance with a clamped haversine, including the date line and poles. Rejecting a fix does not advance the accepted anchor, alter native distance/pace or add elevation climb. Count it among dropped route samples. A later nearby valid fix can recover immediately.

Do not compare across a recorded pause or a gap longer than 15 seconds. Reacquire the anchor after that gap; route preview already handles temporal breaks separately. This avoids permanent rejection after a bad initial anchor, but a bad first/reacquired fix can still appear. Slow drift within the uncertainty allowance is outside this filter. The 20 m/s heuristic, 15-second window and 50-metre input limit must not be silently loosened to make test fixtures pass.

## Verification

Before implementation, two of four new core tests failed: a 111-km one-second jump and a hundreds-of-metres-per-second jump both entered the route. Date-line crossing and long-gap reacquisition passed as controls. Raw failing JUnit XML: build/verification/route-quality/red-core.xml. Final tests additionally cover paused relocation, unknown/invalid accuracy, native metric independence and immediate recovery. Native SensorReplayTest preserves its distance/pace assertions while now requiring the bad coordinate to be absent.

Final local checks pass: 13 core and 175 app JVM tests, plus 19 native replay/route-storage/TCX tests. The unchanged 11 backup JVM results were reused. Debug/release builds and lint pass. The separate host verifies a non-debuggable optimized normal recording/save/restart/reopen journey; injected outlier behavior is covered by JVM and debug-native tests. [Exact source/APK identities, failures and scope](verification/route-quality.json). The automated reopened capture was incomplete; a retained later settled capture was visually inspected and matches the saved summary. Capture readiness remains U2. No Samsung/outdoor test, measurement grade increase, elevation acceptance or final optimized-release performance claim follows from this increment.
