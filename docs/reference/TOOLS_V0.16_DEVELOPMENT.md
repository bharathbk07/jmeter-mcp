# v0.16.0 tool inventory

Actual native GUI `tools/list`: 85 tools (60 established, 25 new). [Exact JSON schema](../tools-v0.16-development.json). This inventory describes the v0.16.0 experimental GitHub release, not the separately submitted v0.15.0 marketplace entry.

[Prior 60 tools](TOOLS.md) · [Five-stage plan](../project/NEXT_FIVE_FEATURES.md)

## 1. Script Doctor

- `validate_plan` — Inspect a scoped saved JMX without loading or executing it; report structural, variable, listener and maintenance findings. Static candidates are not proof of failure. Required: plan_file.
- `diff_test_plans` — Compare two saved JMX plans by digest-bound structural paths, reporting changed property names only, not credentials or bodies. Required: baseline_jmx, candidate_jmx.
- `preview_plan_patch` — Review a bounded multi-operation maintenance patch to a saved JMX; no write, execution or GUI change. Required: plan_file, plan_sha256, operations.
- `apply_plan_patch` — Create a NEW JMX draft only when original digest and reviewed preview output digest match; all operations succeed or no output is created. Required: plan_file, plan_sha256, operations, preview_sha256, output_jmx.
- `checkpoint_plan` — Create a private, exact-byte checkpoint of a reviewed saved JMX; no GUI change. Required: plan_file, plan_sha256, checkpoint_jmx.
- `rollback_plan` — Restore a reviewed checkpoint into a NEW JMX draft; never replaces a live or saved plan. Open it separately with normal GUI approval. Required: checkpoint_jmx, checkpoint_sha256, output_jmx.

## 2. Replay Doctor

- `trace_variable_dependencies` — Identify declared producers, simple variable consumers and candidate ordering/scope relations in a saved JMX. No variable values or execution; dynamic code/conditional paths are uncertain. Required: plan_file.
- `diagnose_replay_failure` — Inspect a completed local CSV JTL without rerunning. Rank first observed failure in each thread and classify HTTP/business failure evidence; no raw response bodies. Required: jtl_file.
- `validate_correlation_replay` — Compare completed baseline and candidate CSV JTL under exact digests and explicit business sample labels. Reports observed matched-label evidence, not causal/fresh-session proof. Required: baseline_jtl, baseline_sha256, candidate_jtl, candidate_sha256, required_business_labels, min_samples_per_label.

## 3. Test data and population

- `validate_test_data` — Check scoped UTF-8 CSV header mapping, composite uniqueness, required nonempty fields and expected record capacity without returning values. Required: csv_file, required_variables, required_records.
- `preview_population_plan` — Preview exact native closed-model group allocations and digest-bound scheduled ThreadGroup draft. Pacing estimates do not add timers. Required: plan_file, plan_sha256, weight_basis, populations, ramp_seconds, duration_seconds.
- `apply_population_plan` — Write reviewed population configuration to NEW JMX draft only; no execution. Recheck source and preview digests. Required: plan_file, plan_sha256, weight_basis, populations, ramp_seconds, duration_seconds, preview_sha256, output_jmx.

## 4. Run Investigation

- `preflight_run` — Check exact saved JMX digest, configured authorized managed-run profile, test data and local disk/heap. Does not send network requests or start a test. Required: plan_file, plan_sha256.
- `get_failed_samples` — Read completed CSV JTL only; bounded failure rows with response code, timing and evidence category. Never returns raw payload or failure text or starts a replay. Required: jtl_file.
- `get_run_history` — Read bounded run manifests from a specified workspace directory; only recorded owned managed-run metadata, not live process verification. Required: none.
- `analyze_generator_health` — Report current owner JVM health or a recorded managed child status snapshot. Pressure flags are heuristic evidence, not proof of generator or application saturation. Required: none.

## 5. Central cluster and integrations

- `preview_cluster_configuration` — Review exact saved JMX, native RMI controller/worker TLS topology and aggregate per-group allocation; no network scan or files written. Required: plan_file, plan_sha256, controller_host, callback_base_port, workers, populations.
- `generate_cluster_configuration` — Create a new private native controller/worker configuration template bundle and parameterized JMX from exact reviewed cluster digest. No keys, passwords, remote connections or execution. Required: plan_file, plan_sha256, controller_host, callback_base_port, workers, populations, configuration_sha256, output_dir.
- `verify_cluster_workers` — Compare a generated cluster manifest with measured local inventories exported by each authorized worker; offline only, not TLS/network verification. Required: cluster_manifest, observed_inventory, configuration_sha256.
- `preview_cluster_run` — Review a saved single-group plan for the qualified controller-owned 1–2 LOCAL native TLS workers. Remote config templates are not executable by this tool. Required: plan_file, worker_count.
- `start_cluster_run` — One MCP coordinates all 1–2 owned local TLS JMeter workers. Exact reviewed plan and aggregate users; explicit native approval. Independent remote hosts not enabled. Required: plan_file, worker_count, plan_sha256, expected_total_threads, output_dir, timeout_seconds.
- `get_cluster_status` — Read exact controller-owned local distributed run and per-worker metrics from the same MCP. Required: run_id.
- `stop_cluster_run` — Stop exact owned controller and its local native TLS worker processes, never arbitrary remote processes. Required: run_id.
- `analyze_browser_experience` — Analyze numeric timing sidecar from approved isolated browser recording. Final document lab signals, no URL, HTML or raw event content. Required: experience_file.
- `analyze_observability_run` — Join normalized local Dynatrace spans and Splunk-style log metadata using exact reviewed run ID, trace IDs and absolute time window. No tenant query or log content returned. Required: run_id, trace_ids, start_time, end_time, span_file, log_file.
