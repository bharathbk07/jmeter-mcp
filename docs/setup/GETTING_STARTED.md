# Getting started with JMeter MCP

JMeter MCP brings structured AI assistance to **the real Apache JMeter**, rather than replacing JMeter. The desktop application contains JMeter, Java and our pinned Feather Wand overlay. [Learn how the three pieces fit together](../project/FEATHER_WAND.md).

**Using desktop installer 1.14.2?** Start with [one-command connection](ONE_COMMAND_MCP.md). No bearer token setup or separate JMeter launch. Older installers and advanced modes use the manual HTTP connection below.

## Step 1: Choose the setup

| If you want… | Use |
| --- | --- |
| The simplest way to start on an Apple Silicon Mac or Windows x64 | [Desktop installer](DESKTOP_INSTALLERS.md) |
| MCP inside a separate stock JMeter installation | [Manual/source installation](SOURCE_INSTALL.md) |
| No open GUI, for developer automation against a saved JMX | [Standalone source setup](SOURCE_INSTALL.md#standalone-mode-no-jmeter-gui-required) (POSIX/macOS qualified) |

Use a disposable setup and a synthetic test plan first. This project is an experimental development checkpoint, not production-qualified software.

## Step 2: Download and open JMeter

For a supported desktop platform, download the verified installer artifact, extract the ZIP containing the installer and SHA-256 file, verify it, and install it as described in the [desktop guide](DESKTOP_INSTALLERS.md). Starting **JMeter MCP** opens the original JMeter GUI and its local MCP automatically. You do not need to download Java or Feather Wand separately for the desktop package.

For a manual setup, follow the [source guide](SOURCE_INSTALL.md) to verify and build the overlay JAR, copy only that JAR into a clean JMeter 5.6.3 copy, enable the embedded MCP in its properties, and open it normally.

## Step 3: Connect your AI assistant

Find `connection.txt` in the data folder listed in the [client guide](CLIENT_CONNECTION.md), then set up a Streamable HTTP MCP server using the loopback URL and local private bearer token. A client that runs only in the cloud cannot directly reach the Mac or PC's loopback endpoint.

Start with read-only inspection:

> Show me the connected JMeter version, MCP tools, and current plan tree. Do not edit or run anything.

Confirm `get_runtime_info` shows the intended owner mode and 60 tools; use its actual capability flags when choosing newer features. Never paste the bearer token into chat.

## Step 4: Create and review a small script

- **Already have a plan open?** [Inspect and edit the live tree](../guides/GUI_AUTHORING.md). If available, ask for the atomic tree/revision snapshot before changing each element.
- **Have an OpenAPI spec or Postman collection?** [Preview it and generate native JMX](../guides/API_AUTHORING.md); review statuses, bindings and business assertions.
- **Need a browser flow?** [Record a separate browser session, compare captures and correlate](../guides/ADVANCED_CORRELATION.md). The test browser's proxy configuration does not replace your system proxy.
- **Need different users/data?** [Prepare reviewed CSV data](../guides/MANAGED_CSV_DATA.md).

Always keep named Transaction Controllers with Generate parent sample enabled, then HTTP requests, response assertions and correlation extractors beneath their own request. Assertions and extractors are siblings visually; JMeter runs post-processors before assertions.

![Actual native JMeter GUI authored by MCP](../media/v0.14/native-gui-live-authoring.png)

## Step 5: Run a controlled test and analyze

Use only an authorized target. The managed execution profile is intentionally bounded to an explicitly configured loopback origin. Preview the saved plan and its digest, review workload and data, approve execution, and poll the exact run ID. See [managed execution](../guides/MANAGED_EXECUTION.md). A plain HTTP 200 does not establish business success: check assertions and native result rows. Transaction TPS and HTTP RPS are different measurements.

For results or troubleshooting, see [engineering tools](../guides/ENGINEERING_TOOLS.md), [trace investigation](../guides/TRACE_INVESTIGATION.md) and [distributed/Dynatrace](../guides/DISTRIBUTED_AND_DYNATRACE.md). Local synthetic integration labs and their actual outputs are indexed in [test evidence](../../evidence/README.md).

**Safety:** `get_test_results` and `find_correlation_candidates` actually run a test. Do not use them as passive status checks. An expired approval, stale revision or rejected action must be reviewed rather than silently retried.

[Documentation home](../README.md) · [Tool reference](../reference/TOOLS.md) · [Qualification and limitations](../project/QUALIFICATION.md)
