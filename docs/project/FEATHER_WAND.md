# Understand JMeter, Feather Wand and the MCP overlay

## What problem does this solve?

Apache JMeter is the load-testing engine. You normally build a test plan using its desktop interface or JMX XML files and then run that plan. An AI assistant cannot safely edit the live JMeter tree by merely reading a JMX file on disk: the GUI may contain unsaved changes. It also needs a clear way to inspect available tools, request approved edits and read execution results.

**Feather Wand**, originally the [JMeter AI project by NaveenKumar Namachivayam (QAInsights)](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), is an existing open-source JMeter plugin. We use its pinned v4.1.1 release as the foundation, including native JMeter tooling and MCP integration. The project respects its MIT license and credits its author. It is not our invention and this repository is not an official Feather Wand or Apache JMeter release.

**Model Context Protocol (MCP)** is a way for an AI client to discover callable tools and send structured requests. It is not a load-testing engine or a model. An assistant can ask a tool to inspect a plan or request an edit; JMeter still does the work.

## How these pieces fit together

```text
Your MCP-compatible AI client
        | authenticated local HTTP (127.0.0.1)
        v
JMeter MCP experimental overlay
        | extends pinned Feather Wand 4.1.1
        v
Original Apache JMeter 5.6.3 (GUI or standalone)
        |
        +-- native JMX, assertions, extractors, CSV
        +-- native HTTP execution, JTL results, HTML reports
```

| Component | Responsibility | Installation |
| --- | --- | --- |
| JMeter | Original GUI, test plan format and engine | Install stock Apache JMeter 5.6.3 separately |
| Feather Wand | Existing plugin foundation and agent/MCP tooling | Exact v4.1.1 input to the overlay builder |
| Our JMeter MCP overlay | Guards, runtime checks, advanced HAR/API authoring, bounded execution/results, data staging and observability | One JAR from GitHub Releases or local source build |
| Java 21 | Runs JMeter and the Java plugin | Install Java 21 separately if not already available |
| MCP client | The assistant you choose to operate the tools | Configure local server URL; approve native session once per connection |

## Do I need to install Feather Wand separately?

**No.** The [released JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.15.0/jmeter-mcp-0.15.0.jar) includes the pinned Feather Wand-derived backend. Install stock JMeter and Java separately; the independent v0.15.0 wrapper can coexist with original Feather Wand 4.1.1. Never install the legacy v0.14.x overlay alongside it. The upstream menu/chat/pet startup is replaced by the native MCP controls.

**If building manually**, download the official [Feather Wand 4.1.1 release JAR](https://github.com/QAInsights/jmeter-ai/releases/tag/v4.1.1). The build checks the input SHA-256, compiles this repository's Java overlay, and creates a new JAR while preserving the upstream license and other classes. It does not modify the input JAR. Build the independent outer GUI JAR using the [source steps](../setup/SOURCE_INSTALL.md). Install the outer JAR only. The raw overlay is an advanced legacy/standalone input and must not coexist with unmodified Feather Wand.

**Do I need a model API key?** No separate model key is required for the local MCP tools. If your chosen AI client is cloud-backed, its own provider and data-handling rules still apply; sending a plan or tool results to that assistant may transmit information. Do not assume an external AI model is local simply because the MCP endpoint is loopback. The local toolkit is tested with telemetry disabled.

## What was extended?

- Inspect the exact running JMeter instance, not an unrelated disk file.
- Guard edits by revision, require explicit approval for selected actions, preserve native JMX.
- Use HAR and OpenAPI/Postman definitions to generate reviewed scripts with named parent transactions, assertions and correlation.
- Stage CSV data safely; run bounded native local tests and observe TPS/RPS separately.
- Analyze native results, generate HTML dashboards, compare SLA/baselines and link trace evidence.

Read [getting started](../setup/GETTING_STARTED.md) next. For developer detail, see [architecture](ARCHITECTURE.md) and [upstream acknowledgement](ACKNOWLEDGEMENTS.md). For the verified scope and limitations, see [qualification](QUALIFICATION.md).
