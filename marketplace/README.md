# Publishing JMeter MCP to JMeter Plugins Manager

**Status: v0.15.0 candidate qualified on macOS, Linux and Windows; [Official catalogue PR #949](https://github.com/undera/jmeter-plugins/pull/949) closed unmerged on 2026-12-28. The maintainer declined a separate Feather Wand-derived build and recommended upstream contributions.** The v0.14.1 public JAR is a legacy overlay with shared global Feather Wand classes and must not be submitted as an independent plugin. The v0.15.0 candidate adds a unique native menu-service provider and checksum-verified private backend loader. Source remains in our separate repository and preserves the pinned MIT upstream notices.

**Separate GitHub release:** [v0.16.0 experimental](../docs/project/RELEASE_V0.16.0.md) adds 25 tools. PR #949 is closed and the v0.15.0 descriptor is historical, not a live catalogue entry. The new version is distributed independently through [public GitHub releases](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.16.0). [Direct JAR](https://github.com/bharathbk07/jmeter-mcp/releases/download/v0.16.0/jmeter-mcp-0.16.0.jar) and [manual installation](../README.md#quick-start-one-jar) remain available without catalogue approval.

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
- [x] macOS, Linux and Windows native qualification of the **same release digest** ([macOS](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52150716595/job/161260757413), [Linux](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52150813844/job/161261068095), [Windows exact asset](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52151335645)).
- [Release v0.15.0 and checksum](https://github.com/bharathbk07/jmeter-mcp/releases/tag/v0.15.0).
- [x] Official catalogue PR [#949](https://github.com/undera/jmeter-plugins/pull/949) opened.
- [ ] Maintainer acceptance and live catalogue verification.

`marketplace/check_isolation.py` inspects the outer marker and nested digest; the nested shared classes must remain private. The check is not a substitute for the real coexistence test.
