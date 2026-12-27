# v0.12 trace-linked investigation

**When to use this:** a request is slow or fails, and you want to determine which backend spans or logs actually belong to that request.

**What you need:** a local trace-linked JTL/evidence dataset or authorized normalized trace export, exact IDs, timestamps and healthy same-label comparison evidence. Use verified credentials only for an authorized Dynatrace tenant; tenant execution remains unqualified.

**What you get:** trace-linked observations, missing/unrelated evidence and matched comparisons. These are investigation clues, not guaranteed root-cause proof.

This workflow uses observed client and backend evidence. It does not claim to prove a root cause from response latency alone.

## 1. Establish trace linkage

For an authorized loopback managed test, preview the saved JMX and use `start_managed_run` with the exact digest, approved output and timeout, and `trace_context: true`. Default false. The isolated native child creates an independent random trace ID and parent/span ID per HTTP request, sends a sampled [W3C traceparent](https://www.w3.org/TR/trace-context/) header, and confirms the actual sent ID in the native sample's request-header metadata after execution. It records only trace ID, client span ID, label, start, duration, HTTP code, native success and optional transaction association in local `trace-links.json`. No saved JMX modification, raw response body, authorization header or full request headers are stored by this feature.

Sampling request is explicit and may influence backend observability overhead. It does not guarantee that the backend accepts or records the trace. Opt-in fixture tests are local-only. For independently recorded tests, use the external CSV JTL trace-ID column, with explicit start/end timestamp convention if different from the default start convention. Every trace ID must identify one exported HTTP sample; duplicated IDs are refused instead of guessing a link.

## 2. Fetch or supply backend evidence

Existing `analyze_dynatrace_evidence` and `query_dynatrace_trace_evidence` remain aggregate tools. For RCA, `preview_dynatrace_rca_query` creates a fixed bounded query for 1–20 exact 32-hex trace IDs in an explicit elapsed window of at most one hour, with scan, record, byte and polling limits. It does not contact a tenant. `export_dynatrace_rca_spans` requires explicit approval plus an operator-configured exact Dynatrace SaaS host and owner-only token file (see [PACKAGING](../setup/SOURCE_INSTALL.md)). It uses official [Grail execute](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-execute-post) and [poll](https://docs.dynatrace.com/latest/reference/storage/platform-storage-query-v1/query-poll-get); the export is normalized metadata only, no raw query responses or credentials. Mock contract and no-tenant refusal tested. A real authorized tenant has not been tested.

Alternatively supply local normalized JSON with `spans` array or an array directly. Each span:

```json
{
  "traceId": "86b11c85e1bc1dc039252a95fd009d16",
  "spanId": "1111111111111111",
  "parentSpanId": "2222222222222222",
  "service": "database",
  "startMs": 1798300800100,
  "durationMs": 320.5,
  "error": true
}
```

IDs are exact hex; parent can be empty. Timestamps epoch ms, durations ms. The optional object property `possiblyIncomplete: true` marks sampling, truncation or incomplete export.

## 3. Investigate

Call `investigate_trace_linked_results` with `trace_links_file` (or `jtl_file` plus optional `trace_id_column`), `span_file`, and a `slow_ms` threshold. Optional `clock_tolerance_ms` defaults 250 (0–5000). The tool identifies all failures, including HTTP 200 business failures, and slow samples; healthy observations are comparable only when the exact HTTP label matches. It reports:
- exact trace/sample linkage coverage, impacted IDs, missing impacted IDs, out-of-window spans, unrelated trace IDs, observed graph completeness and verified entry parent;
- per service and same-label cohort, affected/healthy trace counts, error-span counts, median observed exclusive-span time and delta where healthy evidence exists;
- observed exclusive span duration = span duration minus union of overlapping direct child intervals, not sum of child durations, CPU time or guaranteed critical path;
- optional normalized exact trace error log observations `{traceId,service,timeMs,severity}` and coincident resource windows `{service,metric,startMs,endMs,breached}`. Threshold breach is supplied by the operator, not inferred. No raw message or log body needed.

Results contain suggested bounded trace IDs and time window for a tenant query when possible. None is sent automatically. Unrelated traces and temporally invalid spans are not attributed to the sample. Duplicate/cyclic graphs are refused. Missing downstream spans may overestimate exclusive time; export flags, missing links or parents are disclosed. Coincident resource signals and error spans support investigation but do not establish causation.

## Actual local acceptance

An actual native traced JMeter test made 16 requests and linked each native result to the exact received traceparent plus business transaction. A separate opt-out run made 16 requests without trace headers. A synthetic backend used actual parallel timed database/cache operations (not a real database). Four HTTP-200 business assertions failed, three exact traces were joined and one deliberately removed trace reported missing. The slow database had larger observed exclusive time than healthy same-label requests; the overlapping cache/database intervals were not double-counted against the gateway parent. An unrelated trace and late span were excluded. External trace-ID JTL, duplicate ID rejection, sampled/incomplete export and actual MCP query preview were exercised. The approved export fails before network access if tenant configuration is absent. No actual Dynatrace tenant or production endpoint used.

Reproduce with `tests/labs/trace_investigation_lab.py --help` and Java mock contract in `tests/java`. See [native qualification](../../evidence/macos-trace-investigation-2026-12-27.md).

v0.14 retained the tools; offline trace evidence rechecked. Detailed native trace tests above are earlier acceptance evidence, not a live tenant test.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
