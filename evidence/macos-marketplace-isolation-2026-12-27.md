# Marketplace candidate qualification — 27 December 2026

Candidate: `jmeter-mcp-0.15.0.jar`, exact SHA-256 `3de2b3805a09bdcd2e78cca99c4a924b5f8adcf5300d2d69a3326c0508411a87`; rebuilt byte-for-byte locally. Private backend SHA-256 `1e27f56e75c292d65bfc688f688db539bf2502bad3636360cc61a41626fbe364`.

- **Plugin identity:** outer archive exposes only our unique marker `io.github.bharathbk07.jmetermcp.gui.McpMenuCreator`, zero class entries overlapping Feather Wand. Its nested backend still contains 43,222 shared bytecode entries, deliberately private to a child-first loader, not exposed to the JMeter global startup scan. JMeter and SLF4J native interfaces are parent-loaded. The inner JAR is digest-verified before loading.
- **Real native macOS GUI, Java 21, JMeter 5.6.3:** separately tested prototype on stock JMeter; final candidate with original Feather Wand 4.1.1 installed. Original Feather Wand MCP Server menu visible and distinct; isolated backend class loader verified; actual MCP toolbar default off, readiness exposes 60 tools, local session allow/deny, rejected unpaired/foreign requests, native open-plan allow/deny, dirty guard, guarded edit, stop/restart and invalidation passed. No user plan was involved.
- **Official Plugins Manager 2.0 / cmdrunner 2.3:** actual command-line discovery recognised `bharathbk-jmeter-mcp` independently. Installed fixture-only predecessor 0.0.1, updated to 0.15.0, status showed both it and `feather-wand-jmeter-ai-agent=4.1.1` simultaneously, uninstalled only MCP. Every original extension's SHA-256 and the synthetic plan sentinel matched before and after. The test catalogue served files exclusively on loopback; this is not an official catalogue listing yet.
- No public load or tenant test. Further cross-platform native CI qualification is separate.

![Native JMeter with co-installed Feather Wand toolbar and green MCP icon](../docs/media/v0.14/native-marketplace-coexistence.png)
