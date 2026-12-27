# JMeter MCP documentation

New here? Start with the first three links. You do not need to read Java source code to use the application.

## 1. Understand and install

| Guide | What you'll learn |
| --- | --- |
| [What are JMeter, Feather Wand and MCP?](project/FEATHER_WAND.md) | How the three pieces fit together; why the overlay exists |
| [Getting started](setup/GETTING_STARTED.md) | Choose your mode, install, connect your assistant and perform your first safe check |
| [Desktop setup (Mac and Windows)](setup/DESKTOP_INSTALLERS.md) | Download, verify, install, open, find your connection details and troubleshoot |
| [Manual installation / build from source](setup/SOURCE_INSTALL.md) | Dependency versions, pinned upstream JAR, Mac and Windows commands, embedded vs standalone |
| [One-command MCP connection](setup/ONE_COMMAND_MCP.md) | Bundled executable opens/attaches to native GUI and handles authentication |
| [MCP client configuration](setup/CLIENT_CONNECTION.md) | Local endpoint, private bearer token, runtime checks and connection troubleshooting |

## 2. Use the features

| Goal | Step-by-step guide |
| --- | --- |
| Create multiple scripts in one plan, reuse transactions, run together and analyze | [Same-plan multi-group workflows](guides/MULTI_GROUP_PLAN.md) |
| Create a script in the original JMeter window | [Live GUI authoring](guides/GUI_AUTHORING.md) |
| Detect changing session values directly in the open plan | [Live GUI differential correlation](guides/GUI_CORRELATION.md) |
| Convert OpenAPI or a Postman collection | [API authoring](guides/API_AUTHORING.md) |
| Record a browser journey and correlate dynamic data | [Browser recording and multi-session correlation](guides/ADVANCED_CORRELATION.md) |
| Use different users or records in a test | [CSV test data](guides/MANAGED_CSV_DATA.md) |
| Approve a test, watch throughput, stop safely | [Managed execution](guides/MANAGED_EXECUTION.md) |
| Analyze response times, errors, thresholds and workload | [Engineering tools](guides/ENGINEERING_TOOLS.md) |
| Configure multiple load generators and observe their results | [Distributed and Dynatrace](guides/DISTRIBUTED_AND_DYNATRACE.md) |
| Investigate errors using backend trace evidence | [Trace investigation](guides/TRACE_INVESTIGATION.md) |

## 3. Check the evidence or contribute

- [Full 60-tool reference](reference/TOOLS.md) and [live machine-readable GUI schemas](tools-v0.14.json).
- [Actual screenshots and demo](examples/DEMO.md), [qualification matrix](project/QUALIFICATION.md), and [test evidence](../evidence/README.md).
- [Architecture](project/ARCHITECTURE.md), [security and privacy](project/SECURITY.md), [roadmap](project/ROADMAP.md), [acknowledgements and licensing](project/ACKNOWLEDGEMENTS.md).
- [Repository map and developer testing](project/REPOSITORY_MAP.md).

The old documentation URLs at this level point to their new categorized locations. The native tool manifest and media URLs remain stable so previously shared references still work.
