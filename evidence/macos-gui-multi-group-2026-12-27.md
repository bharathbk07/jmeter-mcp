# Same-plan concurrent native workflows — 27 December 2026

Apple Silicon macOS, JMeter 5.6.3, Java 21, Feather Wand 4.1.1, bridge 0.14.0, experimental JAR SHA-256 `1e22cf3d56ae90f8eaeb0802e258ef0fba8c1b6d8b5f96ea56496923814ec949`. Real original JMeter native Swing GUI, synthetic bounded loopback HTTP API. Test-only approval gate is excluded from the plugin. No production target or live organization data.

![Actual native same-plan fixture; title path cropped](../docs/media/v0.14/native-same-plan-multi-group.png)

## Measured acceptance

| Check | Observed |
| --- | --- |
| Structure | 1 Test Plan, 2 native Thread Groups, 1 Test Fragment, 3 parent Transaction Controllers, 2 Module Controllers, 3 native CSV writers |
| Reuse | Shared transaction defined once, actual saved ModuleController paths point to same native transaction |
| Denial | Denied run sent no HTTP traffic; stale revision refused |
| Concurrent execution | Local shared endpoint barrier required both groups to arrive together; barrier passed |
| Native result files | 8 combined JTL rows, 4 each in group A/B |
| Group A | 2 HTTP, 2 parents, zero errors |
| Group B | 2 HTTP, 2 parents, one HTTP and one parent error (same intentional business failure) |
| Combined | 4 HTTP, 4 parents, 1 HTTP error and 1 parent error; separate rates and raw-population latency percentiles |
| Missing evidence | Parent-only JTL HTTP latency/RPS unavailable; unobserved labels returned |
| Invalid classification | Unmatched group, incomplete labels and overlapping labels rejected |
| Second run | New writer filenames, eight new combined rows; original result file byte-identical; existing path rejected |
| Native HTML dashboard | Original JMeter HTML report generated from combined JTL |
| Native CLI reopen | Saved single JMX loaded by stock CLI; module paths resolved and both groups ran concurrently again; all eight result rows recorded |
| Regression | 7 unit tests; native GUI authoring save/reopen and HTTP-200 business-negative; differential correlation denied/cancel/stale/fresh replay; standalone engineering/HAR/managed/HTML/JTL/SLA/baseline/workload/live thread results passed |

The one business-negative response returned HTTP 200 with `{"ok":false}`; it is not a network error. Four actual HTTP requests and four transaction results per run must never be added together as eight HTTP calls. The group-aware analysis uses a common observed interval, not a steady-state capacity measure; its native dashboard may exclude parent results according to JMeter defaults.

[User guide](../docs/guides/MULTI_GROUP_PLAN.md) · [Reproducible native fixture](../tests/labs/gui_multi_group_lab.py) · [Actual tool schemas](../docs/tools-v0.14.json).

Scope: native embedded GUI local authoring/run, common group JTL analysis and stock CLI reopen. Production native dialog has not been manually accepted in this run; remote distributed group execution and managed profile expansion are not qualified.
