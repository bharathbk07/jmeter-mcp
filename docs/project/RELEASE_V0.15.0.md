# JMeter MCP v0.15.0 — independent native plugin

Experimental release. Requires Apache JMeter 5.6.3 and Java 21. The single GUI plugin JAR is separate from Feather Wand's marketplace identity. Remove previous v0.14.x MCP overlay JARs before installing; original Feather Wand 4.1.1 can coexist in the verified setup.

- [Download JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.15.0/jmeter-mcp-0.15.0.jar)
- [Checksum](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.15.0/jmeter-mcp-0.15.0.jar.sha256)
- SHA-256: `e416b0b6d281448c5492f043f7b14546cc13a54d5ae66faeadf07807b7c1e800` (78,944,788 bytes)
- [Installation](../../marketplace/INSTALL.md) · [Client configuration](../setup/CLIENT_CONNECTION.md) · [Marketplace status](../../marketplace/README.md)

## What's new

- Unique JMeter service provider and catalogue marker with zero globally shared class entries; nested MIT-licensed Feather Wand-derived backend remains isolated in a dedicated loader and its digest is checked before initialization.
- One GUI plugin JAR, native manual Start/Stop, green readiness icon, 60 tools, local Streamable HTTP session pairing, and native action approval. No installer, automatic model chat or pasted token.
- Both plugins recognised by the official Plugins Manager 2.0 in a test catalogue. Install, update and uninstall preserved the existing original plugin, native extension bytes and a synthetic plan.
- Compatibility guard leaves JMeter usable if the supported Java/JMeter versions are not present. Existing native correlation, execution and results tool contracts retained; optional helpers still require explicit local configuration.
- Antigravity setup documented; read-only inspections do not ask for protected-action approval. Plan replacement and tests retain native control.

## Evidence

- [Apple Silicon fixture and official manager lifecycle](../../evidence/macos-marketplace-isolation-2026-12-27.md).
- [macOS candidate job](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52150716595/job/161260757413) and [Linux candidate job](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52150813844/job/161261068095) passed with the exact release digest.
- [Windows source qualification](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52150813844/job/161261068542) passed. The [exact portable JAR Windows verification](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52151335645) passed manager install/update/uninstall, and both standalone-stock and co-installed native GUI lifecycles, with the same SHA-256 as the release.

[Official Plugins Manager catalogue PR #949](https://github.com/undera/jmeter-plugins/pull/949) was closed unmerged on 2026-12-28. The catalogue maintainer recommended upstream contributions rather than a separate repackaged build. The GitHub release remains independently downloadable; no catalogue listing is claimed. No real customer JMX, live Dynatrace tenant or independent remote load generators were involved. See [qualification limits](QUALIFICATION.md). Unsigned JAR; checksum checks integrity only.
