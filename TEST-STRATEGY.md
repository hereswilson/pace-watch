# Testing strategy and oracle review

Reviewed 2026-09-25; policy reaffirmed 2026-10-09. This is a bounded review of test value, not a new certification or an A+ claim.

## Strategy for this app

Use a testing trophy, adapted for a sensor-driven Android app. The [web.dev comparison](https://web.dev/articles/ta-strategies) describes the trophy as static analysis, focused unit tests, an emphasis on integration, and a small UI/E2E layer. That is the closest fit here. The exact mix below is our recommendation for this repository; no numerical ratio or coverage target is implied.

| Layer | What earns its place here | When to run |
|---|---|---|
| Static analysis | Kotlin compiler, lint, formatting, executable module/architecture rules | Affected build; full gate at a milestone |
| Focused unit tests | Independent pace/time/distance/elevation calculations, threshold boundaries, pause invariants and deterministic state-machine faults | Relevant domain/presentation change |
| Component/integration | Real repositories and codecs with fixed inputs; real files/Room/Keystore; command ownership, recovery, queue/account isolation and exported artifacts. Fake the external transport/sensors where necessary, not the behavior under test. | Affected recording, persistence, auth, upload or lifecycle contract |
| Small release/UI layer | Start/pause/resume/finish/save/reopen; failed-save recovery; offline plan start; phone export; native keyboard and permission handoff where unit tests cannot establish behavior | Related platform/UI changes and final release milestone |
| Physical/manual acceptance | Measured outdoor distance/pace, ambient return, battery/thermal, audio/haptics, wet-hand usability and a real linked Runna journey | Explicitly authorized device/service session; remains separate from emulator passes |

Do not turn every arithmetic or error-case combination into an emulator journey. Conversely, a mocked repository result is not evidence that Room, Android permissions, the keyboard, or Runna itself works. Pure numeric running logic still deserves strong fast tests even though the overall emphasis is integration. Avoid a UI-heavy crab/ice-cone approach as the default; the recent keyboard and profiling work demonstrates its cost in this project. Honeycomb's microservice emphasis does not match this app's architecture.

## Platform guidance and dependency upgrades

Our trophy adapts the [Android testing guidance](https://developer.android.com/training/testing/fundamentals/strategies): select the lowest layer that provides sufficient feedback, keep component/feature checks fast, and use optimized release binaries for critical release journeys. Google describes a pyramid by test size; our integration emphasis does not mean a majority of slow end-to-end emulator tests.

Adversarial cases belong at the boundary they exercise: duplicate/stale commands, cancellation, malformed inputs, partial writes and uncertain network delivery. Independently assert retained data, identity, timing or explicit failure. No fixed test ratio, blanket coverage target, or implementation-derived expectation establishes quality.

Dependency upgrades follow [DEPENDENCY-UPGRADES.md](DEPENDENCY-UPGRADES.md). Existing contracts are the regression baseline; add a test only for a missing changed-platform contract. Major build/runtime upgrades require the full local gate, relevant real Android integration and the optimized recording journey. Physical Samsung and live Runna results remain separate.

## Up-front contracts, incremental executable tests

[ACCEPTANCE-TESTS.md](ACCEPTANCE-TESTS.md) specifies the remaining batches before implementation. Reuse applicable coverage, then write the smallest missing test for the active batch. Demonstrate the intended assertion failure before fixing a defect; an already-passing expectation needs no artificial production change. Complete that batch before implementing another. Measurement prerequisites and live-service acceptance remain explicit; simulated tests cannot close them.

## Enforcement for future changes

[AGENTS.md](AGENTS.md) makes this the repository's development policy. Use the
[PR review checklist](.github/pull_request_template.md) for local changes as well
as pull requests: name the observable contract, the failure a test should catch,
the independent expectation, the relevant real boundary, and the actual evidence
or remaining gap. Existing tests can satisfy a change; no test-count quota or
forced new test file is required.

The automated gate already runs repository checks, formatting, compilation,
architecture rules, JVM tests, lint and coverage reporting through
`./verify.ps1`. The GitHub workflow also invokes the same report validator, which
rejects missing module reports, failed tests and absent/unexercised critical
coverage classes. This checks the evidence pipeline, not a coverage percentage.

The tooling test discovery now includes a small oracle-independence regression:
it runs the actual startup contract tests against an in-memory incorrect activity
marker and requires the expected assertion failures with no errors or skips.
Normal contract tests must also pass. Reintroducing fixtures derived from the
parser's marker makes this guard fail. It changes no source files and adds no
dependency or whole-repository mutation run.

Automation cannot establish that every test has a meaningful independent oracle
or that a mocked boundary needs a real Android test. Those are mandatory review
judgments, not something a ratio or source-text linter can certify. Document any
unavailable Android/physical/live-service acceptance; do not mark it passed.
The workflow is prepared but has not run on GitHub, and no remote branch
protection exists for this local-only repository. A required hosted status check
can be configured when a remote is chosen.

## What the audit found

Inspected 18 complete JVM/Python test files plus selected Android storage/upload and account/presentation examples. This was a targeted sample, not a random sample or whole-suite count of tautologies. It does not support calling most tests tautological. The clearest issue was shared or weak expected results, rather than literal assertions of a value against itself.

| Test | Previous blind spot | Replacement |
|---|---|---|
| tools/test_startup_metrics.py | Test logs imported the parser's MARKER. A wrong activity name changed both parser and fixtures, so all four tests still passed. | Independent fixed Android log prefix. The same mutation now triggers assertion failures while the normal tests pass. |
| AccountLinkTest.versionOnePacketsMatchIndependentWireFixtures | Encoder-to-decoder round-trip alone could hide coordinated changes to the wire format; it also omitted an independent hello-packet contract. | Fixed synthetic version-1 offer/hello/receipt packets. Check decoding those packets and parse encoded JSON independently to check field names, values and version; keep wrong-receipt and redaction checks. |
| RecordingFilesTest.readsFrozenRecordingContractWithoutSidecar | The purported legacy input came from today's envelope writer, so it did not independently pin the stored format. | A literal synthetic pre-sidecar recording with exact identity/title/timestamp/distance/moving-time/speed expectations, plus unchanged source bytes. It is a format fixture, not a captured personal recording. |
| BiometricsPerformanceTest.delayedSamplesTruncateTheProvisionalTail | Compared two branches of the same summary method; a shared arithmetic defect could affect both. | Hand-calculated 4 seconds at 140 BPM plus 15 seconds at 180 BPM: 19,000 ms coverage, 171.57894736842104 BPM average, 180 maximum, and no further coverage after expiry. |

Retained tests that already earn their cost:

- CurrentPaceTest: fixed numeric result, exact freshness boundary, and a specified cue timeline.
- RunSessionTest, MigrationBehaviorTest, AutomaticTcxLapsTest: independently expected moving/elapsed time, distance and section/lap behavior.
- RecordingPersistenceTest and RecordingFilesTest: actual files, partial-write failure, retained checkpoint, retry and no publication of unfinished data.
- PhonePresentationTest and PhoneAccountTest examples: pending operations, duplicate suppression, cancellation and stale-result races. A call count is useful when duplicate save/login is the defect being prevented.
- StreamingSessionTest and the broader cached-versus-full-scan test: differential checks remain useful for optimization equivalence. They complement independent numeric tests; they cannot establish correctness alone.
- MaterialPresentationTest source rules belong to static policy checks. They do not certify actual appearance. Existing native visibility and layout checks provide different evidence.

Complete files inspected: MigrationBehaviorTest, RunnaContractTest, MaterialPresentationTest, RunTextTest, StorageStatusTest, CurrentPaceTest, test_startup_metrics.py, RunUploadContractTest, StreamingSessionTest, AutomaticTcxLapsTest, AccountLinkTest, RecordingPersistenceTest, PhonePresentationTest, RunBiometricsTest, RunSessionTest, PlanCatalogTest, BiometricsPerformanceTest and RecordingFilesTest.

## Rule for future additions and removals

Before keeping a test, identify the user-visible or boundary contract and a plausible defect that should make it fail. Build expected values from that contract, a fixed versioned fixture, hand calculations, or an independent invariant. Do not generate expected output using the production transformation being tested. A before/after equality can still be correct evidence of immutability; a round-trip can still be a useful supplement.

Replace an assertion with a stronger one before deleting its unique protection. Remove duplicate implementation checks only when another check demonstrably covers the same contract. Use a small deliberate mutation when an oracle is suspect; do not introduce a large mutation-testing framework or require whole-repository mutation runs. Do not chase test counts or a blanket coverage percentage.

The initial oracle review changed tests only. No new test dependency, device session, live authentication, application feature or production behavior is introduced. Remaining API/physical acceptance and unrelated tracker items stay open. See verification/test-oracle-review.json for this batch's verification outcome.

## Auth fixture follow-up (2026-10-10)

RunnaContractTest and RunnaPasswordAuthTest now pin synthetic token issuer/client values independently of production constants. The phone request ClientId expectation is also fixed independently. A positive identity/subject assertion reports rejection of the known synthetic identity directly; existing expiry, invalid-token, challenge, cancellation and response/error checks remain.

Before the fix, all ten tests passed with both incorrect identity constants when their production-derived values moved with the fixtures. After the fix, all ten pass normally and four isolated production-only faults (client and issuer in each module) fail at the intended acceptance assertion. Test fixtures and original compiled artifacts remain unchanged during those probes. This is targeted oracle evidence, not a whole-suite mutation score.

[verification/auth-oracle-fix.json](verification/auth-oracle-fix.json) records the commands, assertion locations and retained raw logs. No production behavior, dependency, storage format or live Runna interaction changed. The broader upgrade evidence remains applicable; the full application/device suites were not repeated for this test-only correction.
