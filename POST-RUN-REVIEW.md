# Post-run review (PW-007)

Saved summaries provide **Review splits** near Done. The review lists section/manual splits separately from automatic distance laps. Each row shows recorded distance, moving duration and average pace. Recorded pace bounds produce an in-range/slower/faster comparison; zero distance or moving time produces unavailable pace rather than an invented value. A targetless stage says No recorded pace target.

New recordings preserve expanded section names and SI pace bounds in the local metrics `reviewPlan` version 1 snapshot. The review reads this recorded snapshot, never the current catalog or selected workout. The native Runna payload is unchanged. Older/imported recordings without this snapshot explicitly say that targets were not saved. Invalid optional automatic-lap data yields a warning while valid section/manual splits remain available. Corrupt native split values fail review instead of becoming zero-valued rows.

Checkpoint recovery records a local `recovered` marker and the review states that only data through the last saved checkpoint is represented. Active/interrupted recordings must be saved or recovered before split review. Existing biometric fields are checked field-for-field independently of the new review metadata.

Core contracts contain portable review values. Blocking parsing/storage stays in the data repository on IO; the ViewModel handles cancellable navigation and rejects late results after a run starts. Returning to Summary restores upload/backup status observers. Native recordings use the database's metadata-only envelope and do not load route samples for split review. Legacy files use the existing bounded streaming header reader, skipping route/HR arrays; limits are 128 MiB source, 4 MiB metrics, 10,000 splits and 300 expanded targets. UI uses a lazy list with rotary scrolling.

The recorder-owner diagnostic includes constructing and serializing target snapshots. Median capture costs were 22.46 microseconds for no plan and 1.61 ms for a valid 300-section repeated plan; the latter produced 20,333 bytes. Capture occurs with the existing checkpoint process, not an added timer. This excludes disk, physical sensors and Samsung battery costs. No extra worker, cache or dependency was added for review.

Route display and missing-route/sample-gap presentation are now implemented through the separate View route action. Physical Samsung review/usability validation remains deferred. No account/API/upload action or physical device install was performed.


Historical split-only verification: 168 JVM tests and architecture checks, 53 watch-emulator tests, and both app builds/lint pass. Normal/enlarged-font UI review covers within/slower/faster pace comparisons, automatic laps, missing targets and return to Summary. The final reader rejects unsealed legacy records as well as the repository rejecting active native runs. A short emulator screen timeout interrupted one final screenshot attempt; the timeout was temporarily extended for a settled capture and restored afterward. No app lifecycle behavior was changed to accommodate that test. See audit/split-review-verification.json.

## Route review

View route reads a saved recording on IO, independently of metadata-only split review. Native samples are paged in batches of 128; legacy JSON uses bounded streaming reads. A pure reducer caps the displayed trace at 800 points while retaining endpoints, north-up aspect ratio and discontinuities across pauses, invalid/missing samples and gaps over 15 seconds. Longitude is unwrapped at the antimeridian. Empty/stationary routes are explicit and finite. Original data is never modified and no GPS points are fabricated. The trace does not claim to identify every sensor loss: data rejected before storage may not leave a timestamped gap record.

The route regression suite checks bounds, missing rows, cancellation, database reopen, equivalent native/legacy traces and late UI results. Integration testing caught a zero-count missing-sample call incorrectly marking gaps; its regression is retained. Current local verification and the physical deferral are in ENGINEERING.md.
