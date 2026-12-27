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
| Embedded | Native JMeter GUI owns manually started MCP endpoint; atomic tree/revision and guarded live native authoring/save, owned process termination and restart verified; menu Quit pending. |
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

Local negotiated-session authorization (legacy bearer in advanced modes), revision and explicit approval are distinct controls. A draft never runs automatically. Isolated browser traffic does not route the MCP connection through a proxy. Generated JMX and data snapshots remain private; native JMeter results authoritative. Report distinct observed HTTP RPS and parent TPS. Separate managed child JVM and workers exist only for explicit execution. Local manifest does not attest external workers; real Dynatrace requires operator-configured exact host and owner-only token. [Security](SECURITY.md) · [Qualification](QUALIFICATION.md).

## Native manual MCP lifecycle
Stock JMeter discovers the single plugin JAR. The native toolbar starts the local listener on explicit click, checks protocol ping, tool schema inventory and unpaired rejection, then shows green with the live count. Native consent authorizes each local client session; stopping invalidates sessions and keeps the user's plan. No separate launcher or custom installer.

## Independent v0.15.0 plugin identity

The outer JAR exposes one native menu service provider under our unique namespace, with zero global shared class entries with Feather Wand. It verifies and loads an MIT-derived nested backend through a dedicated child loader, sharing native JMeter APIs via its parent. The original 4.1.1 plugin is not modified. Both may coexist in qualified configuration; set distinct MCP ports and avoid concurrent edits. [Independent setup](../../marketplace/INSTALL.md).
