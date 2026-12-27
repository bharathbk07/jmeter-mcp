# v0.12 trace-linked investigation qualification

Apple Silicon macOS, Corretto 21, stock JMeter 5.6.3, pinned Feather Wand 4.1.1. Local experimental artifact SHA-256: `a4aa4bff31415aab5cf5f08b89cb92af577b2949d314e6b78c2ce9918532c846`.

- Native opt-out: 16 requests, no traceparent sent and no trace sidecar. Native explicit opt-in: 16 distinct W3C traceparent values received by the local backend; all 16 exact outbound IDs linked to native HTTP results and parent transaction. No missed header metadata. Saved JMX unchanged.
- Real timed local parallel synthetic database/cache dependency work, not a real database. Four HTTP 200 business assertion failures; three exact trace IDs/time windows matched, one deliberately missing trace explicitly reported. Same-label healthy comparison identified observed database exclusive timing regression and exact error log evidence. Gateway exclusive estimate used direct-child interval union, not sum; unrelated trace and late span excluded. Resource threshold overlap reported as coincident evidence, not causal proof.
- External JTL trace-ID column accepted; duplicated trace ID rejected. Sampled/incomplete export marked all observed graphs partial. Exact input-to-parent trace identity checked when client span ID exists.
- Actual MCP bounded Dynatrace RCA preview constructed from impacted IDs. Explicitly approved export refused before external access/file creation when tenant configuration absent. Mock transport tested normalized exact IDs/time, parent IDs, duration and sampled coverage flags; raw response fields not exported. No live tenant, token or external query used.
- Final native regression: 57 discovered tools, two package unit tests, previous managed run pass/fail/cancel/timeout, advanced three-session correlation/direct+managed replay and negative control, engineering/report/SLA/baseline live thread and native GUI rename/save/restart tests passed. Prior distributed and browser evidence remains historical.
- Real independent workers, live Dynatrace queries and causal attribution remain unqualified. No raw trace, HAR, JTL, credential, private user plan or executable binary was committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
