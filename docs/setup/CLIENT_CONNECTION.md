# Connect an AI assistant to JMeter MCP

**Recommended for desktop installer 1.14.2 and newer:** one native stdio executable. It opens JMeter if closed, or attaches to the already-running GUI, reads the private local bearer token internally, and forwards standard MCP messages. No Python, localhost URL, token copy, separate daemon or manual JMeter start required. [One-command guide](ONE_COMMAND_MCP.md).

The direct Streamable HTTP workflow below remains available for older packages, advanced integrations, and manually installed stock JMeter. A remote/cloud client without access to your computer's loopback cannot reach a local endpoint.

## Advanced manual HTTP — find connection information

| Setup | Endpoint | Token location |
| --- | --- | --- |
| Desktop Mac | Default `http://127.0.0.1:7414/mcp` | `~/Library/Application Support/JMeter MCP/private-home/.jmeter-ai/mcp-token` |
| Desktop Windows | Default `http://127.0.0.1:7414/mcp` | `%LOCALAPPDATA%\JMeter MCP\private-home\.jmeter-ai\mcp-token` |
| Manual embedded | Default configured in `bin/user.properties` (example 7397) | `~/.jmeter-ai/mcp-token` under the Java user's home |
| Standalone | Exact URL printed at startup | New owner-only token file selected by you |

The desktop launcher creates a file named `connection.txt` in the per-user application data directory. It contains the exact URL and token **file path**, not the token value. Open it after the app starts. The URL may be different if you set a custom port.

## 2. Configure your chosen client

In the client's MCP server settings:

- Name: `jmeter-mcp`
- Transport: Streamable HTTP
- URL: copy the exact local endpoint from `connection.txt`
- Authentication: Bearer; use the client's private secret/token-file or environment-variable mechanism

At the HTTP layer, the header is `Authorization: Bearer <local token>`. Never put the token in the URL, repository, screenshots, public config or chat. No public tunnel or firewall change is necessary for this local design. Client configuration formats vary; use its official instructions and make sure the client process runs on this computer.

## 3. Verify before editing

Ask your assistant:

> Connect to my JMeter MCP. Run get_runtime_info and tools/list, then show the currently open tree. Do not run a test or edit anything yet.

Expected: bridge 0.14.0, JMeter 5.6.3, Java 21, 60 tools, correct `ownerMode` (embedded-gui or standalone), instance ID and extension inventory. Newer source snapshots also advertise `atomicGuiTreeSnapshotSupported`, `guiSharedTransactionModulesSupported` and `guiScopedCsvListenerSupported`; verify actual capabilities before using them. A matching version is insufficient if the endpoint belongs to a separate JMeter instance.

POSIX/macOS developers can verify independently from the repo root (replace the port or token path if different):

```sh
python3 scripts/compatibility.py \
  --url http://127.0.0.1:7414/mcp \
  --token-file "$HOME/Library/Application Support/JMeter MCP/private-home/.jmeter-ai/mcp-token" \
  --mode embedded-gui
```

The helper's CLI file ownership check uses POSIX permissions; on Windows, configure your HTTP MCP client directly against the local private token and use the read-only runtime check. Windows native installed-client compatibility was checked through CI's local authenticated harness.

## Troubleshooting

- **Connection refused:** start JMeter MCP, wait for initialization and check `connection.txt`. If the port is occupied, stop only your own conflicting instance or choose a new port in `settings.properties`.
- **401/unauthorized:** confirm the exact token from that local instance and correct bearer mechanism. Do not share the token for troubleshooting.
- **Tools missing/incorrect mode:** select the correct instance, refresh the MCP client's discovery cache and compare runtime information. Do not point it at a standalone disk copy when the GUI has unsaved changes.
- **Stale edit:** get a fresh tree/revision before reviewing and retrying. A rejected or declined destructive action should not be retried automatically.
- **No AI provider configuration:** the MCP server itself can still run local tools; any model connection is managed by your chosen client.

Once verified, use [live GUI authoring](../guides/GUI_AUTHORING.md) or [API authoring](../guides/API_AUTHORING.md). Understand [security](../project/SECURITY.md) before connecting tools to sensitive plans.
