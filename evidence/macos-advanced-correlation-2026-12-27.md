# v0.11 advanced correlation qualification

Apple Silicon macOS, Corretto 21, stock Apache JMeter 5.6.3, pinned Feather Wand 4.1.1. Experimental locally built artifact SHA-256: `e118b600ec9f2b863327c2fe61f1eb0bf0749825ddda5c8685fa12db1aa15879`.

- Three actual independent localhost HTTP journeys produced fresh session cookie, flow header, HTML hidden CSRF input, JSON request token and form ID. Exact differential comparison returned nine links and four native mechanisms; unused response nonce did not appear, raw dynamic values were not disclosed.
- The generated native JMX had two named parent Transaction Controllers, four HTTP samplers, native response assertions, two explicit JSON business assertions, one empty Cookie Manager, one Boundary Extractor, one response-header Regex Extractor and two JSON Extractors. No captured dynamic token was copied into the plan.
- Fresh direct native JMeter CLI replay passed both named transactions and all four real endpoint checks with a single new session. Another actual managed native run passed 2 parent and 4 HTTP results and business success. Form and nested JSON token strings included plus, slash and equals characters.
- Deliberately uncorrelated negative control failed parent/business assertions despite final HTTP 200. Incomplete/overlapping transaction ranges were rejected without draft creation. Duplicate-header ambiguity and cross-origin producer-consumer links were excluded.
- Final regression: two archive unit tests passed; 54 actual MCP tools discovered; older JSON-to-query native and managed replay, native reporting/JTL/SLA/pacing/error checks, active thread metrics, two actual isolated Chrome recording sessions and reconnect, native GUI revision-checked rename/save/restart passed.
- This lab does not qualify complex arbitrary HTML, dynamic paths, bearer/auth header imports, cross-origin redirects, mixed query/body, arbitrary JSON types, independent distributed hosts or live Dynatrace tenant. Captures are synthetic and local. No raw HAR, token, JTL, production data or executable binary was committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
