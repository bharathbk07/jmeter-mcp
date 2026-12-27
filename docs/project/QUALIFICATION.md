# Qualification and evidence

## Current v0.16.0 experimental release

[Release qualification](RELEASE_V0.16.0.md) · [Five-stage evidence](NEXT_FIVE_FEATURES.md) · [85 live tool schemas](../reference/TOOLS_V0.16_DEVELOPMENT.md)

![Actual v0.16.0 native GUI with 85 tools](../media/v0.14/native-85-tool-development.png)

Native macOS, Linux regression and Linux/Windows candidate tests passed. This is not independent remote cluster or live tenant qualification.

## Historical v0.14.0 qualification

**2026-12-27 · Apple Silicon macOS · Apache JMeter 5.6.3 · JDK 21 · Feather Wand 4.1.1.** Experimental release, not production qualification. [Release verification](RELEASE_V0.14.0.md). Original API-authoring source checkpoint `8ab3fb53c79f8cc056692f795d7ebbd9403ac79e` used JAR SHA-256 `69e676c1e0f9c447a1708d7a5f9259cdc679f258a97296f38aed44fef077be46`. Later GUI authoring JAR is separately verified below; the folder reorganization rebuilt that identical JAR.

## Actual native GUI and reports

![Actual native JMeter GUI with generated named API transactions, CSV, assertions and session extractor](../media/v0.14/native-gui-api-tree.png)

Native JMeter GUI reopened the real generated OpenAPI CSV draft; authenticated embedded MCP returned all 60 tools. Title bar cropped to exclude the local filesystem path. Both parent controllers have Generate parent sample enabled, verified in the actual saved JMX.

![Actual native API report from fresh managed replay](../media/v0.14/native-api-dashboard.png)

![Original native API report statistics](../media/v0.14/native-api-statistics.png)

![Native HAR CLI replay report](../media/v0.14/native-har-dashboard.png)

Actual original JMeter reports rendered in Chromium. Native report Total excludes aggregate parent rows in these fixtures; use managed counters to report distinct parent TPS and HTTP RPS. Small functional localhost fixtures, not capacity benchmarks.

## Fresh reruns for this documentation update

[Sanitized observed run counts](../../evidence/v0.14-docs-run.json) · [Actual assertion transcript excerpt](../../evidence/v0.14-docs-run.txt) · [60 live schemas](../tools-v0.14.json)

| Scenario | HTTP samples | Parent transactions | Errors | Result |
| --- | ---: | ---: | ---: | --- |
| OpenAPI login/order with CSV and fresh token | 2 | 2 | 0 | Passed |
| Postman login/order with CSV and fresh token | 2 | 2 | 0 | Passed |
| Explicit expected 404 and false business flag | 1 | 1 | 0 | Passed expected-negative assertion |
| URL-encoded form, special characters | 1 | 1 | 0 | Passed |
| HAR managed fresh replay | 2 | 1 | 0 | Passed |

Stale source digest, unsafe path, unsupported declared status, false business response HTTP 200, SLA failure and a +600 ms baseline delta were exercised as intentional controls. Native fresh CLI replay, native HTML, workload and live active-thread checks passed.

## End-to-end scope and previous evidence

| Domain | Verified | Still pending |
| --- | --- | --- |
| Runtime/packaging | [v0.6 Mac](../../evidence/macos-packaging-2026-12-27.md), current 60-tool GUI startup and launcher | Broader JMeter/JDK compatibility; normal menu Quit |
| GUI | [Native GUI rename/save/restart](../../evidence/macos-engineering-2026-12-27.md), v0.14 real plan screenshot | Broader GUI mutation; limited live correlation separately verified below |
| Browser/HAR | [v0.7 browser](../../evidence/macos-engineering-2026-12-27.md), [v0.11 three sessions](../../evidence/macos-advanced-correlation-2026-12-27.md), current fresh HAR replay | Native wildcard proxy; broader extraction/auth formats; browser recording not rerun v0.14 |
| API | [v0.14 native authoring](../../evidence/macos-api-authoring-2026-12-27.md) and fresh tests above | Complex authentication, dynamic paths and body formats |
| Execution/results | [v0.9 managed](../../evidence/macos-managed-2026-12-27.md), fresh JTL/report/SLA/baseline/live threads | Large-load and broader plan qualification |
| Distribution/CSV | [v0.8 TLS](../../evidence/macos-distributed-2026-12-27.md), [v0.10 workers](../../evidence/macos-managed-distributed-2026-12-27.md), [v0.13 CSV](../../evidence/macos-csv-staging-2026-12-27.md) | Independent remote hosts, authenticated transfer; native worker runs not rerun v0.14 |
| Dynatrace/RCA | [v0.12 trace evidence](../../evidence/macos-trace-investigation-2026-12-27.md), offline and mocked bounded adapter | Actual authorized tenant; correlation is not causal proof |

## Reproduce

