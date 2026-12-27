# Desktop installers — experimental 0.14.0

The desktop package bundles the pinned Apache JMeter 5.6.3, the 0.14.0 MCP overlay and a Java 21 runtime. The original native JMeter GUI opens directly and its authenticated loopback MCP starts in the same process. No Java installation, Gradle, compiler, separate MCP daemon, global PATH change, admin rights, or manual plugin setup required for the core workflow.

[Installer builds (GitHub Actions)](https://github.com/bharathbk07/jmeter-mcp/actions/workflows/desktop-installers.yml) · [Full qualification](../project/QUALIFICATION.md)

## Simplified installer 1.14.2

The latest source adds a bundled, console-capable **JMeter MCP Bridge** executable. [Configure using one command](ONE_COMMAND_MCP.md) once; it opens or attaches to the desktop automatically. Local macOS qualification passed; native hosted installer and Windows bridge results must be checked on the exact build. The older 1.14.1 packages below remain historical and use manual HTTP setup.

## Download the correct package

**Verified 2026-12-27 build (installer metadata 1.14.1, bridge 0.14.0) — [native CI results](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136).**

| Computer | Download | Verified |
| --- | --- | --- |
| Mac with Apple M-series chip | [Mac ARM64 DMG](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982806267) | Native authenticated 60-tool app-image smoke and digest; earlier locally installed DMG test passed |
| Intel/AMD 64-bit Windows | [Windows x64 EXE](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982838384) | Actual EXE setup, normal default GUI with 60 tools, uninstall preserving synthetic workspace and digest |
| Intel Mac, Windows ARM64, other platforms | No qualified desktop package yet | Use a reviewed compatible source setup where supported; do not assume platform compatibility |

Sign into GitHub to download the ZIP containing the installer and adjacent SHA-256 file. The linked Actions artifacts expire **January 10, 2027**. These are not permanent signed release downloads. The Windows tests ran on a disposable native GitHub-hosted Windows 2025 runner, not an independent customer PC. [Actual lifecycle evidence](../../evidence/windows-installer-lifecycle-2026-12-27.md).

**Important for earlier Windows downloads:** older EXE candidates could overlap program and data paths. Do not install those earlier files. The verified corrected EXE installs binaries under `%LOCALAPPDATA%\JMeter MCP Program` and keeps mutable data separately under `%LOCALAPPDATA%\JMeter MCP`. If you previously installed an older build, back up your workspace/settings before uninstalling or upgrading. Do not manually delete your data directory.

## Install and launch

- **macOS Apple Silicon:** download the macOS ARM64 artifact, unzip, open the DMG and drag JMeter MCP.app into Applications (or your own Applications folder). Double click the app.
- **Windows x64:** download the verified Windows x64 artifact, unzip, and run its per-user setup EXE. The program location is fixed and separate from user data. Start JMeter MCP from the Start menu or Desktop shortcut.
- The installers are experimental and **not Developer ID notarized or Authenticode signed**. Verify the supplied SHA-256, inspect the workflow and source, and follow your OS and organization security policy. Do not disable Gatekeeper, SmartScreen or other security controls. If the OS blocks the package, use a signed/notarized distribution or the existing source-based setup rather than disabling safeguards.
- A GitHub Actions artifact requires sign-in and is time-limited; check the native smoke step before installing. An artifact from a failed native smoke is a build candidate only, not a qualified release.

## Verify the download

Extract the downloaded ZIP first, keeping the installer and its `.sha256` file together. In a terminal opened in that folder:

**macOS Terminal**

```sh
shasum -a 256 -c JMeter-MCP-0.14.0-macos-arm64.dmg.sha256
```

**Windows PowerShell**

```powershell
$file = "JMeter-MCP-0.14.0-windows-x64.exe"
$expected = ((Get-Content "$file.sha256" -Raw).Trim() -split '\s+')[0]
$actual = (Get-FileHash $file -Algorithm SHA256).Hash
if ($actual -ine $expected) { throw "Installer checksum mismatch" }
"SHA-256 OK"
```

Source checkout alternative (Python 3.12+): `python installer/verify_package.py <installer-file>`. The verifier checks the exact platform filename and adjacent checksum and rejects modified files. Neither checksum method establishes publisher identity; the packages remain unsigned.

The qualified installer version metadata is 1.14.1 (earlier builds were 1.14.0) to satisfy platform package version rules; the actual MCP bridge remains 0.14.0. Previous personal JMeter installations and old project folders are not modified.

## Connect

For installer 1.14.2+, use the [one-command bridge](ONE_COMMAND_MCP.md). For older builds, use manual HTTP.

For a beginner-friendly client configuration and troubleshooting walkthrough, see [MCP client connection](CLIENT_CONNECTION.md).

After starting JMeter, open the per-user data folder and read connection.txt. It contains the URL and token file **path**, never the token value. No external AI API or tenant is contacted automatically.

| Platform | Default data path |
| --- | --- |
| macOS | ~/Library/Application Support/JMeter MCP |
| Windows | %LOCALAPPDATA%\JMeter MCP |

Default endpoint: http://127.0.0.1:7414/mcp. The token is created in private-home/.jmeter-ai/mcp-token; configure your MCP client's local bearer auth from that file. Use get_runtime_info to confirm embedded-gui, 0.14.0, JMeter 5.6.3, Java 21 and 60 tools. If another process already owns 7414, the launcher refuses instead of stopping it. Change port in settings.properties and restart. Logs and workspace are in the same per-user directory. Closing JMeter ends the local endpoint. The corrected Windows installation has separate program and data paths; its actual lifecycle test verified that a synthetic workspace and settings survive uninstall. Do not remove your data unless you intend to delete it.

### Troubleshooting

- **Connection refused:** launch JMeter MCP and wait for the GUI. Confirm the selected URL in connection.txt; if port 7414 is occupied, choose an unused port in settings.properties and restart.
- **Unauthorized:** configure the exact bearer token from the local file through your MCP client's private credential mechanism. Never paste it into chat, source code, public issues or screenshots.
- **Wrong GUI or tool count:** inspect `get_runtime_info` (embedded-gui, bridge 0.14.0, JMeter 5.6.3, Java 21 and 60 tools). Do not send edits to an unrelated standalone or legacy installation.
- **Installer blocked:** follow operating-system and organization security policy; use the reviewed source route or a future signed distribution. Do not disable security checks.
- **Missing optional adapter:** the core GUI/MCP does not require Node.js, Python, Playwright or Dynatrace credentials. Configure only adapters you need (below).

## Optional adapters

The package exposes the same 60 tools; qualification differs across platforms. Core native plan editing, API/HAR draft, local managed profile, report/JTL and workload tools need only bundled Java. Managed runs additionally require an exact authorized loopback HTTP origin in settings.properties (run.origin=http://127.0.0.1:PORT). This is deliberately off until configured.

Browser recording optionally requires Node.js, Playwright and a compatible browser, configured with absolute paths browser.node, browser.playwright and browser.executable (on Windows, use forward slashes or escaped backslashes in Java properties). Local RMI worker automation on macOS requires an existing Python 3.12+ interpreter path distributed.python. The helper scripts and clean stock worker engine are bundled. Windows local worker automation is not yet qualified and the launcher intentionally refuses configuring its POSIX-specific worker helper. Live Dynatrace still requires separately scoped credentials and source-based adapter configuration; no automatic live connections. See [browser/HAR](../guides/ADVANCED_CORRELATION.md), [distributed](../guides/DISTRIBUTED_AND_DYNATRACE.md) and [managed execution](../guides/MANAGED_EXECUTION.md).

## Reproduce a native installer

The source checkout is still source-only. Use Java 21, Python 3.12+, and a matching host OS (Windows WiX 3 installed). The build fetches pinned Apache archive and Feather Wand release, verifies exact SHA-512/SHA-256, builds the overlay, retains dependency license notices and packages a local Java runtime with jpackage:

```sh
python3 installer/build_installer.py --output dist/desktop
```

Windows PowerShell: python installer/build_installer.py --output dist/desktop. Use a new output path per build. Use --image-only to verify without package generation, then --package-existing-image to create a package from the image. The bundled launcher does not download anything at runtime. See [Oracle jpackage docs](https://docs.oracle.com/en/java/javase/21/jpackage/packaging-overview.html).

The GitHub workflow builds on native Windows and macOS, checks the authenticated **app-image** GUI launch using a temporary workspace with spaces, then verifies the installer SHA-256 and uploads platform-specific packages with checksums only when all checks pass. The native smoke compares the full runtime tool-name set with the documented 60-tool manifest. A successful image launch does not prove OS installer/uninstaller behavior. The [macOS installed DMG launch](../../evidence/macos-desktop-installer-2026-12-27.md) was separately verified on Apple Silicon. The updated Windows job must additionally pass actual EXE installation, normal GUI launch with default local data, and uninstall with workspace retention before upload. The test is restricted to disposable GitHub-hosted Windows runners and follows [OpenJDK 21’s EXE test commands](https://github.com/openjdk/jdk21u/blob/master/test/jdk/tools/jpackage/helpers/jdk/jpackage/test/WindowsHelper.java#L134-L154). Trusted signing remains a separate release gate. The macOS DMG is built directly from the native app image using hdiutil, rather than Finder automation.
