# MCP tool reference — v0.14.0

60 tools discovered from the authenticated native GUI on Apple Silicon. [Exact live JSON schemas](../tools-v0.14.json) come from tools/list. Standalone shares the toolkit but some descriptions/guards differ. Check tools/list on the selected runtime; availability is not proof of full qualification.

**Safety:** get_test_results and find_correlation_candidates execute the current plan, not passive reads. GUI differential correlation requires an approved isolated native loopback profile; see [live GUI correlation](../guides/GUI_CORRELATION.md). Standalone and HAR workflows are separate. Destructive approval, revision, exact digest and workspace scope are separate checks. Never retry stale actions or bypass a denial.

## Runtime and inspection

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `get_runtime_info` | None advertised; see conditional requirements | Read JMeter runtime version, Java version, bridge version, instance ID, mode and tool capabilities |
| `get_tree_state` | None advertised; optional `include_revision=true` (embedded GUI only) | Returns the tree; optional atomic GUI JSON with element ids, revision, owner instance and dirty state. |
| `get_element_config` | `element_id` | Returns the properties of the element identified by element_id. |
| `get_element_children` | `element_id` | Returns the direct children of the element identified by element_id. |
| `get_element_schema` | `element_type` | Returns valid parents and common property keys for a catalogued JMeter element type. |
| `list_java_sampler_clients` | None advertised; see conditional requirements | Lists the full class names of loadable Java Request clients on this JMeter installation and the current Test Plan's classpath |

