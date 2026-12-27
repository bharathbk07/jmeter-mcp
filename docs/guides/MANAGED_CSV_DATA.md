# v0.13 managed native CSV test data

**When to use this:** multiple virtual users need different user IDs, product IDs or records, especially when two load generators must not consume the same row.

**What you need:** a reviewed saved JMX, a UTF-8 comma-separated dataset with explicit column names, sufficient unique records, and the private local workspace.

**What you get:** a new native CSV Data Set Config draft and a digest-verified data snapshot for the run. Worker shards are private and independent; the native engine reads them. No automatic reuse when rows are exhausted.

Native JMeter consumes the data, not the MCP or a substitute test runner. The controlled profile supports one CSV Data Set Config scoped to the single managed Thread Group, with literal variable names and approved data snapshots.

## Prepare the native plan

Save a managed-profile JMX with HTTP arguments referencing simple variables such as `${user_id}` and `${payload}`. Existing parameterization tools can create the argument references. Use `prepare_managed_csv_plan` with the saved `plan_file`, new `output_jmx`, and ordered `variable_names` matching the CSV header. The native draft inserts a CSV Data Set Config as a Thread Group config sibling before transaction controllers. Original JMX remains unchanged. No execution or data copy occurs during draft preparation.

The supported config uses UTF-8, comma delimiter, quoted data, explicit matching header/variable names, ignore first line, all-thread sharing, recycle=false, stopThread=true. The filename is exactly `${__P(mcp.data.file)}` and no other file/property expression is allowed. This is set by the controlled runner to a verified private file, not an arbitrary filesystem path. Do not run the draft on its own without supplying the intended property.

## Single managed run

Use `preview_managed_run` with the saved data-bearing JMX and scoped `data_file`. Optionally specify `unique_key_column` for identity uniqueness even when other columns differ. The preview returns only data counts, schema, required rows (users × iterations), and SHA-256. Dataset header names/order must match, every full record must be distinct, and the selected key cannot be blank or duplicate. Missing/insufficient/malformed data and expression-like values are rejected.

Start with the same plan, exact `plan_sha256`, `data_file`, exact `data_sha256`, same optional unique key, new output and bounded timeout. Explicit approval is required. The reviewed bytes are copied into an owner-only private run snapshot, whose SHA-256, header and row capacity are rechecked by the child before native execution. The original CSV remains unchanged. The native CSV reader shares rows across threads and will not recycle.

## Two local TLS worker JVMs

1. `preview_worker_csv_partition` and approved `partition_worker_csv` produce disjoint round-robin record shards and a local checksum manifest (two workers for managed execution).
2. Call `preview_managed_distributed_run` with saved CSV JMX, `worker_count`, scoped `data_manifest_file`, and optional `unique_key_column`. Review worker/aggregate threads and per-worker required data rows. Every shard header must match the plan, every manifest digest/count must match bytes, and duplicate full records or duplicate selected keys across worker shards are refused.
3. Call `start_managed_distributed_run` with same args, exact `plan_sha256`, exact `data_manifest_sha256`, explicit `expected_total_threads`, scoped new output and bounded controller timeout.
4. Private reviewed bytes are staged into the run workspace, then into each actual worker's isolated temporary directory. Native RMI applies a controller base directory, so each worker receives its own absolute CSV filename through `-Jmcp.data.file`, not a shared relative CSV path. SHA-256 rechecked before execution. Per-worker result metrics include staged shard hash, staged/required rows, distinct HTTP/transaction counts and reconciliation. Temporary worker files removed after owned JVM cleanup.

Only record positions and optional user-defined key are guaranteed unique in the reviewed dataset, not arbitrary business outcomes. Native JTL may contain URL argument values; retain privately. An independent remote cluster requires separate authorized worker deployment and encrypted data transfer, not merely a local fixture pass.

## Native verification

The actual local test ran two single-run users × two iterations, consuming four unique source records across eight requests. The actual TLS two-worker run used four aggregate users × two iterations: eight distinct records, eight parents and 16 HTTP requests. Each worker's native JTL showed its own disjoint set of four IDs, with quoted commas, quotes, multiline and Tamil data preserved. Missing data, insufficient rows, duplicate-key/cross-shard duplicates, mismatched headers, expression-like values, stale source and manifest digests, changed shard bytes and unapproved filename were rejected before execution. No external test target or data transfer was used.

Reproduction: `tests/labs/native_csv_staging_lab.py --help`; see [qualification evidence](../../evidence/macos-csv-staging-2026-12-27.md).

v0.14 API authoring uses this same native managed CSV preparation; fresh OpenAPI and Postman replay passed. [API authoring](API_AUTHORING.md).

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
