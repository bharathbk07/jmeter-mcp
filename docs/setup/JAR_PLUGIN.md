# Install the JMeter MCP plugin
Requires stock Apache JMeter 5.6.3 and Java 21. The independent v0.16.0 experimental plugin is the current GUI workflow. See [marketplace installation and coexistence](../../marketplace/INSTALL.md).
1. Obtain the JAR and matching SHA-256 from the [v0.16.0 release](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.16.0) or [build from source](SOURCE_INSTALL.md). Verify the checksum. [Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar) · [SHA-256](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar.sha256).
2. Close JMeter. Copy only `jmeter-mcp-0.16.0.jar` to `JMETER_HOME/lib/ext/`. Remove all previous JMeter MCP JARs first, including v0.14.x overlays and v0.15.0. Original Feather Wand 4.1.1 may coexist with the independent plugin; use distinct server ports if both MCP servers are running.
3. Open JMeter normally (`bin/jmeter` on macOS/Linux or `bin/jmeter.bat` on Windows).
4. Click the compact MCP power icon in the toolbar, or MCP > Start MCP Server. The server is OFF by default. Amber means checking; green check means its local listener, protocol ping, tool inventory and unpaired-session rejection passed. Hover to see the actual number of exposed tools (currently 85), status and endpoint. Red cross means startup failed.
5. Configure your local assistant using [client connection](CLIENT_CONNECTION.md). Allow a new client in the native JMeter dialog when prompted. No manual bearer token or separate server.
6. Click the green icon or MCP > Stop MCP Server to revoke all sessions. JMeter and its open plan remain open.
![Native compact MCP toolbar with green readiness check and 85 tools](../media/v0.14/native-85-tool-development.png)

Green means server readiness, not that an AI client is connected or every optional adapter is configured. Only explicitly approved tools may change or execute a plan. To uninstall, close JMeter and remove the plugin JAR; keep your plans and data.

## Verify the download

From the download folder on macOS:

```sh
shasum -a 256 -c jmeter-mcp-0.16.0.jar.sha256
```

On Windows PowerShell:

```powershell
Get-FileHash .\jmeter-mcp-0.16.0.jar -Algorithm SHA256
```

Expected SHA-256: `9e061253f705189373008582ec6416328c8a5ec84f61edb5f8a218f8e4e11147`. Compare the entire value before copying. This checks integrity, not a digital signature.
