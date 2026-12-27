# Connect your AI assistant

Start MCP from the native JMeter toolbar. The endpoint is local only; use the exact URL shown on hover or MCP > Copy MCP URL. A cloud-only client cannot access your computer's loopback.

## Codex TOML
```toml
[mcp_servers.jmeter]
url = "http://127.0.0.1:7397/mcp"
startup_timeout_sec = 90
tool_timeout_sec = 120
```

## Streamable HTTP JSON
```json
{"mcpServers":{"jmeter":{"url":"http://127.0.0.1:7397/mcp"}}}
```

## Google Antigravity
Edit or create `~/.gemini/config/mcp_config.json`, preserving other configured servers:

```json
{"mcpServers":{"jmeter":{"serverUrl":"http://127.0.0.1:7397/mcp","timeout":120}}}
```

Reload Antigravity's MCP Servers panel and approve the JMeter connection prompt. If a terminal command fails before making an HTTP request because the active workspace directory no longer exists, select a valid local workspace. A command-runner error is distinct from a local MCP endpoint failure. See the [official Antigravity MCP configuration](https://antigravity.google/docs/mcp/?tab=ide).

## Connection and action approvals
One native pairing per new client session replaces manual token setup. Read-only inspection never needs action approval. Protected actions (including opening/replacing a plan, deleting elements, or running load) require explicit native confirmation. Save unsaved work before opening another JMX; do not use force to avoid the prompt.

Reload the client, then approve the native connection prompt if you initiated it. The client negotiates a temporary session automatically; do not paste a token. Only clients supporting standard MCP session headers work. Ask for `get_runtime_info` and `tools/list`, then inspect the current plan without editing. Expect embedded-gui, `guiManualLocalSessionMode=true`, and 60 tools. Green readiness does not guarantee client compatibility.

If the port is unavailable, close your conflicting MCP instance or set `jmeter.mcp.server.port` for the independent v0.15.0 and later plugins (legacy overlay: `jmeter.ai.mcp.server.port`) in JMeter user.properties and restart JMeter. Stopping the server invalidates sessions; reconnect and approve a new one. Protected edits and execution may still prompt separately.

Advanced authenticated legacy and standalone modes remain available in the [source guide](SOURCE_INSTALL.md). Do not silently switch to a disk copy when GUI owns unsaved work. See [security](../project/SECURITY.md).

**Known v0.14.0 issue:** protected actions such as open_plan were mistakenly cancelled before the native approval dialog appeared. Upgrade to [v0.14.1](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.14.1). Protected actions still require native **Allow**; if a plan is dirty, save first instead of discarding it.
