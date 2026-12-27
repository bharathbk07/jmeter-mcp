# Native approval hotfix evidence — 27 December 2026

JMeter 5.6.3, Corretto 21, Apple Silicon; exact JAR SHA-256 `f7c7dd5b805f26d767c79f7985b877ec7ed6c1babb8ec7683a6e8d03cad1ccbb`.

- Reported symptom: protected open_plan returned declined without rendering a dialog. Inspection of the pinned Swing confirmation signature and bytecode verified the third parameter is a cancellation predicate; previous code incorrectly passed live.
- Disposable native fixture: denied open displayed actual Confirm agent action and clicking Deny preserved the exact snapshot. Clicking Allow without force preserved a dirty test plan. Exact synthetic fixture alone was explicitly approved with force, and the replacement native JMX opened with revision increment. No user plan involved.
- Same native local lifecycle: 60 tools, native non-destructive edit, default-off, pairing allow/deny, unpaired rejection, stop/restart and old-session invalidation, unsaved synthetic tree preservation.
- Unit tests: 2 passed. Packaged standalone: expanded authenticated tools, 15 guarded; stale literal 1/2 then approved correlation fresh 2/2; owned token and daemon cleaned up.
- No actual user JMX opened, no external target contacted. Linux hotfix CI pending.

Reproduce using `tests/labs/gui_local_control_lab.py` and `tests/labs/package_lab.py` against a clean distribution and the release JAR.
