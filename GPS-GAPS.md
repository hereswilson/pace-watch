# GPS gap acceptance

Before the change: a route fix between distance observations separated by more than 15 seconds must not acquire an invented instantaneous distance/speed. Once such a wide bracket is known, discard that unmatched fix, count it honestly, and continue to newer fully matched fixes. Exactly 15 seconds remains permitted. This is a conservative application policy aligned with the existing route gap and historical speed age windows, not an Android guarantee of sensor accuracy.

Do not change Health Services cumulative distance or replace it with geographic point-to-point distance. Current pace must become unknown after its existing five-second freshness window and recover from a fresh speed sample. Missing GPS does not require discarding trustworthy native distance/speed readings. Test both exact boundary values and a 59-second metric gap through the production native adapter; geographic coordinate jumps must not inflate native distance or pace.

## Implementation and scope

RunSession now rejects route-distance interpolation across a bracket wider than 15,000 milliseconds. It also rejects a derived route speed from such a wide bracket when no recent native speed is available. Exact distance with a fresh speed remains valid, and short-gap interpolation retains moving-time handling. Rejected pending fixes increment the existing dropped-route count and cannot block newer matched fixes. Section-boundary calculations and native cumulative distance are unchanged.

The regression was red before the change: a 15,001-millisecond gap produced three route points where only two were justified. The paired test covers exactly 15,000 milliseconds, 15,001 milliseconds and 59 seconds; another checks recovery after an exact-distance observation lacks a trustworthy speed. Native SDK replay checks stale current pace followed by fresh recovery and preserved cumulative distance. A separate geographic-jump fixture proves that raw coordinates are not summed into pace/distance; it does not claim raw coordinate outliers are filtered. Visual outlier handling remains an explicit open question.

The bounded reconstruction policy can omit a point that could have been resolved by data arriving in a later callback. This is deliberate once a wide metric bracket is known: retain honest missing-route information instead of presenting a long-interval estimate as that point's speed/distance. Raw metrics already committed before the omission are preserved. No payload schema or runtime dependency changed.

## Verification

The final full gate passes with 188 JVM tests, architecture rules, formatting, coverage report, both debug builds and lint. All 68 ordinary watch Android tests pass, including the two new native replay cases. The targeted `wide-route-gap` mutation disables the new distance-bracket guard; the intended boundary assertion fails, and the runner restores the source byte-for-byte before the successful final gate. Earlier targeted mutations remain historical evidence, not newly rerun here.

Reproduce with `verify.ps1` and the standard emulator runner after building `:app:assembleDebugAndroidTest`. For the deliberate fault, run `tools/mutation_smoke.py --case wide-route-gap` alone with no other build/editor changing source, then run the full gate. Omitting `--case` runs all listed mutations. Evidence and APK identity: [gps-gaps.json](verification/gps-gaps.json).
