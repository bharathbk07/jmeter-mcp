# Getting started — v0.14

Use Apache JMeter 5.6.3 + JDK 21 + Feather Wand 4.1.1; build the local experimental overlay using [PACKAGING](../PACKAGING.md). Do not install into a production JMeter copy.

1. **Choose mode.** For embedded GUI, copy only the experimental JAR into a disposable stock JMeter lib/ext, enable MCP with the chosen loopback port in bin/user.properties, disable telemetry and start the original bin/jmeter. No extra persistent server is needed. For standalone, use run_standalone.py with a clean stock JMeter, selected workspace/plan and owner-private token file.
2. **Connect your MCP client.** Use Streamable HTTP, the exact selected loopback URL, and bearer authentication stored in a private local secret/configuration mechanism. Never publish the token in Git or chat. For a GUI with unsaved edits, select the GUI owner, not the disk copy. Example local compatibility check (substitute your own endpoint and token file):
```sh
python3 compatibility.py --url http://127.0.0.1:7397/mcp --token-file "$HOME/.jmeter-ai/mcp-token" --mode embedded-gui
```
Check bridge 0.14.0, JMeter 5.6.3, Java 21, mode, identity, extension fingerprint and 60 tools. A matching version alone is insufficient without the bridge and authentication.
3. **Author.** Inspect get_runtime_info/get_tree_state. Review revisions before changes and explicitly save. For OpenAPI or Postman use [API authoring](API_AUTHORING.md), or use [isolated browser HAR and differential correlation](ADVANCED_CORRELATION.md). Review native JMX and [CSV](MANAGED_CSV_DATA.md).
4. **Validate and run.** Configure the exact authorized local origin and workspace. Preview saved plan and digest; explicitly approve bounded managed replay. Poll/stop exact owned run ID. Check native business assertions, HTTP requests and parent transactions separately. [Managed execution](MANAGED_EXECUTION.md).
5. **Analyze.** Use JTL, workload, SLA, baseline and native dashboard tools. get_test_results and find_correlation_candidates actually run a test; do not use as a passive status check. For deeper evidence see [trace investigation](TRACE_INVESTIGATION.md) and [distributed/Dynatrace](DISTRIBUTED_AND_DYNATRACE.md).

![Actual generated native API plan](media/v0.14/native-gui-api-tree.png)

Reconnect to the same run/recording ID; never retry an expired or stale edit. [Live tool list](TOOLS.md) · [Security](SECURITY.md) · [Evidence](QUALIFICATION.md).
