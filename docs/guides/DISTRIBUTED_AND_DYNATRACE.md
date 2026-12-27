# Native distributed execution and Dynatrace trace evidence (v0.8–v0.13)

**When to use this:** you need to split a workload across multiple native JMeter engines, confirm worker compatibility, or link an error to backend monitoring.

**What you need:** a bounded authorized local plan; for the local TLS worker adapter, Python 3.12+, the helper and clean stock JMeter path. Desktop Mac can configure this in settings; Windows's POSIX worker helper remains unsupported. Dynatrace is an optional separate read adapter requiring an explicitly authorized tenant and token.

**What you get:** distinct per-worker transaction/request counts and a reviewed data-inventory check. The two workers are real JVMs on the same host, not proof of remote-network or independent-host capacity. Trace queries are mock-qualified until a real tenant is explicitly tested.

This is a bounded local, experimental extension, not a general independent-machine remote load-generator service. JMeter continues to own execution.

## Distributed worker tools

1. `validate_distributed_manifest`: offline compatibility and thread-allocation preflight.
2. `start_local_distributed_check`: approved 1–2 native worker processes with ephemeral TLS key/trust material, loopback binding and a generated one-user-per-worker plan.
3. `get_distributed_check_status`: poll the exact run ID, including separate parent and HTTP result counts.
4. `stop_local_distributed_check`: stop only the exact owned check.

The generated JMX uses Test Plan → Thread Group → named parent Transaction Controller → HTTP Request → Response Assertion. The fixture records two distinct worker IDs and returns HTTP 200 for known workers. Tests run actual stock JMeter RMI with SSL enabled and mutual authentication, not an emulated protocol. macOS listener inspection verifies each worker's registry and engine TCP ports are actually on loopback. The controller declines a partial cluster if one worker is absent; no extra HTTP requests are accepted in that negative control. Temporary credentials and worker logs remain private and are removed. Results in the selected local output folder contain only synthetic traffic.

The v0.10 reviewed-plan executor below runs a saved bounded JMX on local worker processes. It does **not** yet run arbitrary JMX against independent machines. Actual remote workers need authorized hosts, mutually trusted TLS, matching runtime/plugin/data inventory, exact per-worker thread allocation, target review, and coordinated stop/recovery. A JMeter plan's thread count applies per worker, so do not confuse configured threads with aggregate load. See [Apache JMeter remote testing](https://jmeter.apache.org/usermanual/remote-test.html).

## Trace evidence

`preview_dynatrace_trace_query` accepts 1–20 exact nonzero 32-hex trace IDs and an absolute time range of at most one hour. It returns the bounded query without sending anything. `query_dynatrace_trace_evidence` sends the same fixed query to the operator-configured HTTPS SaaS environment only after external confirmation. No arbitrary DQL, arbitrary host, or token argument is accepted. The adapter limits scans, result count and bytes, uses a bounded execute/poll sequence, rejects redirects, and returns per-service span counts, mean duration and error counts with possible-incompleteness and missing-trace indicators. It converts duration from integer nanoseconds to milliseconds. It does not retrieve request bodies, logs or credentials. No unapproved external query, tracing changes or ingestion.

The adapter uses [official Grail execute](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-execute-post) and [poll](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-poll-get), with a short polling promise. A test-only injected mock proves request shaping, bounded polling and result validation, but is not a tenant test. A real scoped tenant connection requires operator-provided credentials and trace IDs; queries may consume Grail capacity. Use the least privileges required for spans and the relevant buckets. Duration and errors are evidence, not proof of causation; compare aligned test windows and workload, dependencies and service saturation.

Existing `analyze_dynatrace_evidence` remains usable offline with normalized trace rows. A live tenant is not needed for script generation or all local JMeter tools.

Setup: [PACKAGING](../setup/SOURCE_INSTALL.md). Test: `tests/labs/distributed_mcp_lab.py --help`; the Java contract fixture is under `tests/java`. No token, certificate, raw production trace, or real test data should enter Git.


