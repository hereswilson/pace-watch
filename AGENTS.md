# Development rules

Follow [TEST-STRATEGY.md](TEST-STRATEGY.md) for test design and
[ENGINEERING.md](ENGINEERING.md) for commands and platform limits. The testing
trophy is the default: static checks, focused domain units, substantial real
component/integration coverage, and a small critical UI/release layer.

For each behavior change:

1. State the observable contract, a plausible failure, and the smallest test
   layer that can detect it. For a bug fix, reproduce the failure before fixing
   it when practical; disclose when that was not possible.
2. Use independent expected values: hand calculations, fixed synthetic/versioned
   fixtures, or invariants. Do not compute the expectation with the production
   transformation under test. Round-trips and differential checks supplement
   independent checks; they do not replace them.
3. Changes crossing recording, persistence, account, upload, or lifecycle
   boundaries need relevant component/integration evidence with the real
   repository, codec, storage, or coordinator under test. Fake external sensors,
   transports and clocks as needed. Reuse an existing test when it already
   detects the failure; do not add a test merely because a file changed.
4. Use Android tests when correctness depends on Room, Keystore, permissions,
   services or platform lifecycle. Use UI/release tests for important journeys
   and platform interactions that lower layers cannot establish. If unavailable,
   record the missing acceptance explicitly; mocked tests do not close it.
5. Run targeted checks during iteration. Run the broader gates required by
   ENGINEERING.md when shared risk or a milestone warrants them. Do not rerun
   the full suite for every edit or documentation change.
6. Before removing a test, identify the retained check for its unique contract
   or explain why that contract no longer applies. For a suspect oracle, try a
   small deliberate fault and require a relevant assertion failure, not merely
   a compiler, setup or infrastructure error. Never weaken a check to get green.
7. Review the diff using .github/pull_request_template.md, even for local work.
   Report the checks actually run, reused evidence and remaining gaps. Test
   counts and coverage percentages are measurements, not completion criteria.

Keep changes within the bounded execution policy in IMPROVEMENT-TRACKER.md:
30 elapsed minutes per batch, 20 minutes/two hypotheses per investigation, and
no automatic continuation into another batch. The broader A+ goal remains
paused unless the user resumes it. Physical-watch/live-service acceptance stays
separate and is never inferred from emulator or synthetic results.

For remaining goal work, select the next ready authorized batch in
[REMAINING-BATCHES.md](REMAINING-BATCHES.md). Reuse applicable evidence first,
retain blocked criteria, and do not silently add batches or follow superseded
next-step suggestions in historical reports. Planning alone does not authorize
execution or resume automatic goal work.
