# Architecture

## Design goal

A local, authenticated Model Context Protocol (MCP) interface to Apache JMeter. JMeter remains the sole test engine. The foundation extends the existing Feather Wand MCP implementation rather than duplicating its JMeter integrations.

```mermaid
flowchart LR
    A[AI client] -->|Authenticated loopback MCP| C{Explicitly selected endpoint}
    C --> G[Embedded GUI server]
    C --> S[Standalone JVM]
    G --> T[Native GUI test tree]
    S --> J[Native JMX test tree]
    T --> E[JMeter engine]
    J --> E
    E --> R[Sample results]
```

### Operating modes

| Mode | Owner | Current evidence |
| --- | --- | --- |
| Embedded | The running JMeter GUI; endpoint lifecycle follows GUI | Native macOS startup, edit/save and process restart verified; normal menu Quit pending |
| Standalone | Independent JMeter runtime with a selected JMX | Actual test verified with JMeter 5.6.3 and Java 21 |
| Standalone client + GUI | Separately launched client connects to an authorized compatible GUI endpoint | External authenticated client inspected and renamed live native GUI-owned tree on macOS; revision guard pending |

The GUI mode does not require an additional server process. The standalone daemon is optional. A compatible JMeter version alone does not grant access to the GUI; the embedded bridge must be present and listening, authentication must succeed, and the instance, mode and capability inventory must match the selected target. Do not silently fall back to a disk copy when a GUI owns unsaved edits.

### Module map

- `src/.../mcpserver/RuntimeInfoTool.java`: read-only runtime/version/capability tool, standalone atomic read-only state and installed extension fingerprint.
- `src/.../mcpserver/McpServerProtocol.java`: registers the discovery tool in the shared MCP protocol.
- `src/.../mcpserver/FeatherWandMcpServer.java`: passes explicit embedded GUI ownership.
- `src/.../daemon/DaemonHttpServer.java`: passes explicit standalone ownership and enforces external destructive approval.
- `src/.../daemon/DaemonAgentRunner.java`, `DaemonEventBus.java`: bounded external approval and original subscriber health checks; existing in-app agent behavior remains separate.
- `src/.../daemon/HeadlessPlanSession.java`: native lock-consistent plan revision and dirty snapshot.
- `compatibility.py`: validates endpoint, protocol, backend, runtime, instance and tools.
- `verify.py`, `fixtures/`: local synthetic API, real native execution and regression checks.

The Java source is a pinned overlay experiment. Experimental local package and standalone launcher are implemented and smoke-tested on Apple Silicon; source-only repository. The client is a compatibility verifier, not a replacement for the MCP server.

### Recording isolation (planned)

Only a dedicated test browser uses the JMeter HTTP(S) recorder proxy. The MCP channel is direct loopback, independent of browser proxy settings. Scope CA trust to the disposable test profile, do not change OS-wide proxy or CA settings, bound capture size/time, and provide reconnection/status/stop/export by recording ID. HTTPS and reconnect tests are pending.

### Data ownership and test execution (planned)

Native JMeter adapters retain unknown supported elements and refuse unavailable plugin types. A run manifest binds plan revision, target, data, virtual users, time and worker distribution to approval. Native JTL and HTML reports remain authoritative; keep HTTP sample metrics separate from aggregate transaction metrics. RMI readiness must check identity, JMeter/Java/plugin compatibility and data shards, not just TCP reachability.