## v0.10 reviewed JMX on actual TLS workers

- `preview_managed_distributed_run` with `plan_file` and `worker_count` validates the same [managed native profile](MANAGED_EXECUTION.md) and returns exact SHA-256, per-worker users, aggregate users, and request/transaction maxima.
- `start_managed_distributed_run` requires exact reviewed digest, explicit total threads, 1–2 workers, 5–120 second controller budget and new output directory. The approved saved plan is copied unchanged into a private run workspace. Aggregate cap: 20 users, 2,000 HTTP samples, 2,000 transactions. Operator approval is required. All workers receive the full native plan; e.g. 1 user per worker × 2 workers = 2 aggregate users.
- `get_managed_distributed_status` polls the selected exact run ID and exposes native flushed JTL counts, error percentage, average/p95 and rates separately for each HTTP and parent-transaction population. Native worker thread name prefixes from the actual loopback registry endpoints establish attribution. The final result reconciles individual counts against the approved plan; unknown or missing rows prevent reconciled completion. A completed run can still fail its business assertions. The sample sender uses Standard mode and autoflush for this bounded lab, which is not an overhead-qualified large-load measurement configuration.
- `stop_managed_distributed_run` stops the owned controller and workers. This local distributed stop is process-level, not native graceful shutdown on arbitrary remote workers. Cancellation and timeouts may leave partial JTL; do not interpret partial results as passing.
- Ephemeral TLS keys are kept private. Native worker registry and engine ports are verified loopback-only on macOS. Stock JAR inventory is measured before execution, but sharing one local installation is **not** independent-machine attestation.

## Worker data preparation

1. `preview_worker_csv_partition` reads a bounded UTF-8 comma-delimited CSV with explicit header selection and 2–100 shards. Returns only digest/counts/duplicate-row count, never source record values.
2. `partition_worker_csv` with the preview digest and new result directory creates owner-only CSV shards named worker-001.csv, worker-002.csv, etc., each retaining the header if applicable. Round-robin by source record position distributes every row once; preexisting repeated values remain repeated. The manifest lists record counts and actual SHA-256 for each shard. Use JMeter's quoted data option for escaped fields. File writes require approval and will not overwrite.
3. On each authorized worker, stage the intended shard manually in a private data directory and run the portable helper from the repository:

```bash
python3 scripts/worker_inventory.py --jmeter-home /path/to/jmeter \
  --java-home /path/to/jdk21 --worker-id worker-001 --threads 1 \
  --data-root /private/test-data --data-file worker-001.csv \
  --output worker-001-inventory.json
```

This exports measured JMeter version, Java feature, extension/full-runtime SHA-256 inventory and local shard digest. Assemble the actual worker JSON files under the `workers` array in a controller manifest, with controller `pluginInventorySha256` and optional `runtimeInventorySha256` recorded from the clean native controller installation. Add each `expectedDataSha256` from the approved shard manifest, then run `validate_distributed_manifest` with the explicit aggregate thread allocation. Mismatched dataset/full runtime digests are rejected. Never include raw CSV data or secrets in the inventory. This is actual local file evidence, not authenticated remote identity, automated file transfer, or worker health. The v0.13 bounded managed JMX executor accepts one exact managed native CSV Data Set config. It stages verified shards locally to each actual worker JVM; arbitrary CSV paths and independent-machine transfer are not enabled. See [managed CSV staging](MANAGED_CSV_DATA.md).

In v0.12, `preview_dynatrace_rca_query` and approved `export_dynatrace_rca_spans` provide a normalized span-ID/parent-ID/timing export with the same exact trace, timeframe, tenant and token guards. The result is a private local JSON for [trace-linked investigation](TRACE_INVESTIGATION.md). Mock response and unconfigured-tenant refusal verified; no actual tenant contacted.

Current v0.14 engineering rechecked manifest negatives and offline evidence; native local RMI and CSV worker replays remain historical v0.8/v0.10/v0.13 evidence. Not independent remote or live tenant qualification.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
