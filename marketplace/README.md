# Publishing JMeter MCP to JMeter Plugins Manager

**Status: submission preparation, not yet listed.** The current single-JAR experimental build is qualified on a disposable stock JMeter 5.6.3/Java 21 GUI. It is an overlay of MIT-licensed Feather Wand, not an independently installable marketplace plugin yet.

## Official procedure

- [Marketplace submission guide](https://jmeter-plugins.org/wiki/SubmitYourPlugin/)
- [Descriptor format](https://jmeter-plugins.org/wiki/PluginRepositoryDescriptorFormat/)
- [Community catalogue](https://github.com/undera/jmeter-plugins/blob/master/site/dat/repo/various.json)

The project stays in our own GitHub repository. A new descriptor goes in the existing community catalogue array. Each version must link to a permanent public GitHub release asset or Maven Central, and the version must match the JAR filename. Format via the upstream repository's `python3 format_repo.py` and submit a pull request for maintainer review. The marketplace maintainers decide acceptance; GitHub Actions artifacts are not permanent release downloads.

## Technical blocker discovered

The official catalogue already lists `feather-wand-jmeter-ai-agent`, detected by `org.qainsights.jmeter.ai.gui.AI`. Our current JAR contains that marker, its menu classes, and 4,077 shared Feather Wand application class entries with the pinned upstream JAR. In total 43,222 bytecode entries overlap (including dependencies). Plugin Manager may misidentify it as Feather Wand; installing both can produce classloader conflicts, duplicate menus or wrong runtime implementations. Do not publish this overlay as a separately installable plugin.

The catalogue also lists an MCP **sampler** for testing MCP services. Our distinct value is an external assistant controlling JMeter's own native test plan and execution, not generating load against an MCP target. Preserve that distinction and MIT upstream attribution.

## Release gates

1. Extract or reimplement the MCP-native authoring/runtime components under the independent namespace `io.github.bharathbk07.jmetermcp`; no Feather Wand UI marker or service provider. Trim unused chat/model/pet and telemetry dependencies. Relocate third-party libraries where needed; avoid conflicts with JMeter's own dependencies. Preserve MIT and other library notices.
2. Keep the single JAR with a unique discovery marker (the independent native menu creator), an explicit manual Start/Stop icon, ready status and tool count, native pairing, revision checks, and all 60 existing tool contracts. The scope is local JMeter control, not a bundled AI model.
3. Run package/GUI/standalone regression, two-plugin coexistence in clean JMeter, both plugin load orders, ordinary test execution, and Plugin Manager install/update/uninstall (plans and settings preserved). Repeat on actual Windows and macOS or corresponding native CI; check Linux if supported. No automatic server start.
4. Verify artifact and release license/SBOM; publish a versioned JAR and checksum to our public GitHub Releases, using a filename like `jmeter-mcp-0.15.0.jar`. The draft descriptor is explicitly not live until that release exists.
5. Use the verified artifact in a temporary custom repository, test Plugins Manager discovery/install/uninstall, then append the approved descriptor to the upstream array, format, and submit the PR. Only after merge and live catalogue verification claim it is listed.

Run `python3 marketplace/check_isolation.py --candidate DIST_JAR --upstream FEATHER_WAND_JAR` to detect application namespace/marker conflicts before submission. This deliberately fails for the current overlay; passing is necessary but not sufficient for coexistence.
