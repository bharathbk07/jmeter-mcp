# Publishing JMeter MCP to JMeter Plugins Manager

**Status: candidate built and local qualification passed; not yet listed.** The v0.14.1 public JAR is a legacy overlay with shared global Feather Wand classes and must not be submitted as an independent plugin. The v0.15.0 candidate adds a unique native menu-service provider and checksum-verified private backend loader. Source remains in our separate repository and preserves the pinned MIT upstream notices.

## Official procedure

- [Marketplace submission guide](https://jmeter-plugins.org/wiki/SubmitYourPlugin/)
- [Descriptor format](https://jmeter-plugins.org/wiki/PluginRepositoryDescriptorFormat/)
- [Community catalogue](https://github.com/undera/jmeter-plugins/blob/master/site/dat/repo/various.json)

Publish a permanent GitHub Release JAR whose version matches the descriptor, then add a single entry to the existing `site/dat/repo/various.json` array. Run the upstream formatter and open a catalogue PR. Only maintainers can approve and merge it.

## Independent packaging

The original catalogue entry is `feather-wand-jmeter-ai-agent`, identified by `org.qainsights.jmeter.ai.gui.AI`. The old overlay shares that marker. Our candidate exposes only `io.github.bharathbk07.jmetermcp.gui.McpMenuCreator` and no shared top-level bytecode classes. A nested backend archive retains the original MIT-derived implementation and its notices, extracts to an owner-private temporary directory, verifies SHA-256, and is loaded in a dedicated child loader. Native JMeter classes remain shared through the parent boundary. The private backend does not change the upstream plugin's global telemetry/embedding preferences or auto-start its MCP server. The independent port property is `jmeter.mcp.server.port`; default 7397, choose a different port if using the original Feather Wand server at the same time. Do not allow two assistants to edit the same live plan concurrently.

No separate AI chat, cloud model credential, installer or pasted token is required. The one public plugin JAR targets JMeter 5.6.3 and Java 21. The existing direct JAR flow and standalone source-build helper remain distinct advanced workflows. The temporary nested backend is not another globally installed JMeter plugin.

[Installation and usage](INSTALL.md).

## Qualification

[Actual macOS evidence](../evidence/macos-marketplace-isolation-2026-12-27.md): native coexistence, two separate menus, 60 tools, approval dialog and local restart, and actual Plugins Manager 2.0 install/update/uninstall from a loopback catalogue with original plugin and plan preserved. The old upstream source is retained and acknowledged; our distinct purpose is external MCP control, guarded native authoring and broader managed data/execution and analysis tools, not an MCP load sampler or model chat.

- [x] Unique catalogue marker; zero globally overlapping classes and verified nested digest.
- [x] Native stock and coinstalled Mac GUI, actual approvals.
- [x] Actual manager 2.0 local catalogue discover/install/update/uninstall, both plugin identities recognised.
- [ ] macOS, Linux and Windows CI qualification of the candidate.
- [ ] Permanent versioned GitHub release and checksum.
- [ ] Official catalogue PR and maintainer approval.

`marketplace/check_isolation.py` inspects the outer marker and nested digest; the nested shared classes must remain private. The check is not a substitute for the real coexistence test.
