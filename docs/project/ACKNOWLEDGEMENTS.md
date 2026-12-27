# Acknowledgements and references

- [Feather Wand / JMeter AI v4.1.1](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), NaveenKumar Namachivayam, MIT. Pinned overlay reuses native tools, GUI and daemon MCP integration, and OpenAPI parser. Original [LICENSE](../../LICENSE) retained.
- [Apache JMeter](https://jmeter.apache.org/), Apache Software Foundation, Apache-2.0: native JMX, engine, GUI, CSV, assertions, extractors, TLS RMI and HTML reports.
- [Playwright](https://playwright.dev/): isolated browser HAR recording.
- [OpenAPI 3.0.3](https://spec.openapis.org/oas/v3.0.3) and [Postman collection schema v2.1](https://schema.postman.com/collection/v2.1.0): source-format references.
- [W3C Trace Context](https://www.w3.org/TR/trace-context/) and [Dynatrace Grail execute API](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-execute-post): exact trace linkage and bounded query contract.

This is an independent experiment, not an official release of these projects. The Git source repository does not contain third-party binaries; the separately published single JAR includes the pinned Feather Wand-derived overlay and original notices. JMeter and Java are not bundled. Comply with dependency license terms when redistributing. [How Feather Wand relates to this project](FEATHER_WAND.md).
