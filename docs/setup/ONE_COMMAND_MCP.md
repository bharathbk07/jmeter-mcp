# One-command JMeter MCP connection

With **desktop installer 1.14.2 or newer**, configure one local executable, like a typical Playwright MCP server. No separate server to start, no pasted token, no Python installation, and no manual endpoint port. The bridge is shipped inside the application and does not compete with the open JMeter GUI.

## Mac (Apple Silicon)

In ChatGPT/Codex Settings → MCP servers, add a **STDIO/command** server named `jmeter`. If JMeter MCP is in your own Applications folder:

```text
/Users/YOUR_NAME/Applications/JMeter MCP.app/Contents/MacOS/JMeter MCP Bridge
```

For a system-wide install, the path is `/Applications/JMeter MCP.app/Contents/MacOS/JMeter MCP Bridge`. No arguments.

To print the exact configuration for your actual installation (copy the output into the matching client settings):

```bash
"$HOME/Applications/JMeter MCP.app/Contents/MacOS/JMeter MCP Bridge" --print-codex-config
"$HOME/Applications/JMeter MCP.app/Contents/MacOS/JMeter MCP Bridge" --print-mcp-config
```

The first prints TOML suitable for `~/.codex/config.toml`; the second prints JSON for clients using `mcpServers` such as Cursor or Claude configurations. Neither prints credentials. Replace only the existing JMeter entry; do not duplicate it or remove other servers.

Example:

```toml
[mcp_servers.jmeter]
command = "/Applications/JMeter MCP.app/Contents/MacOS/JMeter MCP Bridge"
startup_timeout_sec = 90
tool_timeout_sec = 120
```

## Windows (x64)

The per-user installer places the console companion beside JMeter MCP:

```powershell
& "$env:LOCALAPPDATA\JMeter MCP Program\JMeter MCP Bridge.exe" --print-codex-config
& "$env:LOCALAPPDATA\JMeter MCP Program\JMeter MCP Bridge.exe" --print-mcp-config
```

Copy the generated stanza; no arguments, URL, token or external interpreter. The companion is not another desktop app or a new JMeter installation. Use only a Windows artifact from the exact build that has passed native bridge and installer tests.

## What happens at connection time?

1. The MCP client starts the bridge as a standard stdio MCP process.
2. The bridge determines whether the installed GUI owns its local launch lock. If not, it opens the packaged GUI; if so, it attaches to that instance.
3. It reads the owner-local token privately and authenticates directly to the native loopback endpoint, bypassing system proxies.
4. It verifies that the native owner mode is embedded GUI and pins that launch. The same open Test Plan is edited; there is no silently created headless scratch plan.
5. Native JMeter confirmation dialogs still appear for protected actions. No approval is emulated or made automatically.
6. Closing an assistant or its MCP bridge does not close your GUI. A new connection reuses it. If JMeter itself closes, the existing bridge refuses further actions; reconnect explicitly to start a new GUI instance.

For cold startup, allow up to 90 seconds in clients that support a startup timeout. Don't attempt to run a load test as a connectivity check.

## Verify

Ask the AI assistant to call `get_runtime_info` and inspect the current `get_tree_state`. Confirm `ownerMode: embedded-gui`, 60 tools for this bridge version, and the plan name you see in JMeter. Multiple clients attaching to the same desktop must return the same instance ID and see changes made through each other. Review any existing unsaved work before replacing a plan.

If the app did not start, open JMeter MCP normally and review the program's local launcher log. If an old standalone config remains, replace it with the one-command entry and reload the client's configuration once. A client that cannot execute local commands must use an appropriately scoped connection on its actual local host. Do not expose the local service publicly.

[Advanced direct HTTP and manual stock JMeter setup](CLIENT_CONNECTION.md) · [Desktop installer downloads](DESKTOP_INSTALLERS.md) · [Actual local bridge test evidence](../../evidence/macos-one-command-bridge-2026-12-27.md).
