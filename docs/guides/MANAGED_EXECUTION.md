# v0.9 managed execution

**When to use this:** run a reviewed bounded local script without letting an AI silently increase load or execute an out-of-scope target.

**What you need:** a saved native JMX in the managed profile, an explicit operator-authorized localhost HTTP origin, and the proposed users/iterations and data. Set the exact origin in desktop settings or the standalone launcher.

**What you get:** an approved run ID, live counters, cancellation, native JTL and final reconciliation. Previewing does not run the test. A completed transport does not imply the business assertion passed.

Native JMeter still executes the approved plan. The managed MCP toolkit starts a dedicated child JVM on demand rather than creating a second always-running server. The GUI-owned test tree is not touched.

## Workflow

1. Configure the exact authorized loopback HTTP origin using `--run-allowed-origin` or the GUI JVM property `jmeter.mcp.run.allowed_origin`. The managed interface is disabled if the operator has not configured an origin.
2. `preview_managed_run` with a saved `plan_file` under the explicit workspace. It returns the SHA-256 digest, configured users, maximum HTTP and transaction counts and exact labels, and does not execute anything.
3. `start_managed_run` with the same plan file, exact `plan_sha256`, a new `output_dir` and `timeout_seconds` (5–120). The action requires explicit MCP approval. A stale digest is refused before creating a run. A private snapshot of the approved bytes is passed to a stock JMeter engine, not a rewritten plan.
4. `get_managed_run_status` with the returned `run_id`. Reconnect to the same MCP instance and poll the same ID. Active threads, separate HTTP and parent transaction counts, errors, p95, average latency and observed completion rates are returned. `http.rolling5sPerSecond` is recent RPS; `transactions.rolling5sPerSecond` is recent TPS. Both count observations from native sample results, not offered arrival rate. The listener includes child results from parent samples while avoiding duplicate references; child observations can be delayed until the parent completes.
5. `stop_managed_run` stops only the selected owned child. Native graceful stop is followed by a bounded escalation if necessary; the run deadline and process watchdog also limit the execution. Final state distinguishes completion, cancellation, time limit and incomplete/failed run; completion alone is not business success. The native `native.jtl` is retained for report generation; parent-only JTL data does not replace the independent live counts.

## Supported managed profile

One finite native Thread Group (up to 20 threads and 50 loops, maximum 2,000 planned HTTP samples and 2,000 transactions); named, unique parent transaction and HTTP sampler labels; literal exact loopback origin, relative path, explicit HTTP timeouts, no redirects, embedded downloads, multipart/file access, dynamic host or custom code. Request-scoped native Response Assertion, JSONPath Assertion, JSON Extractor, and content-type/accept headers are supported. v0.11 also allows the precise generated custom-header Regex Extractor, hidden-input Boundary Extractor, custom header correlation variable, and empty native per-iteration Cookie Manager, not arbitrary regex or recorded cookies. Only simple correlation variables in HTTP argument values are allowed. Disabled or unsupported structural elements, plugin samplers, global variables, and custom Groovy/Java are refused rather than silently edited. v0.13 optionally accepts one exact managed native CSV Data Set Config with reviewed data; see [native CSV staging](MANAGED_CSV_DATA.md). Existing native authoring and execution tools remain available for other authorized plans. This is not a sandbox for arbitrary JMX.

## Verified scenarios

The actual packaged MCP fixture executed a native plan with 8 parent transactions and 16 HTTP requests, measured completions while threads were running and confirmed distinct TPS/RPS and p95. A deliberate HTTP error fixture produced 8/16 request errors and 8/8 parent failures. Exact-ID cancellation, rejected stale digest, denied approval, invalid target/function and unchanged source digest were verified. The native HAR-generated JMX was separately run through managed execution: 2 HTTP requests and 1 parent transaction passed using a fresh dynamic session token.

See `tests/labs/managed_run_lab.py --help` and `tests/labs/engineering_lab.py --help` for repeatable synthetic tests.

Remaining: independent distributed user-plan execution; broader managed plan support, live tenant Dynatrace qualification, and causal RCA. No production endpoint is contacted by the lab.

In v0.12, optional `trace_context: true` in approved start arguments enables per-HTTP-request sampled W3C traceparent propagation in the child only and writes a private trace-links.json. The saved JMX is unchanged, and tracing is off by default. The final linkage includes original native HTTP success and parent transaction association. Use [trace investigation](TRACE_INVESTIGATION.md) for exact backend evidence.

v0.14 API drafts use the same profile. An intentional expected error code uses explicit exact status assertion, never blanket error suppression. [API authoring](API_AUTHORING.md).

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
