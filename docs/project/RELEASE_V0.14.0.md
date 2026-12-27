# JMeter MCP v0.14.0 — native plugin preview

**Superseded:** v0.14.0 inverted the native cancellation flag, so protected actions such as open_plan returned declined before displaying approval. Use [v0.14.1](RELEASE_V0.14.1.md) instead. Historical checksum and evidence below refer to v0.14.0.

**Release date:** 27 December 2026. Experimental prerelease, not an Apache or Feather Wand official release.

## Download
- [Single JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.0/jmeter-mcp-foundation-0.14.0-experimental.jar)
- [SHA-256 sidecar](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.14.0/jmeter-mcp-foundation-0.14.0-experimental.jar.sha256)
- [Install and verify](../setup/JAR_PLUGIN.md) · [Connect the AI client](../setup/CLIENT_CONNECTION.md)

SHA-256: `b947bccd24f70a346b5bd3fef2961cdda272415b8bc01ffd73950c94b26eb73b`. This exact 86,876,827-byte JAR was built on Apple Silicon. Requires Apache JMeter 5.6.3 and Java 21; no installer, copied bearer token, or second server. The original upstream Feather Wand plugin **must not** be installed beside this JAR.

## What changed
- Native compact MCP toolbar power icon, Start/Stop. Green check follows actual listener, protocol ping, tool schema and unpaired-session checks. Hover reports actual tool count and URL.
- Local Streamable HTTP with explicit native pairing, temporary session IDs, loopback-only connection, revocation when stopped; protected edits and runs still require approval. MCP is off by default.
- 60 MCP tools: native test plans, multi-group/reusable transactions, API/HAR drafts, differential correlation, parameterization, assertions, listeners, managed execution, JTL/HTML analysis, SLA and workload, local TLS worker checks, and optional trace-linked Dynatrace adapter.
- Retired installer source and instructions. Current docs are organized into setup, guides, reference, project and evidence.
- [Marketplace submission preparation](../../marketplace/README.md) remains separate. The existing Feather Wand marketplace entry shares classes with this overlay. Do not install together.

## Verification
- [Apple Silicon native toolbar and lifecycle](../../evidence/macos-native-jar-controls-2026-12-27.md): real stock GUI default-off, start, count, denied/approved connection, guarded native edit, clean stop/restart and old session revocation.
- Real MCP client connected read-only to the exact installed JAR: Java 21, JMeter 5.6.3, `embedded-gui`, `guiManualLocalSessionMode=true`, 60 tools. No plan edited or test run for this check.
- [Linux JAR CI passed](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52147338660) on source commit 006797c: pinned build, unit tests, standalone package and native Xvfb GUI lifecycle.
- [Broader native feature evidence](QUALIFICATION.md). Tests use synthetic localhost fixtures, not production-capacity evidence.

Windows JAR GUI installation, independent remote workers, actual Dynatrace tenant, and marketplace coexistence remain unqualified. Optional browser/distributed/Dynatrace adapters need their own explicit configuration. The release JAR is unsigned; checksums are integrity checks, not publisher attestation. Keep raw plans and data private.
