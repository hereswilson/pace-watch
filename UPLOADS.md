# Completed-run upload — PW-003

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Implemented for explicit saved-run upload; physical Samsung and live end-to-end app validation remain outstanding. Personal account testing does not establish permission for public integration.

## User flow

After saving a run, scroll to Runna in the summary and choose Upload to Runna. Confirmation explains the linked watch account, retained original and disabled Strava sharing. Only this action enrolls a recording: finishing a run or browsing old recordings never uploads them automatically.

The screen observes the durable ledger. Queued, sending, awaiting Runna, received, sign-in needed and needs-review states are distinct. Check / retry schedules work for an enrolled recording; an uncertain POST is only checked, never automatically resent. A matching getActivity response confirms ingestion, not Pace Insights readiness. Open Runna to inspect its analysis.

Uploads use connected-network and battery-not-low constraints, one unique WorkManager request per recording and exponential backoff starting at 30 seconds. Active recording defers work; starting a run cancels ongoing upload I/O and leaves its durable state for later recovery. Android chooses the actual background execution time. Opening the app or successfully linking/checking an account repairs eligible enrolled rows whose scheduling was interrupted. Rows exceeding retry/check limits require explicit Check / retry.

Deleting locally cancels its worker, marks its ledger cancelled, removes the upload snapshot and then removes the archived recording/export. Already delivered remote activities and phone backups remain. Minimal local delivery metadata remains to prevent accidental re-enrollment of the same recording ID. Malformed legacy filenames remain deletable without passing through the new UUID upload contract.

## Contracts and durable ordering

1. Require a saved, readable canonical recording; bind its UUID and current authenticated subject. Stream a byte-identical snapshot into private uploads/ with 64 KiB buffers, a 50 MiB cap, MD5 and SHA-256; fsync and atomically replace before inserting its Room ledger row. The original outbox file remains intact. No parsing/reserialization changes uploaded bytes.
2. Validate both envelope workout IDs, inner activity UUID, RUN type, summary time/distance and disabled Strava flags. Active/interrupted recordings must be recovered/saved first. Snapshot size/SHA-256 is checked before sending. Subsequent enqueue calls reuse the original row and immutable bytes.
3. Renew the own-account ID token as needed and require its subject to match the enrollment. Before any send, query getActivity(id, mergeDuplicates:false); require matching activity/workout IDs and start timestamp, moving time and distance. Explicit null is absence; errors are never treated as absence. Planned runs also require their getWorkout Day ID still be available.
4. Request generateWorkoutSignedUploadUrl(input:{key:activityUUID,md5Hash:Base64MD5}). Validate HTTPS, the exact observed regional S3 bucket host, server-signed activity filename, checksum, policy expiry and size condition. Signing credentials and form fields stay only in memory; never store them in Room, WorkManager data or logs.
5. Commit phase uploading before the cancellable multipart POST. Use every returned form field followed by the file, and a library-generated multipart boundary. Do not forward the Runna Authorization header to S3. Redirects and transparent POST retries are disabled.
6. A 2xx transfer or lost response enters checking. Restart/cancellation while phase uploading is persisted also enters checking. Poll the authenticated activity lookup with bounded background attempts; never automatically repeat an ambiguous POST. Definite expiry/rejection that is safe to retry obtains a new signature for the same bytes. Conflicts stop sending. Matching metadata marks confirmed and removes only the upload snapshot.

The independent run-uploads.db uses Room/WAL and synchronous=FULL; existing recording schemas are unchanged. Snapshot preparation is under the archive lock; network requests never hold that recording lock. Upload work is serialized separately and runs off the main thread. The UI only sees platform-independent status through WorkoutRepository; composition connects the platform scheduler and data adapter.

## Evidence and limits

Live signing-only probes in audit/upload-contract-live.json verify the exact S3 host, UUID filename suffix, 5-minute policy, MD5 binding and 50 MiB bound; no file POST or new activity was made. audit/activity-lookup-live.json confirms that the prior authorized test activity is found with matching summary values, and a random unused UUID returns null. No signing values or tokens are retained in those reports. The old successful test is historical evidence, not an upload from this new queue.

Synthetic Android tests exercise immutable snapshots, durable database reopening, exact multipart content and checksum, absent/matching receipts, lost-response handling, interrupted POST/reopen/manual checks, expired signing, account mismatch, conflicting activity, corrupted bytes, cancellation and conflicting Strava flags. JVM tests cover contract validation, UI confirmation/observation and recording-priority cancellation. Local UI review uses a synthetic repository and never contacts Runna.

Still required: real account linking, a deliberately selected own recording uploaded from SM-L715U, Runna linkage and Pace Insights inspection, actual offline/reconnect/reboot/expiry recovery and Samsung timing/battery measurements. Third-party social sign-in remains a separate account limitation. A mismatched or rejected payload is retained for review rather than silently re-encoded or assigned a new activity ID. Cross-device simultaneous delivery is not guaranteed exactly-once by client checks alone; no server idempotency guarantee has been established. Orphan snapshots from process death before ledger insertion can be replaced for the same ID; automatic orphan sweeping is not yet implemented.

## Android scheduling reference

[Android: managing persistent work](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/manage-work) describes unique work, KEEP and cooperative cancellation. The implementation uses the same WorkManager 2.10.1 version already present in the phone module.
