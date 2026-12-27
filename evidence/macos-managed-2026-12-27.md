# v0.9 managed execution qualification

Apple Silicon macOS, Corretto 21, Apache JMeter 5.6.3, pinned Feather Wand 4.1.1. Final experimental JAR SHA-256: `8c50bcdb121f6d9cfbb416a9cf2499e68626a8e9f34bf79a8115b1ef6ae6f592`.

- Actual MCP discovery: 48 tools. Managed saved-plan preview, external approval, denied start (no directory or traffic), stale digest refusal, disallowed target and JMeter function refusal.
- Native JMeter child ran the approved saved plan with 8 parent transactions and 16 HTTP requests. Counts were observed while a native thread was active. Distinct sample populations, request/transaction rates, p95 at least 250 ms for the synthetic 300 ms endpoint and no double counting were verified.
- Deliberate HTTP failure: 8/16 failed HTTP requests and 8/8 failed parent transactions. Run completion did not imply business success.
- Exact run ID verified; wrong ID rejected; reconnect retained identity; graceful stop cancelled native run. A 50-loop plan with a five-second execution budget stopped before its maximum 100 requests and reported timed_out. Original approved JMX digest unchanged.
- Native generated two-request HAR script with sibling response assertions, JSON extractor, explicit JSON business assertion and parent controller was accepted by the managed profile, executed through MCP with fresh session token, and yielded two successful HTTP results and one successful parent result. Fresh native CLI round trip independently passed.
- Native JTL, HTML report, SLA, pacing, baseline/error evidence, active native thread metrics and packaged standalone approval/correlation regression passed.
- Previous v0.8 distributed and Dynatrace qualification remains separate. Independent remote worker setup, arbitrary distributed JMX, actual Dynatrace tenant, wider managed profile, and causal RCA remain unqualified.

All tests used synthetic local endpoints. No real production plan, credentials, private JTL or executable binary was committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
