# Experimental MCP plugin and standalone launcher

**Development handoff:** scripts target the experimental v0.14 code and pinned upstream Feather Wand 4.1.1, Apache JMeter 5.6.3, JDK 21. A source-only checkout is not itself a runnable plugin. These instructions build a separate experimental JAR locally; no upstream executable or JMeter binary is included in the repository. Original JMeter remains the engine and GUI. This is not an official Apache release and a bounded native GUI smoke test passed on Apple Silicon macOS (see below).

## Plugin setup
For a prebuilt JAR, see [JAR setup](JAR_PLUGIN.md). This section is for source builds.

## 1. Download the prerequisites

This path is for developers or experienced JMeter users. For a prebuilt plugin, use [JAR setup](JAR_PLUGIN.md).

1. Install a **JDK 21** from a trusted vendor, such as [Amazon Corretto 21](https://aws.amazon.com/corretto/) or [Eclipse Temurin](https://adoptium.net/). Verify `java -version` and `javac -version` both report 21. Install Python 3.12 or later from a trusted distribution.
2. Download stock [Apache JMeter 5.6.3](https://archive.apache.org/dist/jmeter/binaries/) (ZIP on Windows, TGZ on macOS/Linux); check Apache's official checksum. Extract to a new development folder. Do not replace a working JMeter installation.
3. Download [Feather Wand 4.1.1](https://github.com/QAInsights/jmeter-ai/releases/tag/v4.1.1), file `jmeter-agent-4.1.1.jar`, from the official release. Keep it outside JMeter until the overlay build finishes. Expected SHA-256: `1ac86dd1259aec6a7d54c7981ae91ea1394fab38c3f2355406ddae08858227a3`. Learn [what Feather Wand does](../project/FEATHER_WAND.md).

The build refuses a different upstream hash, JMeter version or non-JDK-21 compiler. The manual plugin build does not download anything.

## 2. Clone the repository and build the overlay

From a terminal in a development folder:

```sh
git clone https://github.com/bharathbk07/jmeter-mcp.git
cd jmeter-mcp
```

### macOS / Linux terminal

Replace paths with your actual extracted folders. On macOS, `/usr/libexec/java_home -v 21` can locate a registered JDK.

```sh
export JMETER_HOME="$HOME/tools/apache-jmeter-5.6.3"
export FEATHER_WAND_JAR="$HOME/Downloads/jmeter-agent-4.1.1.jar"
export JAVA_HOME="/path/to/jdk21"
"$JAVA_HOME/bin/java" -version
"$JAVA_HOME/bin/javac" -version
python3 scripts/package_plugin.py --jmeter-home "$JMETER_HOME" \
  --feather-wand-jar "$FEATHER_WAND_JAR" --javac "$JAVA_HOME/bin/javac" --output ./dist
```

### Windows PowerShell

Run from the repository root. Replace paths with your actual downloads, extract and JDK locations.

```powershell
$env:JMETER_HOME = "$HOME\tools\apache-jmeter-5.6.3"
$env:FEATHER_WAND_JAR = "$HOME\Downloads\jmeter-agent-4.1.1.jar"
$env:JAVA_HOME = "C:\path\to\jdk21"
& "$env:JAVA_HOME\bin\java.exe" -version
& "$env:JAVA_HOME\bin\javac.exe" -version
python scripts/package_plugin.py --jmeter-home "$env:JMETER_HOME" --feather-wand-jar "$env:FEATHER_WAND_JAR" --javac "$env:JAVA_HOME\bin\javac.exe" --output ./dist
```

The expected artifact is `dist/jmeter-mcp-foundation-0.16.0-experimental.jar` plus `.sha256`. The original third-party binary is not modified. The package preserves the upstream daemon and GUI discovery metadata, copies only this project's compiled overlay classes, and carries its own experimental bridge identity. A local checksum detects unintentional changes; it is not a digital signature or a substitute for trusting the build source.

## Standalone mode (no JMeter GUI required)

The current standalone helper uses POSIX ownership permissions; its native lifecycle is qualified on macOS, not Windows. For Windows use the embedded GUI path.

Use a separate clean JMeter distribution, an authorized local JMX and a private token directory. No token is printed by this launcher. The endpoint is local-only and the owner-only token file is removed on normal shutdown.

```sh
mkdir -m 700 ./private-mcp
python3 scripts/run_standalone.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar ./dist/jmeter-mcp-foundation-0.16.0-experimental.jar \
  --plan /absolute/path/authorized-local-plan.jmx \
  --token-file ./private-mcp/token
```

The launcher reports the selected loopback MCP URL and token file path, then remains active. Use Ctrl-C to stop it, or `--watch-stdin` for an owning process to request shutdown by closing stdin. It rejects duplicate installed Feather Wand/MCP backends, incompatible JMeter/Java, digest mismatch and overwriting an existing token path. To inspect the endpoint from a second terminal, use the printed URL:

```sh
python3 scripts/compatibility.py --url http://127.0.0.1:<printed-port>/mcp \
  --token-file ./private-mcp/token --mode standalone
```

Configure an MCP-compatible client with the printed Streamable HTTP endpoint and owner-local bearer token. Do not paste token values into source code, Git commits, screenshots, shared logs or chat. Approval-required destructive actions need the trusted local IDE/SSE approval workflow; without an approver, they are refused. The launcher does not run the loaded plan automatically. The current build is for local development; do not load or execute arbitrary untrusted JMX.

## Embedded JMeter GUI (recommended independent outer JAR)

Build the foundation as above, then build the independent outer JAR:
```sh
python3 marketplace/build_isolated.py --backend dist/jmeter-mcp-foundation-0.16.0-experimental.jar --jmeter-home "$JMETER_HOME" --javac "$JAVA_HOME/bin/javac" --output dist/jmeter-mcp-0.16.0.jar
```
On Windows use the corresponding paths and `javac.exe`. Install **only** the outer JAR using [the installation guide](../../marketplace/INSTALL.md). Do not install the foundation alongside it. The following overlay section is for isolated backend developer tests only.

### Legacy foundation overlay developer testing

Use a disposable copy of Apache JMeter 5.6.3 first. With its GUI stopped, copy the experimental JAR into that copy's `lib/ext/`; do **not** install the original `jmeter-agent-4.1.1.jar` alongside it. The overlay already includes the upstream foundation. Two JARs can load duplicate plugin classes and start conflicting endpoints.

macOS/Linux:
```sh
cp ./dist/jmeter-mcp-foundation-0.16.0-experimental.jar "$JMETER_HOME/lib/ext/"
```

Windows PowerShell:
```powershell
Copy-Item .\dist\jmeter-mcp-foundation-0.16.0-experimental.jar "$env:JMETER_HOME\lib\ext\"
```
 In that copy's `bin/user.properties` add these properties (avoid duplicating existing keys):

```properties
jmeter.ai.mcp.server.enabled=false
jmeter.ai.mcp.server.port=7397
jmeter.ai.telemetry.enabled=false
jmeter.ai.embeddings.local.download=false
```

Launch with telemetry explicitly disabled:

```sh
export FEATHER_WAND_TELEMETRY=0
"$JMETER_HOME/bin/jmeter"
```

Windows PowerShell:

```powershell
$env:FEATHER_WAND_TELEMETRY = "0"
& "$env:JMETER_HOME\bin\jmeter.bat"
```

Click the native MCP icon to start. Use [client setup](CLIENT_CONNECTION.md) to connect and approve the local negotiated session. Legacy advanced auto-start bearer mode is retained only with enabled=true; not the default. Select the correct endpoint rather than switching to a disk copy when the GUI owns unsaved edits. On macOS this has been tested using the normal launcher, actual live GUI-owned tree rename, explicit save and process-group shutdown/restart. v0.7 additionally qualifies a revision-checked rename and explicit save in the native GUI; native non-destructive transaction authoring, atomic tree/revision snapshots and correlated replay are now verified; destructive GUI editing, broader correlation profiles, menu Quit and wider compatibility remain unqualified. Historical native v0.14 GUI screenshot and 60-tool discovery are [documented](../project/QUALIFICATION.md). Avoid unattended GUI mutation. Compatibility checks alone do not verify the full lifecycle.

**Rollback:** close JMeter, remove only the experimental JAR from the disposable copy, remove the added user-property settings (or restore your backup copy), and restart stock JMeter. Do not overwrite an existing Feather Wand plugin or a personal JMeter installation. On an existing installed app, make a backup and ask before changing it. A GUI issue is distinct from standalone daemon status.

## Validation

```sh
python3 -m unittest discover -s tests/unit -p "test_*.py"
python3 tests/labs/package_lab.py --jmeter-home "$JMETER_HOME" --plugin-jar ./dist/jmeter-mcp-foundation-0.16.0-experimental.jar
```

The archive unit test exercises duplicate/signature rejection and deterministic archive entry writing. The integration lab exercises the actual packaged standalone launcher against a localhost fixture: version and capability discovery, owner-only token file, stale session failure, reviewed native correlation and fresh playback, plus clean shutdown. It is not a GUI test.

### Native GUI smoke and relocated CSV test

Use a desktop-capable session and a clean stock JMeter directory. `tests/labs/gui_lab.py` creates its own disposable copy and exits only its owned process group. It does not install into your normal JMeter.

```sh
python3 tests/labs/gui_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar ./dist/jmeter-mcp-foundation-0.16.0-experimental.jar \
  --java-home "$JAVA_HOME"
./build.sh
python3 tests/labs/correlation_lab.py --jmeter-home "$JMETER_HOME" \
  --feather-wand-jar "$FEATHER_WAND_JAR" --portable-native
```

The relocated fixture deliberately changes the saved CSV path to a relative path; the parameterization tool currently emits an absolute path. The standalone launcher emitted SLF4J binding warnings on Mac (no SLF4J provider); assertions and MCP tests passed, but logging integration needs cleanup before a production release. See the [macOS run evidence](../../evidence/macos-packaging-2026-12-27.md).


## Optional v0.8 adapters

For the local distributed smoke test, pass `--distributed-python /absolute/path/to/python3 --distributed-script /absolute/path/to/distributed_lab.py --distributed-jmeter-home /absolute/path/to/clean/apache-jmeter-5.6.3` to the standalone launcher. For GUI mode use system properties `jmeter.mcp.distributed.python`, `jmeter.mcp.distributed.script`, and `jmeter.mcp.distributed.jmeter_home`. The adapter will not accept an arbitrary command, plan, or host.

For live Dynatrace, only configure an authorized sandbox tenant through `--dynatrace-host <environment>.apps.dynatrace.com --dynatrace-token-file /owner-private/token` (GUI: `jmeter.mcp.dynatrace.host` and `jmeter.mcp.dynatrace.token_file`). Use a least-privilege platform token or OAuth access token and keep the file owner-only (0600 or 0400); never paste credentials into MCP arguments. No query is sent during startup or preview. Live query qualification requires actual tenant permission; current tests use a mock transport.

See [distributed and trace evidence](../guides/DISTRIBUTED_AND_DYNATRACE.md).


## v0.9 managed runs

Set `--run-allowed-origin http://127.0.0.1:<authorized-test-port>` in standalone mode, or the Java system property `jmeter.mcp.run.allowed_origin` in GUI mode. Only an exact operator-approved loopback HTTP origin is allowed. The managed profile requires a saved workspace JMX, one bounded Thread Group, named Transaction Controllers with Generate parent sample enabled, HTTP samplers and sibling assertions/extractors. Unsupported scripts, plugins, dynamic hosts, external downloads and redirects are refused. Original JMeter tools remain available for other authorized workflows. Review and approve the exact SHA-256 preview before starting; polling and stopping use the returned run ID. See [managed execution](../guides/MANAGED_EXECUTION.md).


## v0.10 reviewed distributed execution

Configure both the optional distributed adapter and the exact managed run loopback origin. Use `preview_managed_distributed_run` to inspect aggregate thread/sample multiplication, then `start_managed_distributed_run` with the reviewed digest, worker count, exact aggregate threads, new output path and timeout. Both workers execute the same immutable saved JMX. Poll and stop the exact owned run via its run ID. See [distributed operation and worker preparation](../guides/DISTRIBUTED_AND_DYNATRACE.md).

CSV data partitioning and actual worker inventory export prepare independent-worker deployment. v0.13 supports one exact managed native CSV Data Set config with approved source data or worker shard manifest. It does not upload data to external machines or enable arbitrary CSV paths. For portable inventory, see `python3 scripts/worker_inventory.py --help`.

For advanced HAR conversion see [native correlation and named transactions](../guides/ADVANCED_CORRELATION.md). The expanded converter keeps the previously supported single-transaction and JSON-to-query workflow.

## v0.12 trace-linked investigation

Managed local runs can explicitly opt in with `trace_context: true` in the confirmed start arguments. The native child emits distinct W3C sampled traceparent headers and a private trace-links.json associated with actual sample results. This is disabled by default; the sampled flag can affect telemetry overhead. Use `investigate_trace_linked_results` with locally normalized spans, or the newly bounded approved Dynatrace export. See [trace-linked investigation](../guides/TRACE_INVESTIGATION.md).

## v0.13 native CSV staging

Use `prepare_managed_csv_plan` to add a native CSV Data Set Config with explicit header names to a saved managed-profile JMX, or author the equivalent supported config yourself. The single-run preview requires a scoped CSV; the distributed preview requires the partition manifest. Both require matching digests at start. No recycling, exact headers and row capacity, no duplicate rows across worker shards, and optional unique identity column. See [native CSV staging](../guides/MANAGED_CSV_DATA.md).

## v0.14 API authoring

Same embedded or standalone JAR; configure a scoped workspace for reviewed new JMX drafts. No network/LLM key needed to preview or convert local definitions. [API authoring](../guides/API_AUTHORING.md) · [Client workflow](GETTING_STARTED.md) · [Qualification](../project/QUALIFICATION.md).

For the independent marketplace GUI wrapper, build the pinned foundation JAR above then run `python3 marketplace/build_isolated.py --backend <foundation-jar> --jmeter-home "$JMETER_HOME" --javac "$JAVA_HOME/bin/javac" --output dist/jmeter-mcp-0.16.0.jar`. Install the outer JAR only. See [independent plugin setup](../../marketplace/INSTALL.md).
