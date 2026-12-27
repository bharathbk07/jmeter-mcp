# Desktop installer app-image qualification — 2026-12-27

The experimental 0.14.0 overlay is unchanged (Apache JMeter 5.6.3, Corretto JDK 21.0.13.1, Apple Silicon). Native jpackage app-image bundled JMeter and Java, and opened the authentic JMeter GUI from a temporary data path containing spaces. Authenticated get_runtime_info / tools/list returned bridge 0.14.0, JMeter 5.6.3, Java feature 21, ownerMode embedded-gui and 60 tools including API preview/conversion. Only the owned launcher/process group was stopped. No existing JMeter installation was changed. Installer package numbering 1.14.0 is separate from the bridge version because CFBundleVersion requires a positive first component.

The Windows build uses a native GitHub-hosted Windows runner; track its actual result in [Desktop installer workflow](https://github.com/bharathbk07/jmeter-mcp/actions/workflows/desktop-installers.yml). Windows installation/uninstallation, independent worker automation and signing are distinct gates. No production application or tenant was contacted.

## Actual DMG and installed launch

Clean build created native ARM64 app image and compressed DMG without Finder automation. Disk-image checksum verified by the OS, mounted read-only with a drag-to-Applications link; copied app launched from the user Applications directory. A new isolated test data directory containing spaces authenticated to the embedded GUI: bridge 0.14.0, native JMeter 5.6.3, Java 21, 60 tools. Only the owned test process stopped. The package has no cached fixture bytecode. Local artifact: JMeter-MCP-0.14.0-macos-arm64.dmg (SHA-256 a299cd8213947944c7feed3840ead4820ecabb02f1ac5673d2080988dc852da2). Unsigned/not notarized; no security controls disabled. Existing installations unchanged.
