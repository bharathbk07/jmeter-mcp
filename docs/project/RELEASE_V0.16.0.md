# JMeter MCP v0.16.0 — 85-tool experimental release

**Requirements:** Apache JMeter 5.6.3 and Java 21. One independent GUI JAR; no installer or manual token. Replace earlier JMeter MCP versions only after closing JMeter and saving your work. Original Feather Wand 4.1.1 coexistence is qualified in the documented configuration.

- [Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar)
- [SHA-256 sidecar](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar.sha256)
- SHA-256: `9e061253f705189373008582ec6416328c8a5ec84f61edb5f8a218f8e4e11147` (79,013,901 bytes). Unsigned; checksum verifies integrity only.
- [Install and verify](../setup/JAR_PLUGIN.md) · [Connect a client](../setup/CLIENT_CONNECTION.md) · [85-tool reference](../reference/TOOLS_V0.16_DEVELOPMENT.md)

## What's new

25 additional tools across [five development stages](NEXT_FIVE_FEATURES.md): Script Doctor; Replay Doctor; population/data; run investigation; central controller/worker and integrations. One MCP can generate reviewed native controller and worker configuration templates, run and monitor its owned local native TLS workers and stop the exact run. No per-worker MCP is required. This is not full remote provisioning or control.

![Actual native 85-tool GUI](../media/v0.14/native-85-tool-development.png)

## Verified evidence

- [Exact outer JAR local Mac qualification](../../evidence/macos-central-integrations-2026-12-28.md): actual GUI, native approval and coexistence, manager lifecycle, 85 tools, read-only SSE progress. The inner backend passed all five cumulative native fixture stages.
- [Linux cumulative backend regression](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52155810111): passed.
- [Cross-platform candidate jobs](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52155810114): Linux and Windows native candidate tests passed. The downloaded Linux artifact has the exact release SHA-256; the separately compiled Windows candidate passed but has different SHA-256 `ae98373c269e9bb8d709b9cf514ae1b350ea4e347bcc0afa26a7bcafa90e7a94`. Hosted macOS also passed; [exact-release Windows verification](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52156663596) passed the same portable JAR digest, Plugins Manager lifecycle, and native GUI alone/co-installed.
- Native two-local-worker run reconciled 32 HTTP samples and 16 parent transactions; stop/cancellation and incorrect inventory/approval cases verified. Configurations for independent hosts are generated offline, not deployed.

## Important limits

Independent remote hosts, real tenant connectivity, arbitrary in-flight MCP cancellation, unrestricted GUI batch patching and broader managed multi-group execution are not qualified. Browser LCP/CLS and interaction timing are lab signals, not field Core Web Vitals or official INP. No capacity benchmark or production certification. Protected actions retain native consent. See [central guide](../guides/CENTRAL_CLUSTER_AND_INTEGRATIONS.md) and [security](SECURITY.md).

The prior [v0.15.0 release](RELEASE_V0.15.0.md) and [marketplace PR #949](https://github.com/undera/jmeter-plugins/pull/949) are historical separate artifacts. PR #949 was closed unmerged on 2026-12-28; this experimental GitHub prerelease remains directly downloadable, not a marketplace listing.
