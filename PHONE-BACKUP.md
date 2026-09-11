# Phone backup and document export

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Status: implemented locally; physical Samsung watch installation and wireless round-trip verification remain open under PW-005. This is a recording backup flow, not Runna sign-in or completed-run upload.

## Use

Install the watch APK from `app/build/outputs/apk/debug/app-debug.apk` on the watch and the companion APK from `phone/build/outputs/apk/debug/phone-debug.apk` on the paired Android phone. Both use `dev.wilson.pacewatch` and matching signing certificates. The companion was installed on the connected SM-S947U; the watch was not advertising debugging. No synthetic recordings were installed on the physical phone.

On the watch, open a saved run, scroll to Phone backup, and choose Send to phone. Open Pace Watch on the phone. Use Check phone receipt on the watch to distinguish queued work from a confirmed, stored phone copy. The phone can save TCX or a full ZIP through Android's document picker. Cancelling the picker leaves the backup intact. Unavailable delivery can be retried with Send to phone; a receipt records a successful delivery, not a perpetual guarantee that the phone copy still exists after app removal or clearing storage.

## Contract and retention

`/pace-backup/v1/offer/{recordingId}/{sha256}` carries the ZIP as a Data Layer Asset plus a retry timestamp. IDs and digests are strictly validated. The ZIP contains exactly `manifest.json`, `recording.json`, `metrics.json`, and `activity.tcx`. The manifest has version 1, recording identity, display summary, and the SHA-256/size of each payload file.

Only sealed, readable recordings can be packaged. The watch retains its canonical JSON and local package. Packages are streamed, synchronized to disk and atomically replaced. The phone bounds compressed and extracted data to 256 MiB, rejects unexpected/duplicate paths and invalid metadata, verifies hashes, synchronizes files, and atomically commits an immutable version directory. Receipts are published only after that commit. Retries reuse verified copies; a damaged copy is replaced only after a fresh delivery verifies, with the damaged directory retained separately. Abandoned incoming scratch directories are cleaned during serialized receipt processing.

`/pace-backup/v1/receipt/{recordingId}/{sha256}` carries `receivedAt`. After publishing a receipt, the phone deletes the Data Layer transport item, not the local recordings. Original recordings are never automatically deleted. The watch explicitly checks the matching receipt and persists it. Sending and receipt checks are cancellable presentation jobs; navigation stays responsive. A cancelled or timed-out send may need retry and never claims receipt.

Phone background receipt processing uses WorkManager, including transient-error retry. Invalid packages fail without receipt. Document saves recheck the selected file's digest before streaming it to the chosen content URI. Failed saves may leave an incomplete destination document; the verified phone backup remains.

## Architecture and checks

`:core` holds platform-independent UI contracts. `:backup` is a JVM package/verification library with no Android or recorder dependency. Watch data adapters own packaging and Data Layer calls. The phone uses a contract-driven ViewModel, IO repository, and platform worker/document host. Layer tests prevent presentation and running logic from reaching backup IO. Neither app ships a TCX-parser dependency; the independent reader is audit tooling only.

Use `build.ps1 -Tasks testDebugUnitTest,lintDebug,assembleDebug` for both app builds/checks. The watch test task also runs core and backup tests. Run instrumentation separately with an explicit ANDROID_SERIAL and `:app:connectedDebugAndroidTest` or `:phone:connectedDebugAndroidTest`. The historical unqualified connectedDebugAndroidTest still means watch. The wrapper rejects mixed modules, missing serials, and a device whose watch/phone feature disagrees with the requested module.

Evidence: `audit/phone-backup-verification.json`, `audit/phone-backup-red.xml`, instrumentation logs, `review_phone.py`, `review_phone_transfer.py`, and `ui-review/*backup*`. A synthetic 5 km/30-minute recording was produced through the actual watch archive and TCX exporter, accepted by the phone storage path, saved through the actual DocumentsUI, and compared byte for byte. Garmin schema validation and python-tcxparser independently confirmed totals and 601 HR samples. Tests cover malformed packages, identity/hash errors, retry, corruption repair, abandoned scratch cleanup, cancellation, source retention, and layer boundaries. Fonts were reviewed at 1.0 and 1.3 scale.

Remaining gates: the real radio link, offline reconnect, process interruption during Data Layer delivery, receiver/background timing, real long-run transfer/battery costs, and physical watch installation. Local fixture transport is not proof of these gates. TCX limitations remain documented in IMPLEMENTATION.md; full ZIP preserves the source contract. Authentication and Runna upload stay in PW-001/PW-003.

References: [Data Layer synchronization](https://developer.android.com/training/wearables/data/sync), [client types](https://developer.android.com/training/wearables/data/client-types), [Asset file-descriptor ownership](https://developers.google.com/android/reference/com/google/android/gms/wearable/Asset).
