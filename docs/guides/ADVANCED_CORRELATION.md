# v0.11 advanced differential correlation and named transactions

**When to use this:** a login, checkout or form submission works in the browser but a recorded script fails on its second run because a session token changed. Correlation extracts a fresh value from an earlier response and passes it to the later request.

**What you need:** two or three independent captures of the same ordered user journey in your configured local workspace. If recording through the browser adapter, separately configure Node.js, Playwright and its browser path in desktop settings or the source launcher. Review the [setup guide](../setup/DESKTOP_INSTALLERS.md) first. Use a test account and avoid real sensitive HAR data.

**What you get:** a candidate list without recorded values, then a reviewed native JMX draft with extractors. A third fresh replay with business assertions is what confirms correctness; a candidate is not proof.

Use the existing MCP tools. No new always-running recorder or external service is required. This remains local, review-first, and the output is native JMeter JMX.

## Capture and analyze

Capture two or three genuinely independent sessions of the same ordered flow, then call `analyze_multi_session_correlation` with scoped HAR paths. It aligns exact method/origin/path across sessions, only considers exact same-origin token-shaped string values that change in every session and propagate identically to a later request, and excludes unused changing values. Dynamic candidate metadata identifies producer and consumer request indexes and fields, never recorded values.

| Producer | Native action |
|---|---|
| Simple JSON string field | JSON Extractor |
| Unique custom response header | Response-header Regular Expression Extractor |
| Unique literal hidden input with `name="key" value="…"` | Boundary Extractor |
| Same-name response/request cookie | Empty native HTTP Cookie Manager, clear per iteration |

Exact consumers: query parameters, URL-encoded form fields, simple nested JSON string fields, and restricted custom application headers. Cookies use JMeter's cookie handling rather than emitting captured Cookie headers. Form and JSON payloads require explicit `include_payloads: true`. Static Authorization/cookie header values are not copied. Repeated use of one producer shares a native extractor variable. A duplicate header or multiple candidate producers for the same consumer is ambiguous, not a guessed correlation.

## Generate named JMX

Call `convert_har_to_jmx` with the first conversion HAR, optional differential HARs, new output path, and explicit array of inclusive original HAR request index ranges:

```json
{
  "har_file": "journey-a.har",
  "har_files": ["journey-a.har", "journey-b.har", "journey-c.har"],
  "include_payloads": true,
  "output_jmx": "journey-reviewed.jmx",
  "transaction_ranges": [
    {"name": "TXN_01_Bootstrap", "start_request": 1, "end_request": 2},
    {"name": "TXN_02_Submit", "start_request": 3, "end_request": 4}
  ],
  "business_assertions": [
    {"request_index": 4, "json_path": "$.ok", "expected": "true"}
  ]
}
```

Explicit ranges must cover all imported requests in order without overlap or gaps. The legacy single `transaction_name` continues to work. Every controller enables **Generate parent sample**. Each HTTP sampler contains a recorded-status assertion and any supplied business assertion plus the relevant extractors as sibling native children. A native empty Cookie Manager is a Thread Group config element when same-name cookie evidence is present. Post-processors execute before assertions regardless of display order.

No playback is automatic; examine resulting requests, parameters, transaction grouping and business assertions, then run a fresh authorized session. The bounded managed profile permits the exact generated header and hidden-input extractor patterns, simple correlation-variable headers and an empty per-iteration cookie manager only on the operator-authorized local origin.

## Qualification and limits

The lab captures three actual independent synthetic HTTP sessions. Nine exact links across four mechanism types were identified. Two named parent controllers, four samplers, one native Cookie Manager, one boundary extractor, one header regex and two JSON extractors were generated without copying the observed dynamic values. A fresh direct CLI run and another managed native run each passed all four endpoint checks and both transactions. Negative uncorrelated replay failed its business assertion even though the final HTTP response was 200. Gap/overlap, duplicate header ambiguity and cross-origin propagation were checked. Form and JSON values contained URL-sensitive characters.

Exact propagation is candidate evidence, not a proof every changing field is required. Cookie policy/path/domain behavior must still be verified in replay. Complex HTML markup/attributes, numeric JSON type changes, bearer/auth headers, path interpolation, redirects, multipart/xml/raw bodies, mixed query-and-body and cross-origin automatic replacements remain unsupported in this profile. Simple replacement strings must retain their expected token shape; an absent extractor uses a clear failure sentinel and requires replay validation. This is not a general automation for unreviewed production traffic or arbitrary protected payloads. No HAR, extracted value, or test credential should be committed.

Reproduction: `tests/labs/advanced_correlation_lab.py --help`. See [native qualification](../../evidence/macos-advanced-correlation-2026-12-27.md).

### Recording

Use start_browser_recording with approved start URL, scoped new HAR file and duration; get_recording_status; stop_browser_recording with exact recording ID. No system-wide proxy or CA changes. Record a second clean session for correlation. Native wildcard JMeter proxy capture remains unqualified.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
