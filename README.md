# JMeter MCP

**Local-first AI integration for Apache JMeter · Experimental v0.14.0**

A companion to the original JMeter GUI and CLI, not a new load-testing engine. Connect an MCP-compatible assistant to JMeter to inspect, author, review, execute and analyze native test plans. The embedded endpoint starts with JMeter; standalone operation is optional.

[Download & install](docs/DESKTOP_INSTALLERS.md) · [Getting started](docs/GETTING_STARTED.md) · [60-tool reference](docs/TOOLS.md) · [Evidence & screenshots](docs/QUALIFICATION.md) · [Architecture](docs/ARCHITECTURE.md) · [Security](docs/SECURITY.md) · [Build/install](PACKAGING.md) · [Changelog](CHANGELOG.md)

## See it working

![Actual native JMeter 5.6.3 GUI displaying v0.14 API draft](docs/media/v0.14/native-gui-api-tree.png)

*Actual native GUI, not a mockup: managed CSV, named transactions, HTTP requests, exact status assertions, business assertions and JSON session extractor. Local title path cropped for privacy.*

![Actual native JMeter API report](docs/media/v0.14/native-api-dashboard.png)

*Actual native report from synthetic local OpenAPI replay: two HTTP requests, two named parent transactions, zero errors. Not a capacity benchmark.*

[Latest screenshot gallery, test evidence and limitations](docs/QUALIFICATION.md) · [Historical 49-second v0.5 demo video](docs/media/jmeter-mcp-demo.mp4) · [Demo walkthrough](docs/DEMO.md)

## Features

| Area | Capability |
| --- | --- |
| Native GUI + standalone | Authenticated MCP, runtime discovery, revision-checked native tree rename/save; standalone guarded editing |
| Script authoring | HAR/OpenAPI/Postman → native JMX, named parent transactions, response and business assertions |
| Correlation | Two/three fresh sessions, JSON, boundary, header, cookie evidence; native extractors and fresh replay |
| Browser recording | Disposable isolated Playwright browser, recording ID, reconnect and HAR flush; no OS-wide proxy change |
| Test data | Reviewed native CSV staging, exact digest, unique key and local worker partitions |
| Execution | Approved bounded managed native tests, live threads, separate HTTP RPS/parent TPS, stop/status |
| Analysis | Native JTL and HTML reports, SLA, baseline, workload/pacing, error investigation |
| Distributed | Two actual local TLS RMI workers, reviewed bounded execution, per-worker counts and shard reconciliation |
| Observability | Trace-linked backend evidence, optional bounded Dynatrace read adapter (mock-tested) |

**Verified:** Apache JMeter 5.6.3, Java 21, Feather Wand 4.1.1 on Apple Silicon macOS; 60 tools, latest native API/engineering tests passed, original GUI opened generated plan. Remaining: independent remote workers, actual Dynatrace tenant, wider version compatibility, GUI mutation coverage and normal menu Quit. Experimental source and desktop builds; not production qualification.

## Quick start

**New desktop setup:** [native Mac DMG and Windows EXE installers](docs/DESKTOP_INSTALLERS.md) include Java and JMeter. Native Mac and Windows authenticated 60-tool GUI app-image smoke tests passed; an installed Mac DMG launch also passed. Windows EXE install/uninstall and signing are not yet qualified. Download [Mac ARM64 DMG](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52105095476/artifacts/17975115164) or [Windows x64 EXE](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52105095476/artifacts/17974632755) (temporary workflow artifacts; GitHub sign-in). Unzip the download, verify its SHA-256, install the package, and launch JMeter MCP. Connect your assistant using the endpoint and private token-file path in connection.txt. No separate Java/JMeter setup. [Step-by-step instructions](docs/DESKTOP_INSTALLERS.md#install-and-launch). Source build remains available below.

Build with pinned dependencies and install into a disposable JMeter instance, not your normal installation:

```sh
export JMETER_HOME=/path/to/clean/apache-jmeter-5.6.3
export FEATHER_WAND_JAR=/path/to/jmeter-agent-4.1.1.jar
export JAVA_HOME=/path/to/jdk21
python3 package_plugin.py --jmeter-home "$JMETER_HOME" \
  --feather-wand-jar "$FEATHER_WAND_JAR" --output ./dist
```

Enable embedded MCP in user.properties; launch native JMeter and connect the authorized MCP client to the selected loopback URL with owner-local bearer authentication. Or run standalone. [Full setup](PACKAGING.md) and [client workflow](docs/GETTING_STARTED.md).

## Generated script hierarchy

```text
Test Plan
└── Thread Group
    ├── CSV Data Set Config (if needed)
    └── TXN_01_Authenticate (Generate parent sample = true)
        └── HTTP Request
            ├── Response Assertion
            ├── Business Assertion
            └── Correlation Extractor
```

Native post-processors execute before assertions regardless of visual sibling order. Review all drafts before any replay. HTTP 200 by itself is not business success.

## Guides

- [API authoring](docs/API_AUTHORING.md) · [Advanced HAR correlation](docs/ADVANCED_CORRELATION.md)
- [Managed execution](docs/MANAGED_EXECUTION.md) · [CSV data staging](docs/MANAGED_CSV_DATA.md)
- [Distributed tests / Dynatrace](docs/DISTRIBUTED_AND_DYNATRACE.md) · [Trace investigation](docs/TRACE_INVESTIGATION.md)
- [Engineering tools](docs/ENGINEERING_TOOLS.md) · [Roadmap](docs/ROADMAP.md) · [Qualification](docs/QUALIFICATION.md)

## Acknowledgements and license

Based on [Feather Wand v4.1.1](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), NaveenKumar Namachivayam (MIT; [LICENSE](LICENSE)), with [Apache JMeter](https://jmeter.apache.org/) as native engine (Apache-2.0). [References and acknowledgements](docs/ACKNOWLEDGEMENTS.md). This is an independent development experiment, not an official release. No third-party binary, raw HAR/JTL, private tokens or test credentials included.
