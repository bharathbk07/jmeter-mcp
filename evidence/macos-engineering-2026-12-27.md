# Final v0.7 native qualification — 2026-12-27

**Environment:** Apple Silicon macOS, Apache JMeter 5.6.3, Corretto 21, pinned Feather Wand 4.1.1. All tests use synthetic loopback HTTP fixtures and isolated JMeter/browser copies. No user plan or installation was modified.

Final experimental JAR SHA-256: `386f387404d9af28916f5016a35415ad8677bae317c618d106b31db7d8fc3f65`.

| Test | Observed result |
|---|---|
| Build and archive unit tests | 2/2 passed; compiled and packaged |
| Engineering lab | 39 actual MCP tools discovered. Two fresh sessions, one propagated ID candidate; unused nonce ignored. Native parent transaction + two samplers + assertion/extractor hierarchy and fresh native replay passed. |
| Live metrics | Observed active native thread during concurrent MCP execution, zero after completion. Selected completed JTL snapshot matched native rows. |
| Report and analysis | Native HTML report, p95 regression +600 ms, SLA failure and insufficient data, HTTP 200 business failure, 9 VU sizing passed. |
| Browser | Two actual Chrome sessions, MCP reconnect, wrong ID rejected, exact stop flushed owner-only HAR; differential match passed. |
| Standalone package | Authentication, 15 guarded mutations, stale literal 1/2, fresh correlated 2/2, EOF endpoint closure and token deletion. |
| Native GUI | Stable revision, rename, stale rejection, original JMX untouched until save, explicit native save, fresh identity after owned process restart. |
| Core regression | Positive 16/16; intended negative 3/5; edited native replay 8/8; HTML report 5 HTTP requests / 0 errors; guarded open/import and approval timeout/disconnect negative controls passed. |
| Correlation and CSV | Two independent 4/4 multi-user replays, stale scan/apply rejection, relative CSV relocated native replay 4/4, missing CSV negative control did not pass. |
| Distributed and Dynatrace | Manifest tests and offline synthetic trace evidence passed only. No RMI connection/worker run or live tenant API test. |

SLF4J binding warnings were observed; tests passed. No production load, real tenant, normal GUI menu Quit, native wildcard recorder, or all possible GUI mutations have been qualified. This is an experimental source checkpoint; the JAR is built locally and is not committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
