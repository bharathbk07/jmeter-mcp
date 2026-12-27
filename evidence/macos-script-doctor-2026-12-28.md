# Script Doctor stage 1 — 28 December 2026

Experimental v0.16.0 development checkpoint (not yet a public release).
Native JMeter 5.6.3 / Corretto 21 / Apple Silicon. Backend JAR SHA-256 `a0978774d9b3aaca4ee2ecf139a5780a682f91d7b5d4bc92406d8745f6105e21`; independent GUI JAR SHA-256 `3133dfb265de0225f8bde96c555263edadba7e2d630a9a5b24659f1279319ba2`.

- Real packaged standalone MCP exposed 66 tools. Static validation detected disabled parent sampling and unresolved variable candidate without leaking its name. Three-op reviewed patch enabled parent sample, changed threads and renamed a request; preview did not write and apply used exact source/output digest. Native JMeter CLI hit local synthetic endpoint exactly twice; all observed JTL rows passed.
- Stale source/preview, unsupported script operation, existing output, directory traversal and DTD/external entity input rejected. Original source unchanged; checkpoint and restored JMX byte-identical. Inspection executed no samplers.
- Actual independent native GUI with original Feather Wand co-installed retained its original menu, manual MCP ready 66 tools, native session pairing allow/deny, actual open-plan approval/dirty guard, atomic revision-aware edit, stop/restart and revocation all passed.
- [Live 66-tool schema](../docs/tools-v0.16-development.json). No real customer JMX, prod target or optional remote adapters used. User's stable installed v0.14.1 and marketplace v0.15.0 were not changed.

![Native GUI fixture with new 66-tool registry](../docs/media/v0.14/native-script-doctor-66.png)
