## Behavior and risk

What observable contract changes, and what plausible failure must be caught?

## Testing trophy review

- [ ] Selected the smallest useful layer; named the test(s) and why they catch the failure.
- [ ] Expected results are independent of the production transformation. Round-trips/differential checks have independent support where needed.
- [ ] Changed recording/storage/account/upload/lifecycle boundaries have relevant real component/integration evidence, or an explicit remaining acceptance gap.
- [ ] Android or UI/release checks cover platform-dependent behavior where needed; explain if not applicable or deferred.
- [ ] Removed/replaced tests retain unique protection, or explain why the contract no longer applies.

- [ ] Dependency/SDK changes pin publisher-verified stable versions or document a maintained-line exception, cover changed platform contracts, and retain real-boundary/release evidence.

## Verification

List commands and outcomes, any pre-fix failure or deliberate fault, reused evidence,
and remaining gaps. Mark review items only after checking them; explain items that
are not applicable. Do not equate counts/coverage or emulator passes with complete
or physical-watch acceptance. See [TEST-STRATEGY.md](../TEST-STRATEGY.md).
