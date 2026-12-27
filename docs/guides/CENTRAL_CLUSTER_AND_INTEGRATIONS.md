# Central MCP controller and integration extensions — development stage 5

## One MCP for the controller and all local native workers

- `preview_cluster_configuration`: supply saved reviewed JMX, controller advertised host/callback base port, explicit worker IDs/host/registry/engine ports and plugin/data fingerprints, and aggregate users per enabled native Thread Group. Review the generated cluster digest. No network scan.
- `generate_cluster_configuration`: exact source/preview digest creates a new private bundle: controller.properties, controller JVM hostname, separate worker properties and JVM hostnames, manifest and JMX with worker-local Thread Group properties. TLS enabled. Operator must privately provision certificates, truststores/passwords and verify routing before use. No default password or secret generated.
- `verify_cluster_workers`: compare actual supplied worker inventories to exact manifest: version, Java, plugin fingerprint, expected data hash and total worker users. Missing/extra worker or wrong inventory fails. This is offline evidence, not live TLS or identity attestation.
- `preview_cluster_run`, `start_cluster_run`, `get_cluster_status`, `stop_cluster_run`: exact reviewed plan digest, aggregate users, native approval and run ID. These aliases share the SAME controller-owned existing native TLS execution service (bounded 1–2 local JVM workers); no additional MCP server on workers. Per-worker metrics and cancellation verified. Independent host execution remains disabled until authorized real-host qualification.

Example: 7/3 aggregate users across 3 declared workers produces 3/1 + 2/1 + 2/1. JMeter RMI sends an entire plan to each worker; the generated JMX reads each worker's `mcp.population.<group>.threads` property. Do not simply multiply aggregate users by worker count. For compatibility, the current remote template generator does not start arbitrary remote hosts. [Controller design](../project/CENTRAL_DISTRIBUTED_CONTROL.md).

## Isolated browser experience
Use the existing approved `start_browser_recording` with optional `experience_file` (new scoped JSON path). `analyze_browser_experience` returns only numeric final-document LCP, CLS, maximum observed interaction latency, TTFB, DOM/load times and long-task count where supported. Missing metrics are null; interaction latency is **not official INP**, a single lab browser is **not field CWV**. No existing browser profile, OS proxy, or external origin is changed. HAR stays private. This complements protocol-level JMeter load, not a replacement browser load engine.

## Offline observability join
`analyze_observability_run` accepts scoped normalized span and log JSON arrays, exact test run ID, reviewed W3C trace IDs and absolute time window. Span rows: runId, traceId, timestamp, service, durationMs, error. Log rows: runId, traceId, timestamp, service, level. Unrelated run/time/trace rows excluded; result contains only counts, matched trace populations, service summary and mean span duration, not messages or bodies. Use redacted normalized Dynatrace/Splunk exports. This is association, not causal proof. Actual live tenant query integration remains separately scoped and unqualified unless real authorized tenant access is tested.

## MCP progress
Explicit read-only analysis requests with `_meta.progressToken` and acceptable `text/event-stream` receive standard start/completion progress notifications and final RPC result in the same stream. Ordinary JSON clients and protected actions retain existing behavior. Native test/recording cancellation continues using explicit owned run IDs and stop tools, not implicit disconnect or arbitrary process killing. Server-wide standard cancellation for arbitrary in-flight requests is not implemented.

[Stage 5 evidence](../../evidence/macos-central-integrations-2026-12-28.md).
