# Getting started with JMeter MCP

JMeter MCP works inside the original JMeter GUI.

## Step 1: Install the JAR
Follow [JAR setup](JAR_PLUGIN.md). Copy one plugin into JMeter's lib/ext folder, then open stock JMeter with Java 21. No custom desktop installer.

## Step 2: Start MCP
Click the toolbar power icon; wait for its green check and hover for the current count.

## Step 3: Connect your local AI assistant
Use [client configuration](CLIENT_CONNECTION.md) and approve the native pairing prompt. Ask it to run get_runtime_info and inspect the tree without editing. The server itself is local, but your chosen AI client may send data to its configured model. Use synthetic plans initially.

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
