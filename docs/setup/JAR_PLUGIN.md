# Install the JMeter MCP plugin
Requires stock Apache JMeter 5.6.3 and Java 21. The same plugin JAR is portable across operating systems; the manual toolbar and pairing lifecycle have been verified on Apple Silicon and Linux CI; this exact Windows GUI path is not yet qualified.
1. Obtain the JAR and matching SHA-256 from the [v0.14.0 release](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.14.0) or [build from source](SOURCE_INSTALL.md). Verify the checksum. [Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.0/jmeter-mcp-foundation-0.14.0-experimental.jar) · [SHA-256](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.0/jmeter-mcp-foundation-0.14.0-experimental.jar.sha256).
2. Close JMeter. Copy only `jmeter-mcp-foundation-0.14.0-experimental.jar` to `JMETER_HOME/lib/ext/`. Do not keep an old MCP JAR or the upstream Feather Wand JAR alongside it; shared classes would conflict.
3. Open JMeter normally (`bin/jmeter` on macOS/Linux or `bin/jmeter.bat` on Windows).
4. Click the compact MCP power icon in the toolbar, or MCP > Start MCP Server. The server is OFF by default. Amber means checking; green check means its local listener, protocol ping, tool inventory and unpaired-session rejection passed. Hover to see the actual number of exposed tools (currently 60), status and endpoint. Red cross means startup failed.
5. Configure your local assistant using [client connection](CLIENT_CONNECTION.md). Allow a new client in the native JMeter dialog when prompted. No manual bearer token or separate server.
6. Click the green icon or MCP > Stop MCP Server to revoke all sessions. JMeter and its open plan remain open.
![Native compact MCP toolbar with green readiness check](../media/v0.14/native-mcp-toolbar.png)

Green means server readiness, not that an AI client is connected or every optional adapter is configured. Only explicitly approved tools may change or execute a plan. To uninstall, close JMeter and remove the plugin JAR; keep your plans and data.

## Verify the download

From the download folder on macOS:

```sh
shasum -a 256 -c jmeter-mcp-foundation-0.14.0-experimental.jar.sha256
```

On Windows PowerShell:

```powershell
Get-FileHash .\jmeter-mcp-foundation-0.14.0-experimental.jar -Algorithm SHA256
```

Expected SHA-256: `b947bccd24f70a346b5bd3fef2961cdda272415b8bc01ffd73950c94b26eb73b`. Compare the entire value before copying. This checks integrity, not a digital signature.
