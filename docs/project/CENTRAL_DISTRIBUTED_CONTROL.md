# Stage 5: one MCP manages the JMeter controller and workers

Terminology: controller (master) coordinates native JMeter load generators (slaves/workers). The user requested generating master/worker configuration via MCP and controlling all of them from one MCP. Preserve JMeter's existing native RMI/TLS engine, not a competing distributed load product. No separate MCP server is required on each worker. Current released scope is bounded two **local** TLS worker JVMs; independent machines remain unqualified.

## Proposed workflow and tools

1. `preview_cluster_configuration`: operator supplies authorized controller/worker host identities, explicit registry and engine ports, callback host/ports, Java/JMeter versions, plugin allowlist, target origin, group population and data policy. Read-only; validate duplicate addresses/ports, advertised RMI host, routing/NAT implications, total users and input scope.
2. `generate_cluster_configuration`: reviewed preview digest creates a private deployment bundle with separate controller and worker native properties, per-worker group allocation, instructions, inventory manifest and explicit TLS certificate/trust-material paths. Never embed private keys, credentials or passwords in a public repo or chat. TLS is mandatory; avoid public listeners and arbitrary network probing. Worker installation/provisioning uses existing operator-authorized access or explicit manual copy, not unapproved SSH.
3. `verify_cluster_workers`: check exact authorized worker IDs and endpoint identity/TLS, actual JMeter/Java and plugin/CSV fingerprints, registry/engine/callback reachability, readiness, clock and free resources. Refuse unknown/missing workers or mismatches; distinguish offline manifest review from actual connection. No live acceptance without evidence from distinct hosts.
4. `preview_cluster_run`: bind exact plan digest, worker manifests, data and group allocations; review per-worker and aggregate requests, threads, duration and traffic ceiling. Native RMI sends the plan to all workers, so worker-local properties must assign the reviewed group counts; never multiply aggregate users unintentionally. Verify CSV disjointness and insufficient rows before start.
5. `start_cluster_run`: explicit native confirmation of the reviewed run ID, target, worker list, aggregate limits and dataset fingerprint. Start only the declared authorized workers; fail closed on partial cluster unless explicitly reviewed degraded mode is supported later.
6. `get_cluster_status`: one MCP response reports run-level and per-worker readiness, active VUs, HTTP RPS, parent TPS, errors, latency and generator resource observations. Missing, stale or incomplete metrics remain explicit. Keep worker telemetry separate from system-under-test evidence.
7. `stop_cluster_run`: graceful native shutdown and then bounded owned-run cleanup where supported. Exact run binding; no arbitrary remote process kills, no changes to unrelated workers. Reconnect and resume status after a client disconnect; stopped/failed partial results are not passing results.

## Acceptance evidence

- Configure a disposable controller and two independent authorized worker hosts (or clearly labelled separate local JVM fixtures before hosts are provided). Verify one control endpoint and no worker MCP listener.
- For 100 aggregate users split 70/30 across two workers, expect 35/15 per worker. For uneven 7/3 across three workers, expect 3/1 + 2/1 + 2/1; each group sums exactly, no duplicated CSV identities. Distinguish aggregate vs per-worker workload.
- Prove matching and mismatched TLS/Java/JMeter/JAR/dataset fingerprint cases; wrong registry, engine callback, absent worker, unauthorized target and changed reviewed plan denied.
- One exact run start, per-worker result reconciliation and graceful stop with controller alive. Independent worker loss, reconnect, stale status and cancellation tested; do not infer successful completion from partial rows.
- Prove native execution at bounded authorized test scale, then separately qualify higher load and remote network topology. Native JMeter is the authoritative engine. No live production endpoints during developer tests.

Reference: [Apache JMeter Remote Testing](https://jmeter.apache.org/usermanual/remote-test.html).

## Development checkpoint
The reviewed native template bundle, exact group allocations and offline worker inventory validation are implemented. One central MCP controls two actual owned loopback TLS RMI JVMs via preview_cluster_run, start_cluster_run, get_cluster_status and stop_cluster_run. Independent host orchestration, mutual TLS/network attestation and remote file staging are not enabled yet. [Usage and evidence](../guides/CENTRAL_CLUSTER_AND_INTEGRATIONS.md).
