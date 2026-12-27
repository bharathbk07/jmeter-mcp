# Repository map for users and developers

The repository is source-only. Large generated packages, local dependencies, temporary JMX plans and private credentials are not committed.

```text
jmeter-mcp/
├── README.md           Start here: downloads, features and links
├── LICENSE             Upstream MIT license
├── CHANGELOG.md        Version history
├── PACKAGING.md        Compatibility link to the manual setup guide
├── docs/
│   ├── README.md       Documentation table of contents
│   ├── setup/          Install, build, configure a client, troubleshoot
│   ├── guides/         Feature workflows
│   ├── reference/      Full MCP tool catalog
│   ├── project/        Architecture, security, acknowledgements, roadmap, qualification
│   ├── examples/       Demonstration guide
│   ├── media/          Genuine screenshots and historical video
│   └── tools-v0.14.json  Stable live GUI schema manifest
├── src/                Java overlay (daemon + MCP server)
├── scripts/            Build, standalone launcher, runtime handshake, worker helper
├── installer/          Native Mac/Windows packaging and desktop launcher
├── browser/            Isolated Playwright HAR recorder helper
├── fixtures/           Shared synthetic API and CSV test data
├── tests/
│   ├── unit/           Packaging and checksum regression tests
│   ├── labs/           Real native local integration scenarios (GUI and headless)
│   └── java/           Java adapter tests
├── examples/           Reproducible historical demo scripts
├── evidence/           Observed test results and notes
└── .github/workflows/  Windows and Mac native installer CI
```

Legacy Markdown paths have small navigation links to preserve previously shared URLs. Python entry points are now under their respective folders; use the current commands from the repository root. The bundled runtime still receives a flat private helper directory for its native launcher, so installer users do not need to know the checkout structure.

## Which Python entry point?

| File | Responsibility |
| --- | --- |
| [scripts/package_plugin.py](../../scripts/package_plugin.py) | Verify upstream Feather Wand/JMeter, compile Java overlays, produce new JAR and checksum |
| [scripts/run_standalone.py](../../scripts/run_standalone.py) | Start isolated standalone mode (POSIX owner-only token lifecycle) |
| [scripts/compatibility.py](../../scripts/compatibility.py) | Read-only authenticated version, identity and tool checks |
| [scripts/distributed_lab.py](../../scripts/distributed_lab.py) | Native local TLS RMI helper and developer lab |
| [scripts/worker_inventory.py](../../scripts/worker_inventory.py) | Build worker runtime/data inventory |
| [installer/build_installer.py](../../installer/build_installer.py) | Pin/download dependencies, build native DMG or EXE |
| [tests/labs/](../../tests/labs/) | Real local native JMeter test workflows, separate from user setup |
| [examples/](../../examples/) | Demo material, not required to run MCP |

## Developer quick test

From the Git repository root, with Python 3.12+, run:

```sh
python3 -m unittest discover -s tests/unit -p 'test_*.py'
python3 -m compileall -q scripts tests/labs tests/unit examples installer
```

Follow [source build](../setup/SOURCE_INSTALL.md) to produce a pinned JAR. Then run the integration labs with a clean local JMeter copy, the new JAR and Java 21:

```sh
python3 tests/labs/package_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar "$PLUGIN_JAR" --java "$JAVA_HOME/bin/java"
python3 tests/labs/gui_authoring_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar "$PLUGIN_JAR" --java-home "$JAVA_HOME"
```

The labs create their own temporary synthetic fixtures, local endpoints and processes. Do not point them at production test targets. More validation examples are in [qualification](QUALIFICATION.md). The installer build requires the target OS, JDK 21 and on Windows WiX 3. A matching version number alone does not prove compatibility with all JMeter releases.