## Native authoring and guarded mutations

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `add_element` | `element_type`, `parent_id`, `expected_instance_id`, `expected_revision` | Adds a new JMeter element of the given type under the specified parent element |
| `update_element_property` | `element_id`, `property`, `value`, `expected_instance_id`, `expected_revision` | Sets a single scalar property on an existing JMeter element |
| `set_property_list` | `element_id`, `property`, `values`, `expected_instance_id`, `expected_revision` | Replaces a flat string-list property (currently ResponseAssertion's Asserion.test_strings patterns) with the given values, in full |
| `set_structured_property_list` | `element_id`, `property`, `entries`, `expected_instance_id`, `expected_revision` | Replaces a structured list property (HTTP headers, User Defined Variables/HTTP parameters, an HTTP Request's own parameters, or HTTP Authorization entries) with the given entrie… |
| `delete_element` | `element_id`, `expected_instance_id`, `expected_revision` | Deletes an element (and, with force, its subtree) from the test plan |
| `toggle_element` | `element_id`, `enabled`, `expected_instance_id`, `expected_revision` | Enables or disables a JMeter element (disabled elements are skipped when the test runs) |
| `move_element` | `element_id`, `new_parent_id`, `expected_instance_id`, `expected_revision` | Moves an element to become the last child of another element |
| `duplicate_element` | `element_id`, `expected_instance_id`, `expected_revision` | Duplicates an element (and its subtree) as a new sibling immediately after it, under the same parent - the same result as JMeter's own Copy+Paste/Duplicate menu command |
| `rename_element` | `element_id`, `new_name`, `expected_instance_id`, `expected_revision` | Renames an element |
| `reorder_element` | `element_id`, `new_index`, `expected_instance_id`, `expected_revision` | Repositions an element among its current siblings (0-based new_index), without changing its parent |
| `save_plan` | `expected_instance_id`, `expected_revision` | Saves the current test plan to a .jmx file - the same action as JMeter's own 'Save'/'Save As' toolbar buttons |
| `open_plan` | `file_path`, `expected_instance_id`, `expected_revision` | Opens a .jmx file, replacing the entire current test plan - the same action as JMeter's own 'Open' toolbar button |
| `import_plan_content` | `jmx_content`, `expected_instance_id`, `expected_revision` | Replaces the entire current test plan with a complete JMX document passed as text (the XML a .jmx file contains, root element <jmeterTestPlan>) |

## Correlation, parameterization and API authoring

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `find_correlation_candidates` | `expected_instance_id`, `expected_revision` | GUI: approved two-session isolated native replay, reports changing JSON fields and unique later literal arguments. Standalone keeps its existing behavior. |
| `apply_correlation` | `scan_id`, `candidate_ids`, `expected_instance_id`, `expected_revision` | GUI: apply exactly one reviewed candidate from the latest scan, inserts native JSON extractor and updates the consumer. No automatic save or replay. |
| `parameterize_values` | `element_id` | Scans a selected element and subtree for hard-coded parameterization candidates |
| `analyze_multi_session_correlation` | `har_files` | Compare two or three clean-session HAR captures of the same ordered flow |
| `convert_har_to_jmx` | `har_file`, `output_jmx` | Use the existing HAR importer and native JMeter SaveService to generate a new one-user JMX draft, without opening or running it |
| `preview_api_definition` | `source_file`, `source_kind` | Read bounded local API definition metadata and exact source digest, without fetching URLs, script execution, variable values, request bodies or auth credentials. |
| `convert_api_definition_to_jmx` | `source_file`, `source_kind`, `source_sha256`, `target_origin`, `steps`, `output_jmx` | Generate native JMeter draft from an explicitly ordered reviewed API operation selection |
| `prepare_managed_csv_plan` | `plan_file`, `output_jmx`, `variable_names` | Create a new native JMX draft with one managed CSV Data Set Config and reviewed header variable names; original JMX unchanged |

## Native and managed execution

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `run_test` | `expected_instance_id`, `expected_revision` | After native confirmation, starts the exact current GUI plan with its configured Thread Groups; returns immediately. |
| `stop_test` | None advertised; see conditional requirements | Stops the currently running test - the same action as JMeter's own 'Stop'/'Shutdown' toolbar buttons |
| `get_test_results` | None advertised; see conditional requirements | Runs the current test plan in a private embedded engine (independent of whatever listeners are already in the plan) and blocks until it finishes or times out, then reports back … |
| `get_execution_metrics` | None advertised; see conditional requirements | Live native JVM thread counters and optional observed CSV JTL snapshot |
| `preview_managed_run` | `plan_file` | Read and validate the exact saved JMX and digest; no execution |
| `start_managed_run` | `plan_file`, `plan_sha256`, `output_dir`, `timeout_seconds` | Start an explicitly approved native JMeter child run from exact reviewed plan digest; bounded local HTTP profile, separate GUI/session, reconnectable ID and native JTL. |
| `get_managed_run_status` | `run_id` | Poll exact owned run ID: active threads, separate parent transaction TPS and HTTP RPS, observed errors, p95 and native JTL. |
| `stop_managed_run` | `run_id` | Gracefully stop only the exact MCP-owned child run. |

## Browser recording

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `start_browser_recording` | `start_url`, `har_file`, `duration_seconds` | Start an approved disposable Playwright browser HAR recording |
| `get_recording_status` | None advertised; see conditional requirements | Read reconnectable browser capture status |
| `stop_browser_recording` | `recording_id` | Stop the exact selected browser recording and flush its HAR. |

## Workload, reporting and investigation

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `calculate_workload` | `iteration_seconds`, `think_seconds`, `pacing_seconds`, `pacing_mode`, `target_per_second`, `transactions_per_iteration`, `duration_seconds` | Closed workload sizing using entire measured iteration execution, additional think/post delay or minimum-cycle pacing |
| `analyze_jtl` | `jtl_file` | Analyze local JMeter CSV JTL; optionally specify exact group names and disjoint parent/HTTP labels for separate per-group and overall metrics. |
| `validate_sla` | `jtl_file`, `min_samples` | Evaluate run-level SLA on a selected CSV JTL, with minimum sample evidence and no mutation. |
| `compare_baseline` | `baseline_jtl`, `candidate_jtl` | Compare exact selected baseline and candidate JTL populations |
| `generate_html_dashboard` | `jtl_file`, `output_dir` | Generate the original Apache JMeter HTML report from a local completed CSV JTL, into a new workspace directory |
| `investigate_errors` | `jtl_file` | Group failed samples by sampler and response code, with ranked p95 evidence |

## Distribution and data

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `validate_distributed_manifest` | `manifest_file`, `expected_total_threads` | Check explicit local controller/worker manifest compatibility and thread allocation |
| `start_local_distributed_check` | `worker_count`, `output_dir` | Run an approved native JMeter TLS RMI smoke test with 1-2 separate local worker processes, one user each, fixed generated localhost test and missing-worker negative |
| `get_distributed_check_status` | `run_id` | Get reconnectable status and separate parent/HTTP counts for the selected local distributed check. |
| `stop_local_distributed_check` | `run_id` | Stop only the selected owned local test and its ephemeral native workers. |
| `preview_managed_distributed_run` | `plan_file`, `worker_count` | Review the exact saved JMX and multiply the bounded per-worker workload across the selected local workers; no execution. |
| `start_managed_distributed_run` | `plan_file`, `worker_count`, `plan_sha256`, `expected_total_threads`, `output_dir`, `timeout_seconds` | Execute an exact reviewed and explicitly approved saved JMX on 1 or 2 owned local native TLS workers |
| `get_managed_distributed_status` | `run_id` | Poll exact managed distributed run ID for native controller and per-worker observed HTTP/transaction results. |
| `stop_managed_distributed_run` | `run_id` | Stop exact owned distributed controller and all its ephemeral worker processes. |
| `preview_worker_csv_partition` | `csv_file`, `worker_count`, `has_header` | Read local CSV metadata only; no row values returned |
| `partition_worker_csv` | `csv_file`, `worker_count`, `has_header`, `source_sha256`, `output_dir` | Create private local round-robin worker CSV shards and a checksum manifest after exact reviewed source digest |

## Dynatrace and traces

| Tool | Required GUI-schema fields | Purpose |
| --- | --- | --- |
| `analyze_dynatrace_evidence` | `trace_file` | Summarize supplied local JSON trace evidence (normalized rows: traceId, service, durationMs, error) |
| `preview_dynatrace_trace_query` | `trace_ids`, `start_time`, `end_time` | Preview bounded read-only Grail DQL and requested time window; does not contact a tenant. |
| `query_dynatrace_trace_evidence` | `trace_ids`, `start_time`, `end_time` | With explicit approval, query only the supplied trace IDs and timeframe in the operator-configured Dynatrace SaaS tenant |
| `preview_dynatrace_rca_query` | `trace_ids`, `start_time`, `end_time` | Preview exact bounded Grail query for normalized span IDs, parent IDs and timing for trace-linked RCA; no tenant access. |
| `export_dynatrace_rca_spans` | `trace_ids`, `start_time`, `end_time`, `output_file` | With explicit approval, export only normalized scoped span IDs, parent IDs, service, start/duration and error flag for exact trace IDs from the configured tenant |
| `investigate_trace_linked_results` | `span_file`, `slow_ms` | Join managed trace-link metadata or explicit trace-ID JTL to normalized backend span export using exact trace IDs and request time windows; compare same-label impacted/healthy e… |

## Conditional requirements

- Native edit/save/replace and GUI run tools use current instance/revision. GUI `add_element` supports native Test Fragments, Module Controllers with an exact target ID and Simple Data Writer listeners with new scoped filenames; see [same-plan workflows](../guides/MULTI_GROUP_PLAN.md). GUI and standalone correlation apply require scan ID and selection; parameterization apply requires revision and approval. Preview is read-only.
- Managed CSV execution requires exact data or manifest digest as well as plan digest; optional unique key is reviewed. [CSV guide](../guides/MANAGED_CSV_DATA.md).
- Trace investigation requires either trace_links_file or jtl_file plus span_file and slow_ms. Live tenant tools require approved explicit host, owner-only token and trusted approval.
- Reconnect/poll/stop the same exact owned run ID. Use the trusted local approval workflow.
- [Upstream documentation](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1/docs) · [Getting started](../setup/GETTING_STARTED.md) · [Qualification](../project/QUALIFICATION.md).
