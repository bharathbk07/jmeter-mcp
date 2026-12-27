# JMeter MCP 0.15.0 — isolated GUI plugin

Requires Apache JMeter 5.6.3 and Java 21. For the experimental release, use the exact versioned [GitHub release](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.15.0). An official listing is not yet confirmed.

## Manual JAR installation

1. Close JMeter. Remove an earlier **JMeter MCP foundation overlay** (v0.14.x) from lib/ext; it has the old shared Feather Wand classes. Keep your test plans, data and configuration.
2. Copy only `jmeter-mcp-0.15.0.jar` into JMeter's `lib/ext`. Compare its SHA-256 against the release sidecar.
3. Start stock JMeter with Java 21. Click the compact MCP icon or MCP > Start MCP Server. Hover the green check to see readiness, actual tool count and URL.
4. Configure your local assistant as [Streamable HTTP](../docs/setup/CLIENT_CONNECTION.md) to `http://127.0.0.1:7397/mcp`, then approve the native connection dialog. Protected actions still need explicit native consent. Stop the MCP icon to revoke local sessions.

If an existing Feather Wand 4.1.1 plugin is installed, the independent v0.15.0 GUI plugin can coexist in the qualified configuration. Do not install v0.14.x overlay simultaneously. If both servers are used, select a different `jmeter.mcp.server.port` in JMeter user.properties and restart. The two servers share the actual native plan; avoid concurrent edits from different assistants. No model service is configured by this plugin.

## Verify or remove

Ask your assistant to read get_runtime_info and tools/list: expect bridgeVersion 0.15.0, embedded-gui, manual local session mode and 60 tools. An unsupported Java/JMeter version displays a disabled MCP explanation rather than initializing the backend. Close JMeter and remove the outer JAR to uninstall; Plugin Manager lifecycle was also checked against a local catalogue.

The inner backend is extracted into a private temporary directory and digest-verified at startup; only the unique outer plugin marker is discovered. Advanced standalone source-build workflows remain in [the source guide](../docs/setup/SOURCE_INSTALL.md). Optional external adapters need their own explicit setup. Source attribution and license information is in [acknowledgements](../docs/project/ACKNOWLEDGEMENTS.md).

[Candidate test evidence](../evidence/macos-marketplace-isolation-2026-12-27.md) · [Submission process](README.md)
