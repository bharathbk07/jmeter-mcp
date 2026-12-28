# JMeter MCP

**Local-first AI integration for Apache JMeter · v0.16.0 experimental release**

**New in v0.16.0:** the native registry grows from 60 to 85 tools; [five-stage plan](docs/project/NEXT_FIVE_FEATURES.md), [actual live schemas](docs/reference/TOOLS_V0.16_DEVELOPMENT.md) and [central controller/worker architecture](docs/project/CENTRAL_DISTRIBUTED_CONTROL.md). [Previous qualified release v0.15.0](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.15.0) remains available; the closed marketplace PR #949 described that version. The standalone GitHub JAR remains available.

A companion to the original JMeter GUI and CLI, not a new load-testing engine. Connect an MCP-compatible assistant to JMeter to inspect, author, review, execute and analyze native test plans. The embedded endpoint starts only when you click the native MCP toolbar icon; standalone operation is optional.

[Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar) · [Release notes](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.16.0) · [Install](marketplace/INSTALL.md) · [Getting started](docs/setup/GETTING_STARTED.md) · [85-tool reference](docs/reference/TOOLS_V0.16_DEVELOPMENT.md) · [Evidence & screenshots](docs/project/QUALIFICATION.md) · [Architecture](docs/project/ARCHITECTURE.md) · [Security](docs/project/SECURITY.md) · [Build/install](docs/setup/SOURCE_INSTALL.md) · [Changelog](CHANGELOG.md)

## See it working

![Actual native JMeter 5.6.3 GUI displaying v0.14 API draft](docs/media/v0.14/native-gui-api-tree.png)

*Actual native GUI, not a mockup: managed CSV, named transactions, HTTP requests, exact status assertions, business assertions and JSON session extractor. Local title path cropped for privacy.*

![Actual native JMeter API report](docs/media/v0.14/native-api-dashboard.png)

*Actual native report from synthetic local OpenAPI replay: two HTTP requests, two named parent transactions, zero errors. Not a capacity benchmark.*

[Latest screenshot gallery, test evidence and limitations](docs/project/QUALIFICATION.md) · [Demo walkthrough](docs/examples/DEMO.md)

![Actual v0.16.0 native GUI exposing 85 tools](docs/media/v0.14/native-85-tool-development.png)

## Features

New in this release:
- [Script Doctor](docs/guides/SCRIPT_DOCTOR.md): validate, diff, review patches, checkpoint and rollback saved plans.
- [Replay Doctor](docs/guides/REPLAY_DOCTOR.md): variable dependencies, failure diagnosis and correlation replay comparisons.
- [Population and data](docs/guides/POPULATION_AND_DATA.md): validate CSV capacity and generate reviewed native multi-group workload drafts.
- [Run investigation](docs/guides/RUN_INVESTIGATION.md): preflight, failed samples, persisted run history and generator health.
- [Central controller and integrations](docs/guides/CENTRAL_CLUSTER_AND_INTEGRATIONS.md): one MCP previews/generates native controller-worker configurations, manages approved controller-owned local TLS workers, and analyzes browser and trace/log evidence. Independent external worker execution remains unqualified.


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

**v0.16.0 qualification:** exact release JAR verified locally on Apple Silicon; Linux and Windows native candidate jobs and Linux cumulative regression passed. See [current evidence and limits](docs/project/RELEASE_V0.16.0.md).

**Historical qualification:** Apache JMeter 5.6.3, Java 21, Feather Wand 4.1.1 on Apple Silicon macOS; 60 tools, latest native API/engineering tests passed, original GUI opened generated plan. Remaining: independent remote workers, actual Dynatrace tenant, wider version compatibility, destructive GUI edit coverage, broader GUI correlation profiles, concurrent multi-group managed execution and normal menu Quit. v0.14.1 fixes the native protected-action approval and passed the actual macOS GUI Allow/Deny, restart and standalone regression. v0.14.1 passed Linux CI. v0.15.0 independently isolates the backend; the exact release JAR passed native macOS, Linux and Windows qualifications, including original Feather Wand coexistence and Plugins Manager 2.0 lifecycle. Not production qualification.

## Quick start: one JAR
1. Download the [plugin JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar) and [checksum](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar.sha256), or build it locally.
2. Copy the JAR into stock JMeter 5.6.3's `lib/ext` and launch with Java 21.
3. Click the compact MCP icon. A green check indicates readiness; hover shows the actual tools exposed.
4. Connect your local assistant to `http://127.0.0.1:7397/mcp` and approve the native session prompt. No manual token or separate server.
5. Click again to stop MCP without closing JMeter.

![Actual native MCP toolbar](docs/media/v0.14/native-mcp-toolbar.png)

[Install the JAR](docs/setup/JAR_PLUGIN.md) · [Client configuration](docs/setup/CLIENT_CONNECTION.md) · [Source build](docs/setup/SOURCE_INSTALL.md). The independent outer JAR privately isolates the MIT-licensed Feather Wand-derived backend. It can coexist with original Feather Wand 4.1.1 in the tested setup; remove all previous JMeter MCP JARs first (including legacy overlays). The installer/bridge distribution is retired.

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
- [tests/labs/](tests/labs/) and [tests/unit/](tests/unit/) – integration and unit tests
- [examples/](examples/) and [evidence/](evidence/README.md) – demos and measured outcomes

[Full repository map](docs/project/REPOSITORY_MAP.md)

## Guides

- [Live GUI authoring](docs/guides/GUI_AUTHORING.md) · [Live differential correlation](docs/guides/GUI_CORRELATION.md) · [Multiple scripts in one plan](docs/guides/MULTI_GROUP_PLAN.md) · [API authoring](docs/guides/API_AUTHORING.md) · [Advanced HAR correlation](docs/guides/ADVANCED_CORRELATION.md)
- [Managed execution](docs/guides/MANAGED_EXECUTION.md) · [CSV data staging](docs/guides/MANAGED_CSV_DATA.md)
- [Distributed tests / Dynatrace](docs/guides/DISTRIBUTED_AND_DYNATRACE.md) · [Trace investigation](docs/guides/TRACE_INVESTIGATION.md)
- [Engineering tools](docs/guides/ENGINEERING_TOOLS.md) · [Roadmap](docs/project/ROADMAP.md) · [Qualification](docs/project/QUALIFICATION.md)

## JMeter Plugins Manager marketplace

[Marketplace qualification and status](marketplace/README.md) — the independently detected v0.15.0 plugin passes actual manager install/update/uninstall and native coexistence with Feather Wand. [Marketplace PR #949](https://github.com/undera/jmeter-plugins/pull/949) was closed unmerged on 2026-12-28 because Feather Wand is already listed. We respect the catalogue decision and are pursuing targeted upstream contributions. **Independent manual installation remains available:** [download the public v0.16.0 JAR directly](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar) ([SHA-256](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar.sha256)); no GitHub sign-in or Plugins Manager listing is required. Use the installation steps above.

## Acknowledgements and license

Based on [Feather Wand v4.1.1](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), NaveenKumar Namachivayam (MIT; [LICENSE](LICENSE)), with [Apache JMeter](https://jmeter.apache.org/) as native engine (Apache-2.0). [References and acknowledgements](docs/project/ACKNOWLEDGEMENTS.md). This is an independent development experiment, not an official release. Source checkout contains no third-party binaries, raw customer HAR/JTL, private tokens or test credentials. The GitHub release JAR includes pinned upstream classes and notices.
