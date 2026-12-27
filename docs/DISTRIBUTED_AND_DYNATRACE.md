# Native distributed check and Dynatrace trace evidence (v0.8)

This is a local, experimental extension, not a general remote load-generator control service. JMeter continues to own execution.

## Distributed worker tools

1. `validate_distributed_manifest`: offline compatibility and thread-allocation preflight.
2. `start_local_distributed_check`: approved 1–2 native worker processes with ephemeral TLS key/trust material, loopback binding and a generated one-user-per-worker plan.
3. `get_distributed_check_status`: poll the exact run ID, including separate parent and HTTP result counts.
4. `stop_local_distributed_check`: stop only the exact owned check.

The generated JMX uses Test Plan → Thread Group → named parent Transaction Controller → HTTP Request → Response Assertion. The fixture records two distinct worker IDs and returns HTTP 200 for known workers. Tests run actual stock JMeter RMI with SSL enabled and mutual authentication, not an emulated protocol. macOS listener inspection verifies each worker's registry and engine TCP ports are actually on loopback. The controller declines a partial cluster if one worker is absent; no extra HTTP requests are accepted in that negative control. Temporary credentials and worker logs remain private and are removed. Results in the selected local output folder contain only synthetic traffic.

This does **not** yet run arbitrary JMX against independent machines. Actual remote workers need authorized hosts, mutually trusted TLS, matching runtime/plugin/data inventory, exact per-worker thread allocation, target review, and coordinated stop/recovery. A JMeter plan's thread count applies per worker, so do not confuse configured threads with aggregate load. See [Apache JMeter remote testing](https://jmeter.apache.org/usermanual/remote-test.html).

## Trace evidence

`preview_dynatrace_trace_query` accepts 1–20 exact nonzero 32-hex trace IDs and an absolute time range of at most one hour. It returns the bounded query without sending anything. `query_dynatrace_trace_evidence` sends the same fixed query to the operator-configured HTTPS SaaS environment only after external confirmation. No arbitrary DQL, arbitrary host, or token argument is accepted. The adapter limits scans, result count and bytes, uses a bounded execute/poll sequence, rejects redirects, and returns per-service span counts, mean duration and error counts with possible-incompleteness and missing-trace indicators. It converts duration from integer nanoseconds to milliseconds. It does not retrieve request bodies, logs or credentials. No unapproved external query, tracing changes or ingestion.

The adapter uses [official Grail execute](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-execute-post) and [poll](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-poll-get), with a short polling promise. A test-only injected mock proves request shaping, bounded polling and result validation, but is not a tenant test. A real scoped tenant connection requires operator-provided credentials and trace IDs; queries may consume Grail capacity. Use the least privileges required for spans and the relevant buckets. Duration and errors are evidence, not proof of causation; compare aligned test windows and workload, dependencies and service saturation.

Existing `analyze_dynatrace_evidence` remains usable offline with normalized trace rows. A live tenant is not needed for script generation or all local JMeter tools.

Setup: [PACKAGING](../PACKAGING.md). Test: `distributed_mcp_lab.py --help`; the Java contract fixture is under `tests/java`. No token, certificate, raw production trace, or real test data should enter Git.
