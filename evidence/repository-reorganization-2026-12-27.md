# Repository reorganization regression — 2026-12-27

Apple Silicon macOS, JMeter 5.6.3, Corretto Java 21 and Feather Wand 4.1.1.

- Rebuilt the overlay from relocated `scripts/package_plugin.py`. The result and prior qualified GUI-authoring artifact had the same SHA-256: `18a6c612a9b9b1f1d8dcc027b5e4fb9620e81745e92efc819bc0cf50e4ca46c9`. No Java overlay code changed during repository relocation.
- Seven Python unit tests passed (package archive integrity and installer checksum controls). All moved Python scripts compiled; primary CLI help commands worked.
- Relocated packaged standalone: authenticated tools, owner-only token, approved correlation converted stale literal failure (1/2) to fresh pass (2/2), owned parent EOF stopped daemon and removed token.
- Relocated native GUI authoring lab: atomic snapshot and concurrent stale rejection, two parent transactions/two HTTP requests, save/reopen, four native result rows passed; deliberate HTTP 200 stale-token business assertion failed.
- New Mac app image built with moved source and private helper copy layout, launched using bundled Java and authenticated exact 60-tool manifest.
- Relocated API definition lab: OpenAPI YAML preview, native OpenAPI and Postman fresh replay passed, CSV credentials redacted, expected HTTP 404 and URL-encoded form accepted, stale source/path/missing declared status rejected.
- Relocated managed distributed lab: 7 records split 4/3 with private, quoted and Unicode rows, runtime and data inventory validated, 2 TLS workers / 2 aggregate users / 16 parent transaction rows / 32 HTTP rows with live reconciliation. Business failures separately recognized; cancellation stopped worker traffic.

All data and requests came from disposable synthetic localhost fixtures. No user's installed app, test plan, real customer system or tenant was modified. Windows actual setup/uninstall qualification is independently recorded in [lifecycle evidence](https://github.com/bharathbk07/jmeter-mcp/blob/8380215/evidence/windows-installer-lifecycle-2026-12-27.md), from the pre-reorganization native installer build.
