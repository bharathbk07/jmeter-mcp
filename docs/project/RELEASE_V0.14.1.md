# v0.14.1 — native approval hotfix

**Use this version instead of v0.14.0.** The previous manual MCP gate treated a running server as a cancelled request, so protected actions (including open_plan) returned declined before the approval UI appeared. The hotfix supplies the correct cancellation condition while maintaining explicit confirmation and dirty-plan protection.

- [Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.1/jmeter-mcp-foundation-0.14.1-experimental.jar)
- [Checksum](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.1/jmeter-mcp-foundation-0.14.1-experimental.jar.sha256)
- SHA-256: `f7c7dd5b805f26d767c79f7985b877ec7ed6c1babb8ec7683a6e8d03cad1ccbb`
- [Install/upgrade](../setup/JAR_PLUGIN.md) · [Connection guide](../setup/CLIENT_CONNECTION.md)
- [Native regression evidence](../../evidence/macos-native-approval-hotfix-2026-12-27.md)

Close JMeter before replacing v0.14.0 in lib/ext. Install exactly one JAR; do not install Feather Wand separately. Start MCP, reconnect your assistant, approve the local session, request open_plan with its current revision and click Allow in the native dialog. Save an unsaved plan before opening another file. Do not use force to bypass warnings.

60 tools, same JMeter 5.6.3 and Java 21 requirements. Native macOS Allow/Deny, dirty-plan protection, restart and standalone replay passed. This is an unsigned experimental prerelease. Linux hotfix CI, Windows native verification and marketplace coexistence pending; see [v0.14.0 feature history](RELEASE_V0.14.0.md).
