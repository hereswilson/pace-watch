# Recording buffer acceptance

Criteria established before implementation. Production checks each Health Services batch before mutating recording state. Budget: at most 4,096 retained sample entries across uncommitted GPS/HR/cadence, provisional biometric series, unmatched GPS and distance/speed matching maps. Incoming HR and cadence reserve two entries each; location/speed/distance reserve one each. This is a conservative entry budget, not a measured byte/heap or battery guarantee. One detached persistence batch may coexist with the recorder tail; existing single-writer scheduling remains in force.

If the whole batch cannot fit, do not partially apply its distance or samples. Seal and pause the local recording, preserve previously accepted data, signal the user, and request the existing finish/save operation after any current command completes. Never resume a sealed run. Failed save leaves Finish & save and discard available; a successful save records the buffer-stop reason in local review metadata. No infinite automatic finish retry loop. The stop flag remains explicit even if the storage-failure flag clears.

Test the exact boundary, oversized batch, repeated arrivals after stop, delayed GPS/matching maps, healthy commit/ack release and long failed-write sequences. UI must distinguish stopped from paused and omit Resume. Verify saved/recovered accepted data and retained termination reason. No physical watch test is included.

## Implementation and evidence

Implemented through RunSession.acceptSampleBatch and the production RunService callback before sorting/ingesting metric batches. The native owner queues one finish/save attempt when idle or after an in-flight command; a failed finish does not automatically retry forever. A stopped run cannot resume or add a lap. The saved local metrics include stopReason=sample_buffer_limit, and split review explains the stop. The observed Runna envelope format remains unchanged.

The exact-boundary test was run against pre-enforcement behavior and failed the oversized-batch assertion before the fix. Three JVM tests now cover the admission boundary, 100,000 attempted batches, delayed GPS/matching entries and acknowledged capacity release. An Android SQLite fault test retains an existing committed prefix through failed save, then verifies accepted GPS/HR/cadence counts, final exported points and stop-reason metadata after retry.

Full gate passed with 186 JVM tests, architecture, formatting, coverage, both builds and lint; 62 ordinary watch-emulator tests pass. Four 192dp/227dp and font 1.0/1.3 UI journeys verify STOPPED, no Resume, and reachable successful Finish & save. The smallest enlarged screenshot was visually inspected. Evidence: [buffer-limit.json](verification/buffer-limit.json). Reproduce the UI with tools/storage_ui_probe.py --scenario buffer-limit after installing the debug APK on emulator-5554.

Remaining: force pressure through real Health Services callbacks and exercise native command interleavings; measure heap/allocation impact and healthy long-run performance. Domain/SQLite/UI evidence does not certify those native sequences. The budget covers retained sample entries, not the external incoming update object, one detached persistence batch, control/lap metadata or total process RSS.
