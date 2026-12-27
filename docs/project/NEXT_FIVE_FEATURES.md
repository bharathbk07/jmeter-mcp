# Sequential MCP development plan

Stable public v0.15.0 and marketplace PR #949 remain separate from development work. Build and qualify one stage at a time. Prefer native JMeter and existing companion tools, not a new load engine.

1. **Script Doctor** — saved-plan validate/diff, digest-bound patch preview/apply, exact checkpoint and rollback. Local native MCP/CLI/GUI verification is [recorded](../../evidence/macos-script-doctor-2026-12-28.md). Live batch edits and richer semantic diff are later extensions; never discard unsaved work.
2. **Replay and correlation intelligence** — scoped producer-consumer map/order evidence and uncertainty; failed-replay first-error investigation based on actually recorded data; reviewed fresh isolated replay with business assertions, not HTTP status alone.
3. **Test data and workload** — schema, unique/capacity, variable mappings, private staged data, population TPS/VU and pacing, reviewed native multi-group draft. Verify 70/30 fixture, data exhaustion, stale preview and bounded workload.
4. **Execution and error investigation** — authorized per-run preflight, no rerun to inspect existing failures, explicit run IDs/history, generator health vs app latency, per-group results and evidence. Verify idle/run lifecycle, synthetic passing and failing data, stale plan, unsafe target and scope.
5. **Integration expansion** — [central controller/worker configuration and control from one MCP](CENTRAL_DISTRIBUTED_CONTROL.md), real independent TLS RMI workers only on authorized hosts, reviewed data allocation, Playwright browser timing/CWV sidecar with separate probes, Dynatrace/Splunk normalized evidence with approved tenant/environment, compatible MCP progress/cancellation where transport supports it. Use mock/localhost only when independent hosts or credentials unavailable; never claim real external tenant verification without actual evidence.

Every stage requires tests, doc/schema/evidence updates, reproducible build and Git checkpoint. Production execution, general custom code and arbitrary targets remain gated. Do not publish a new marketplace version before qualifying it.
