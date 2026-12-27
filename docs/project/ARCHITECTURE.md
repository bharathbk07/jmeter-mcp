# Architecture — v0.14

For a beginner-friendly dependency overview, see [What are JMeter, Feather Wand and MCP?](FEATHER_WAND.md). JMeter remains the native engine and plan owner. The pinned Feather Wand overlay adds guarded/scoped MCP operations, without a new always-running process when running the GUI.

```mermaid
flowchart LR
    A[AI MCP client] -->|Authenticated loopback| C{Selected endpoint}
    C --> G[Embedded JMeter GUI]
    C --> S[Standalone JMeter JVM]
    G --> T[Live native tree]
    S --> J[Native JMX tree]
    G --> M[Scoped toolkit]
    S --> M
    M --> P[Reviewed native JMX draft]
    M --> B[Isolated Playwright browser]
    M --> R[Approved local child engine / TLS RMI workers]
    R --> E[Native JTL and trace metadata]
    E --> H[Native reports and evidence analysis]
    M --> D[Optional bounded Dynatrace read]
```

| Mode | Owner and evidence |
| --- | --- |
| Embedded | Native JMeter GUI automatically owns MCP endpoint; atomic tree/revision and guarded live native authoring/save, owned process termination and restart verified; menu Quit pending. |
| Standalone | Separate native JMeter JVM with selected plan, guarded edits/validation and clean stop. |
| External client + GUI | Authenticated client checks instance, runtime, mode, tools and installed inventory. Version match alone is insufficient. |

Never silently fall back to a disk copy when GUI owns unsaved changes.

## Major modules

- RuntimeInfoTool, McpServerProtocol, FeatherWandMcpServer: discovery, mode, instance and GUI lifecycle.
- DaemonHttpServer, DaemonAgentRunner, DaemonEventBus, HeadlessPlanSession: authenticated standalone, revisions and bounded approval.
- GuiRevisionGuard: atomic native tree/revision snapshots, stale edit rejection, live non-destructive transactions and request authoring; The GUI authoring overlay also creates native Test Fragments, exact module references and scoped group/plan CSV listeners. GUI execution checks the selected revision and requires explicit approval; the existing native engine runs the configured groups. GUI correlation probes run two fresh sessions in a private bounded child JVM; exact revision and reviewed scan ID guard the native JSON extractor mutation.
- EngineeringTools, HarEngineeringTools, HarCorrelation, ApiDefinitionTools: JMX drafts, differential evidence, native assertions, API definition preview and explicit safe bindings.
- BrowserRecordingTools and browser/record-har.cjs: isolated disposable Playwright HAR, exact capture ID, stop and reconnect. OS proxy/CA unchanged; wildcard native proxy not yet qualified.
- ManagedPlanPolicy, ManagedRunTools, ManagedNativeRun, ManagedDataStaging: immutable reviewed digest, native child engine, scoped local origin, private staged CSV.
- DistributedTools, WorkerDataTools, scripts/distributed_lab.py, scripts/worker_inventory.py: local TLS RMI workers, private shards and inventory; independent host identity/transfer not qualified.
- TraceRunCapture, TraceInvestigationTools, DynatraceTraceTools: explicit opt-in propagation, exact-ID/time joins, matched evidence, approved bounded normalized tenant export (mock-tested).
- scripts/package_plugin.py, scripts/run_standalone.py, scripts/compatibility.py and lab scripts: build, runtime identity and integration checks.

## Data and control boundary

Loopback bearer authentication, revision and explicit approval are distinct controls. A draft never runs automatically. Isolated browser traffic does not route the MCP connection through a proxy. Generated JMX and data snapshots remain private; native JMeter results authoritative. Report distinct observed HTTP RPS and parent TPS. Separate managed child JVM and workers exist only for explicit execution. Local manifest does not attest external workers; real Dynatrace requires operator-configured exact host and owner-only token. [Security](SECURITY.md) · [Qualification](QUALIFICATION.md).

## Packaged one-command desktop transport (installer 1.14.2)

The bundled console companion uses standard stdio JSON-RPC for the client, authenticated HTTP to the existing native JMeter server, and a private launch lock to serialize cold start. It pins the launch identity and refuses to attach a stale connection to a different GUI. It never starts the standalone daemon, sets a public bind address, changes system proxies, or automatically approves a tool. GUI ownership and native confirmation remain in JMeter. Client EOF closes only the bridge, not JMeter or the unsaved plan. [Setup](../setup/ONE_COMMAND_MCP.md).