Build using [PACKAGING](../setup/SOURCE_INSTALL.md), then use disposable local fixtures:

```sh
PLUGIN_JAR="$PWD/dist/jmeter-mcp-foundation-0.14.1-experimental.jar"
python3 tests/labs/api_definition_lab.py --jmeter-home "$JMETER_HOME" --plugin-jar "$PLUGIN_JAR" --java "$JAVA_HOME/bin/java"
python3 tests/labs/engineering_lab.py --jmeter-home "$JMETER_HOME" --plugin-jar "$PLUGIN_JAR" --java "$JAVA_HOME/bin/java"
python3 tests/labs/gui_lab.py --jmeter-home "$JMETER_HOME" --plugin-jar "$PLUGIN_JAR" --java-home "$JAVA_HOME"
```

No production endpoint, independent worker or live tenant was contacted. No raw HAR, JTL, private test data, token file or credential is included.

## Native JAR distribution
The old desktop installers are retired. See the current native toolbar test below.

## Native GUI authoring follow-up

![Native JMeter GUI with the authored transactions, response assertion, boundary extractor and business assertion](../media/v0.14/native-gui-live-authoring.png)

Actual native JMeter 5.6.3 window, captured after reopening the saved JMX. Temporary title path and lower empty portion cropped. Both Transaction Controllers have Generate parent sample enabled, proved in the native XML. Fresh native replay: two actual loopback HTTP calls and two parent transaction rows passed; HTTP 200 stale-token negative control correctly failed the business assertion. Concurrent clients using the same atomic snapshot accepted exactly one write; stale and missing revision attempts left the tree unchanged. [Guide](../guides/GUI_AUTHORING.md) · [Measured evidence](../../evidence/macos-gui-authoring-2026-12-27.md). Destructive GUI changes are not qualified by this test; the separate differential correlation test below verifies a limited profile.

## Repository reorganization regression

Rebuilt identical native overlay SHA-256 `18a6c612a9b9b1f1d8dcc027b5e4fb9620e81745e92efc819bc0cf50e4ca46c9`. Seven unit tests, relocated standalone package/replay, native live GUI authoring/reopen/negative control, OpenAPI and Postman playback, two-worker managed distribution, and fresh Mac app-image launch passed. [Reorganization evidence](../../evidence/repository-reorganization-2026-12-27.md).

## Native same-plan multi-group source follow-up

One actual native Test Plan contains two concurrent Thread Groups, one shared parent transaction referenced by both, and three scoped CSV listeners. Two runs had four HTTP and four parent rows each, with one deliberate HTTP-200 business failure isolated to Journey B. Separate files reconciled, old results preserved, parent-only missing HTTP population reported unavailable, and native HTML dashboard generated. [Guide](../guides/MULTI_GROUP_PLAN.md) · [Evidence](../../evidence/macos-gui-multi-group-2026-12-27.md).

## Live GUI differential correlation source follow-up

Two actual fresh native loopback probes identified one changing JSON session ID. The native plan remained unchanged until reviewed selection; stale scans and revisions, denied scan/apply and cancellation were verified. After explicit save, two HTTP and two parent rows passed in a fresh native replay. The test uses a fixture-only confirmation gate, not production dialog automation. [Guide](../guides/GUI_CORRELATION.md) · [Evidence](../../evidence/macos-gui-correlation-2026-12-27.md).

## Native MCP toolbar and local connection

![Native JMeter compact MCP icon](../media/v0.14/native-mcp-toolbar.png)

Actual stock JMeter 5.6.3, Java 21 on Apple Silicon: icon size unchanged across states, green check after readiness checks, tooltip reports 60 tools, default off, local pairing allow/deny, origin/host rejection, native edit, stop/restart and session revocation passed. [Measured evidence](../../evidence/macos-native-jar-controls-2026-12-27.md). Actual read-only MCP client connection to the installed exact JAR returned embedded-gui, manual local-session mode and 60 tools. Linux CI passed package, unit and native Xvfb GUI lifecycle checks. Windows JAR GUI and official Plugins Manager coexistence remain pending.

## v0.14.1 protected-action regression
Actual native approval dialog Deny left the exact tree unchanged; Allow on a dirty fixture without force retained the dirty-plan protection; explicit Allow with force on the disposable fixture opened the replacement JMX. Manual-local lifecycle and standalone regression passed. [Hotfix evidence](../../evidence/macos-native-approval-hotfix-2026-12-27.md) · [Release notes](RELEASE_V0.14.1.md).

## v0.15.0 independent GUI JAR

[Release qualification](RELEASE_V0.15.0.md) and [actual lifecycle evidence](../../evidence/macos-marketplace-isolation-2026-12-27.md): unique outer class marker, nested digest-verified backend, co-installed Feather Wand 4.1.1, actual Plugins Manager discovery/install/update/uninstall, original JMeter files preserved. The exact release JAR passed native macOS, Linux and Windows tests. Official catalogue maintainer review is separate.
