# JMeter MCP

**Local-first AI integration for Apache JMeter · Experimental v0.14.0**

A companion to the original JMeter GUI and CLI, not a new load-testing engine. Connect an MCP-compatible assistant to JMeter to inspect, author, review, execute and analyze native test plans. The embedded endpoint starts with JMeter; standalone operation is optional.

[Download & install](docs/setup/DESKTOP_INSTALLERS.md) · [Getting started](docs/setup/GETTING_STARTED.md) · [60-tool reference](docs/reference/TOOLS.md) · [Evidence & screenshots](docs/project/QUALIFICATION.md) · [Architecture](docs/project/ARCHITECTURE.md) · [Security](docs/project/SECURITY.md) · [Build/install](docs/setup/SOURCE_INSTALL.md) · [Changelog](CHANGELOG.md)

## See it working

![Actual native JMeter 5.6.3 GUI displaying v0.14 API draft](docs/media/v0.14/native-gui-api-tree.png)

*Actual native GUI, not a mockup: managed CSV, named transactions, HTTP requests, exact status assertions, business assertions and JSON session extractor. Local title path cropped for privacy.*

![Actual native JMeter API report](docs/media/v0.14/native-api-dashboard.png)

*Actual native report from synthetic local OpenAPI replay: two HTTP requests, two named parent transactions, zero errors. Not a capacity benchmark.*

[Latest screenshot gallery, test evidence and limitations](docs/project/QUALIFICATION.md) · [Historical 49-second v0.5 demo video](docs/media/jmeter-mcp-demo.mp4) · [Demo walkthrough](docs/examples/DEMO.md)

## Features

| Area | Capability |
| --- | --- |
| Native GUI + standalone | Authenticated MCP, atomic live GUI tree/revision snapshot, revision-checked native transaction authoring and save; standalone guarded editing |
| Script authoring | HAR/OpenAPI/Postman → native JMX, named parent transactions, response and business assertions |
| Correlation | Two/three fresh sessions, JSON, boundary, header, cookie evidence; native extractors and fresh replay |
| Browser recording | Disposable isolated Playwright browser, recording ID, reconnect and HAR flush; no OS-wide proxy change |
| Test data | Reviewed native CSV staging, exact digest, unique key and local worker partitions |
| Execution | Approved bounded managed native tests, live threads, separate HTTP RPS/parent TPS, stop/status |
| Analysis | Native JTL and HTML reports, SLA, baseline, workload/pacing, error investigation |
| Distributed | Two actual local TLS RMI workers, reviewed bounded execution, per-worker counts and shard reconciliation |
| Observability | Trace-linked backend evidence, optional bounded Dynatrace read adapter (mock-tested) |

**Same-plan workflows:** build multiple user journeys as native Thread Groups, reuse one Transaction Controller through Test Fragments and Module Controllers, run concurrently, and analyze separate group and combined HTTP/TPS results. [Guide](docs/guides/MULTI_GROUP_PLAN.md).

**Verified:** Apache JMeter 5.6.3, Java 21, Feather Wand 4.1.1 on Apple Silicon macOS; 60 tools, latest native API/engineering tests passed, original GUI opened generated plan. Remaining: independent remote workers, actual Dynatrace tenant, wider version compatibility, destructive GUI edit coverage, broader GUI correlation profiles, concurrent multi-group managed execution and normal menu Quit. Experimental source and desktop builds; not production qualification.

## Simple MCP connection (installer 1.14.2+)

Configure your AI assistant with just the installed **JMeter MCP Bridge** executable. It starts the native GUI when closed, attaches to an existing instance when open, and reads its local token automatically. No Python, pasted token, URL or separate server. The GUI remains open after the assistant disconnects. [macOS / Windows setup and JSON/TOML examples](docs/setup/ONE_COMMAND_MCP.md).

The latest source build has passed the local Apple Silicon one-command acceptance; hosted Windows bridge qualification awaits its exact workflow result. Older linked packages do **not** contain the one-command companion.

## Quick start (older qualified installers)

1. Download a verified desktop package: [Mac Apple Silicon DMG](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982806267) or [Windows x64 EXE](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982838384).
2. Extract the ZIP, verify the checksum and install following the [step-by-step desktop setup](docs/setup/DESKTOP_INSTALLERS.md). These unsigned experimental GitHub Actions artifacts require GitHub sign-in and expire January 10, 2027. Use the corrected Windows package, not earlier candidates.
3. Launch JMeter MCP. JMeter, Java and the Feather Wand-based overlay are bundled; no separate server or Java installation is needed.
4. For installer 1.14.2 or later use the [one-command bridge](docs/setup/ONE_COMMAND_MCP.md). For older releases follow [manual client setup](docs/setup/CLIENT_CONNECTION.md).
5. Ask your client to call `get_runtime_info`, then inspect the current tree before any edits.

Both packages passed the latest native CI run; Windows actual install, default GUI, uninstall and synthetic workspace retention passed. The Mac native app-image smoke passed, and a previous locally installed DMG also passed. They are not signed/notarized production releases.

If you already use JMeter separately, follow the [manual source/plugin setup](docs/setup/SOURCE_INSTALL.md) to build the pinned overlay and attach it to a **disposable** compatible stock JMeter copy. Do not install the upstream Feather Wand JAR alongside the overlay.

[Understand JMeter, Feather Wand and MCP](docs/project/FEATHER_WAND.md) · [All documentation](docs/README.md)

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

## Repository navigation

- [docs/setup/](docs/setup/) – install, client connection, source build
- [docs/guides/](docs/guides/) – user workflows and features
- [docs/reference/](docs/reference/) – MCP tool catalog
- [docs/project/](docs/project/) – Feather Wand explanation, architecture, security, roadmap and qualification
- [src/](src/) – Java implementation
- [scripts/](scripts/) – build and runtime utilities
- [installer/](installer/) – native packaging
- [tests/labs/](tests/labs/) and [tests/unit/](tests/unit/) – integration and unit tests
- [examples/](examples/) and [evidence/](evidence/README.md) – demos and measured outcomes

[Full repository map](docs/project/REPOSITORY_MAP.md)

## Guides

- [Live GUI authoring](docs/guides/GUI_AUTHORING.md) · [Live differential correlation](docs/guides/GUI_CORRELATION.md) · [Multiple scripts in one plan](docs/guides/MULTI_GROUP_PLAN.md) · [API authoring](docs/guides/API_AUTHORING.md) · [Advanced HAR correlation](docs/guides/ADVANCED_CORRELATION.md)
- [Managed execution](docs/guides/MANAGED_EXECUTION.md) · [CSV data staging](docs/guides/MANAGED_CSV_DATA.md)
- [Distributed tests / Dynatrace](docs/guides/DISTRIBUTED_AND_DYNATRACE.md) · [Trace investigation](docs/guides/TRACE_INVESTIGATION.md)
- [Engineering tools](docs/guides/ENGINEERING_TOOLS.md) · [Roadmap](docs/project/ROADMAP.md) · [Qualification](docs/project/QUALIFICATION.md)

## Acknowledgements and license

Based on [Feather Wand v4.1.1](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), NaveenKumar Namachivayam (MIT; [LICENSE](LICENSE)), with [Apache JMeter](https://jmeter.apache.org/) as native engine (Apache-2.0). [References and acknowledgements](docs/project/ACKNOWLEDGEMENTS.md). This is an independent development experiment, not an official release. No third-party binary, raw HAR/JTL, private tokens or test credentials included.
