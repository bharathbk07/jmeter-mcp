# Native API authoring qualification — 2026-12-27

Apple Silicon macOS, Apache JMeter 5.6.3, JDK 21, pinned Feather Wand 4.1.1. Experimental v0.14 JAR SHA-256: `69e676c1e0f9c447a1708d7a5f9259cdc679f258a97296f38aed44fef077be46`.

- `api_definition_lab.py`: local OpenAPI YAML preview; native OpenAPI JSON and Postman JSON managed replay each passed two named parent transactions, exact 201/200 response assertions and JSON business assertions. Private synthetic CSV variables and a fresh extracted session token were consumed by the next request. Source host, saved credentials and Postman scripts were excluded.
- Intentional expected HTTP 404 and false business flag passed explicit negative assertion; native URL-encoded POST with CSV special characters passed. Stale digest, unsafe path and unsupported declared status refused without JMX output.
- Two archive unit tests and `engineering_lab.py` passed: 60 discovered tools, two-session differential, native HAR parent hierarchy, managed and fresh CLI playback, JTL/SLA/baseline/report/pacing and live threads.
- `gui_lab.py`: native normal startup, guarded rename, stale rejection, original disk unchanged until explicit save, owned process shutdown and fresh instance restart passed.

All playback targeted synthetic loopback fixtures. No real API credential or tenant contacted; independent remote worker and browser tests were not rerun in this checkpoint. No binary, private token, CSV, HAR or JTL committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
