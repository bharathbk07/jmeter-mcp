# Multiple scripts in the same Test Plan

Create and run several user journeys **inside one native JMeter Test Plan**, rather than maintaining multiple independent JMX files. Every journey has its own Thread Group workload; share reusable transactions without copying the HTTP requests. This feature is included in the experimental v0.14.0 JAR; verified in native local synthetic fixtures.

## Example layout

```text
Test Plan
├── Test Fragment: Shared modules
│   └── TXN_Shared (Generate parent sample)
│       └── HTTP_Shared
│           ├── HTTP status assertion
│           └── Business assertion / optional correlation extractor
├── Thread Group: Journey A (its own threads, ramp-up, loops)
│   ├── Module Controller: Call shared → TXN_Shared
│   ├── TXN_A (Generate parent sample)
│   │   └── HTTP_A → assertions / correlation
│   └── Simple Data Writer: Journey A results → A.jtl
├── Thread Group: Journey B (its own threads, ramp-up, loops)
│   ├── Module Controller: Call shared → TXN_Shared
│   ├── TXN_B (Generate parent sample)
│   │   └── HTTP_B → assertions / correlation
│   └── Simple Data Writer: Journey B results → B.jtl
└── Simple Data Writer: Combined results → all.jtl
```

![Actual original JMeter GUI authored through MCP](../media/v0.14/native-same-plan-multi-group.png)

The shared transaction is **defined once**, and referenced by both groups. Assertions and thread-local JMeter variables remain native; do not assume a value extracted in one thread or group becomes available in another. Reuse the workflow, not session secrets.

## 1. Create and reuse

Connect in embedded GUI mode. Check `get_runtime_info.guiSharedTransactionModulesSupported` and `guiScopedCsvListenerSupported`; both must be true. Configure an explicit writable test-artifact workspace (`jmeter.mcp.workspace`) before creating result writers.

Use `get_tree_state` with `include_revision=true`, then pass `expected_instance_id` and `expected_revision` for each edit. Refresh the snapshot after every successful edit.

- Add a normal Thread Group per journey, giving it a unique name. Configure each group's own users, ramp-up and loops with native properties. Keep **Run Thread Groups consecutively** unchecked to run them together (the fixture proved actual overlap).
- Add `TestFragmentController` under the Test Plan, then `TransactionController` directly under the fragment with config `{"TransactionController.parent":true}`.
- Add requests, assertions, extractors and parameterization beneath that shared transaction as appropriate. For this source follow-up, only a direct enabled Transaction Controller in a top-level fragment is a permitted module target. Nested module references are not added by this workflow.
- Add `ModuleController` directly under the journey's Thread Group with the exact current target path in `config.ModuleController.target_id`. Do not manually construct the internal path. If a shared controller is renamed or moved, review its module references before running.

Example module call (replace instance/revision and names with your actual tree):

```json
{
  "element_type": "ModuleController",
  "parent_id": "Test Plan/Journey A",
  "name": "Call shared",
  "config": {"ModuleController.target_id": "Test Plan/Shared modules/TXN_Shared"},
  "expected_instance_id": "<instance from snapshot>",
  "expected_revision": 12
}
```

## 2. Collect results and run

Add a native `SimpleDataWriter` to the Test Plan for all results and optionally one inside each Thread Group for isolated results. Set `config.filename` to a **new** scoped `.jtl` filename such as `all.jtl` or `journey-a.jtl`. Native CSV subresults are enabled so both parent and child HTTP rows are saved. Response/assertion messages are included for the native HTML report; they may contain sensitive details. Request/response bodies and headers are not enabled. Keep JTL files private.

Use lightweight data writers instead of View Results Tree during load. For troubleshooting, native View Results Tree and Summary Report can be used with tiny functional replays; they are not recommended for sustained load.

Explicitly save the plan. Review target, group counts, ramp-up, loops/duration and unique output paths. Call `run_test` with current instance and revision; the **normal native confirmation dialog** requires explicit approval. The native engine honors the configured groups, rather than launching two separate JMeter processes. Poll `get_execution_metrics`, and call `stop_test` only to intentionally stop the test. The GUI run is for bounded validation; use the saved native JMX in CLI/non-GUI for sustained load.

Before a subsequent run, set each Simple Data Writer's filename through `update_element_property` with `property: "filename"` and a new scoped value. Save explicitly. Existing absolute writer output paths are refused by the GUI run guard to avoid mixing results.

## 3. Analyze per journey and overall

Call `analyze_jtl` once on the **combined** JTL. Do not concatenate combined and per-group files; that double-counts identical observations.

```json
{
  "jtl_file": "all.jtl",
  "thread_groups": ["Journey A", "Journey B"],
  "parent_transaction_labels": ["TXN_Shared", "TXN_A", "TXN_B"],
  "http_request_labels": ["HTTP_Shared", "HTTP_A", "HTTP_B"]
}
```

Supply all three arrays, using exact unique standard local Thread Group names and disjoint, complete label classifications. The shared labels appear once per list, not once per group. The report calculates per-group and total counts, error percentages, average, p50/p90/p95/p99, and separate **transaction TPS** and **HTTP RPS** with the same observed interval denominator. Percentiles are pooled from raw samples, not averages of group percentiles. Unmatched threads and unclassified labels are rejected; missing populations return unavailable rates/latency. Remote worker thread naming, custom thread group plugins, nested/redirect subresult classification and managed multi-group scope need further validation.

Use `generate_html_dashboard` on the combined JTL for the normal native JMeter report. Its charts/parent exclusions follow JMeter's own defaults; the group-aware MCP analysis is the basis for distinct HTTP versus parent populations.

## Verified example

The two local native groups both reached the same shared HTTP endpoint at the same time, proving they overlapped. Each ran its own request afterward. A deliberate HTTP 200 business failure in Journey B produced:

| Group | HTTP samples | Parent samples | HTTP errors | Parent errors |
| --- | ---: | ---: | ---: | ---: |
| Journey A | 2 | 2 | 0 | 0 |
| Journey B | 2 | 2 | 1 | 1 |
| Combined | 4 | 4 | 1 | 1 |

These eight JTL rows represent four actual HTTP requests and four parent rows, **not eight HTTP requests**. Reproduced on a fresh second run with old files unchanged. See [measured evidence](../../evidence/macos-gui-multi-group-2026-12-27.md).

```sh
python3 tests/labs/gui_multi_group_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar "$PLUGIN_JAR" --java-home "$JAVA_HOME"
```

The disposable native GUI fixture uses an injected **test-only** gate to test approval denial and approved execution without shipping any auto-approval path. Production confirmation dialog lifecycle is not independently verified here. Managed distributed multi-group execution and standalone-only shared-module authoring remain pending; group JTL analysis is shared between modes.
