# Workout preview — PW-006

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Implemented locally; Samsung usability validation remains outstanding.

Choose workout now opens a preview before changing the selected run. It shows all ordered stages, including each expanded repeat, distances or durations, pace ranges and one-sided pace bounds. A missing numerical pace target is labelled explicitly. Use workout selects that reviewed revision and prepares GPS through the existing permission flow; it does not start recording. Back returns to the catalog. Preview workout on Ready shows the already-selected offline snapshot without offering a redundant selection action.

Pure distance plans expose only total distance; pure timed plans expose only total duration. Mixed plans label the sum of distance sections and the sum of timed sections separately, and explain that total distance depends on pace. Missing, removed and locked workouts display a reason and cannot be selected; blank provider reasons receive a fallback.

Preview loading is local I/O behind WorkoutRepository. Only immutable stage data and a revision fingerprint reach presentation. RecordingFiles validates the catalog and expands repetitions through the existing WorkoutPlan parser (at most 300 stages). The screen uses a lazy list; only visible stages are composed. Totals require bounded linear sums. The loaded preview remains in UI state instead of repeatedly reading storage. There is no new network request, process, global cache or dependency.

Selection re-reads the same stable workout ID, checks availability and compares its SHA-256 revision before atomically writing that exact plan snapshot. A changed workout requires reopening the preview; selection never silently substitutes new targets. Refresh still leaves the selected snapshot unchanged. Broader pre-run staleness warnings for an already-selected snapshot remain part of PW-002/PW-030.

Tests cover repeated ordering and targets, mixed/pure totals, unchanged selection while browsing, selected offline snapshot retention, changed revisions, unavailable/missing descriptions, explicit selection/preparation, Back navigation and a delayed load after recording starts. The normal and enlarged-font emulator reviews exercise repeats through the final stage, selection, selected-snapshot review and unavailable detail. Catalog refresh/offline regressions use the updated flow. These checks do not establish sensor, battery or outdoor performance on Samsung.
