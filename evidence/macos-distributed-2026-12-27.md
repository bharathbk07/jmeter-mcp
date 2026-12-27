# v0.8 local TLS distributed and trace adapter qualification

Environment: Apple Silicon macOS; Corretto 21; unmodified JMeter 5.6.3; pinned Feather Wand 4.1.1.

- Native TLS RMI direct lab and MCP lab both passed: two separate workers, two successful parent transaction rows, two successful HTTP rows, distinct worker IDs, zero errors.
- Exact local registry and engine listeners verified on IPv4 loopback. One missing worker produced no new requests, no successful rows. The normal local check and exact-ID cancellation were exercised through authenticated MCP with synthetic explicit approval; denial wrote no output directory. Reconnect retained the same MCP instance.
- 44 tools discovered; native hierarchy, fresh session replay, JTL, native HTML, SLA/baseline, pacing and concurrent native thread metrics passed again.
- Dynatrace preview was available via MCP with no network action; invalid trace IDs rejected. Mock contract verified fixed query, timeframe and host injection guards, execute/poll and encoded poll token, bounded polling, exact trace result scope and aggregate service error evidence. No actual Dynatrace tenant, token or network query was used.
- Independent remote workers, arbitrary distributed user plans and real tenant queries are not qualified. Native source/package remains experimental.

See [v0.7 full native acceptance](macos-engineering-2026-12-27.md).

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
