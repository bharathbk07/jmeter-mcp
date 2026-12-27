# v0.7–v0.14 engineering tools and qualification

**When to use this:** after a test, you want to know whether it met the workload and response-time goals, what errors occurred, and how results compare with a baseline.

**What you need:** a native JTL file or an owned managed run, a chosen baseline or SLA and the workspace containing approved result files. For HTML generation use the native JMeter report tooling.

**What you get:** native sample summaries, latency percentiles, separate HTTP RPS and parent TPS, error/SLA comparisons, and native reports. Do not average percentiles from unrelated runs or infer a root cause without supporting backend evidence.

Experimental, local-first extension of stock Apache JMeter 5.6.3 and Feather Wand 4.1.1. All reported tests use synthetic loopback fixtures on Apple Silicon, Java 21. No production test or real observability tenant was contacted.

| Capability | Status and limitations |
|---|---|
| Multi-session differential correlation | Two or three independent exact ordered same-origin HAR captures. v0.11 adds exact JSON strings, safe custom response headers, unique literal hidden-input boundaries and cookie propagation to query/form/nested JSON/custom headers; unused nonce excluded. Fresh native and managed holdout tested. |
| Native JMeter GUI attachment | Embedded authenticated MCP starts with normal JMeter launcher; atomic revision snapshot, non-destructive native transaction creation and editing, stale rejection, explicit save/reopen and fresh replay verified. Destructive GUI operations and menu Quit unqualified. |
| Execution metrics | Native thread counters and selected CSV JTL snapshot; idle/completed results and concurrent active native thread polling verified. v0.9 managed child runs also provide separate live observed transaction/request rates, error rate and latency from native result events. |
| HAR to JMX | Native SaveService; one or multiple named parent Transaction Controllers, observed status assertions, explicit business assertions, native JSON/header/boundary extracts and a fresh Cookie Manager. Fresh native and managed replays passed. |
| Browser recording | Two isolated Chrome/Playwright journeys; MCP reconnect, exact recording ID stop and HAR flush verified; no system proxy change. Not native wildcard HTTP proxy recording. |
| HTML dashboard | Native JMeter report generation from completed results verified. |
| JTL result analysis | Native CSV parsing, per-label percentiles and errors; distinguish parent transaction and HTTP result populations. |
| Distributed testing | Manifest consistency, v0.8 native TLS RMI smoke and v0.10 reviewed bounded JMX across two local TLS workers, live distinct per-worker parent/HTTP counts and final reconciliation. Independent remote machines, broader plan profiles and data transfer pending. |
| Workload modelling | Closed-model minimum-cycle versus extra post-iteration delay; 61.45 seconds and 500 iterations/hour → 9 users. |
| SLA validation | Minimum evidence and sample counts, p95/error/rate checks, failing and insufficient-data cases tested. |
| Baseline comparison | Synthetic +600 ms latency delta verified; compare matched workloads. |
| Dynatrace integration | Offline normalized trace evidence plus v0.8 exact-ID DQL preview and approved live-read adapter; mock execute/poll contract verified, real tenant not contacted. |
| Root cause investigation | v0.12 opt-in W3C native HTTP linkage, exact trace ID and request-window joins, matched healthy same-label metrics, observed exclusive span timing without overlap double counting, exact error logs and coincident resource breaches. Missing evidence reported; not proof of backend causality. |

## Generated native structure

```text
Test Plan
└── Thread Group
    └── TXN_01_Recorded_Journey (Generate parent sample = true)
        ├── HTTP request: start
        │   ├── Response Assertion
        │   └── JSON Extractor (dynamic session ID)
        └── HTTP request: check
            ├── Response Assertion
            └── Business assertion
```

The native post-processor executes before assertions regardless of sibling display order. Add extractors only where evidence establishes a producer/consumer relationship. An observed HTTP success code is not a business-success assertion. The lab replay consumed a new token successfully.

## Reproduce

Build the local experimental artifact using [PACKAGING](../setup/SOURCE_INSTALL.md). Run the standalone launcher with an explicitly authorized local workspace. See `scripts/run_standalone.py --help` for workspace and optional operator-configured Node, Playwright, browser and allowed origin options. Browser capture requires an explicit approval and a separate temporary browser context. The default target is loopback HTTP; no global proxy, CA or credentials are changed. HAR can contain sensitive data; retain only private local files and review them before sharing. No raw HAR/JTL, credentials, token files or executable binaries belong in Git.

Run `tests/labs/engineering_lab.py --help`, `tests/labs/browser_recording_lab.py --help` and `tests/labs/gui_lab.py --help` for the actual fixture commands. The final 39-tool package passed the engineering, browser, package and GUI labs. Full source-overlay regression and portable correlation/CSV replay passed. See [v0.7 macOS qualification](../../evidence/macos-engineering-2026-12-27.md). The earlier [v0.6 macOS evidence](../../evidence/macos-packaging-2026-12-27.md) remains historical.

For future scope see [native distributed testing](https://jmeter.apache.org/usermanual/remote-test.html) and [official Dynatrace MCP](https://docs.dynatrace.com/latest/intelligence/dynatrace-mcp). Independent remote workers, actual tenant queries, broader multi-session extraction and causal investigation require separate qualification. See [v0.8 distributed and Dynatrace tool reference](DISTRIBUTED_AND_DYNATRACE.md).

See [v0.9 managed execution](MANAGED_EXECUTION.md) for the scoped native lifecycle.

See [v0.11 advanced HAR correlation](ADVANCED_CORRELATION.md) for the additional supported mechanisms and remaining restrictions.

See [v0.12 trace-linked investigation](TRACE_INVESTIGATION.md).

See [v0.13 native CSV staging](MANAGED_CSV_DATA.md) for approved dataset snapshots and actual isolated per-worker consumption.

See [v0.14 API definition authoring](API_AUTHORING.md): 60 discovered tools, local OpenAPI/Postman imports with explicit target, native named parent transactions and reviewed assertions, bindings and extractors.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
