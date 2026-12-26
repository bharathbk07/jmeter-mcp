# Changelog

## 0.1.0 — development checkpoint (2026-12-26)

- Pinned and empirically evaluated Feather Wand 4.1.1 with Apache JMeter 5.6.3 / Java 21.
- Added a read-only `get_runtime_info` tool with explicit owner mode, bridge version, per-instance ID, actual JMeter and Java versions, platform, and capabilities.
- Added a loopback-only compatibility client and negative compatibility controls.
- Verified 25 tools, authenticated actual MCP requests, native JMX thread-count edit and save, and successful/failing synthetic business workflows.
- Documented GUI, recording, approval, inventory, report generation and distributed execution limitations. No production release or separate GUI validation yet.
