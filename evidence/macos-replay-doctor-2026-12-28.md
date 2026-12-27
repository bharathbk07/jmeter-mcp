# Replay Doctor stage 2 — 28 December 2026

Development v0.16.0 backend SHA-256 `1b1b4d3314c7954402490e4beb003d6892f2eb4aaf419f138538dec565e1e53d`. Mac Apple Silicon, Corretto 21, real stock JMeter 5.6.3.

- Actual native CLI baseline and candidate sessions independently obtained two different session IDs. Baseline used a stale literal and HTTP 200 returned false business result; native response assertion failed. Candidate native JSON extractor consumed the fresh value and business assertion passed.
- Real packaged standalone MCP returned 69 tools. Identified earlier same-group variable producer and consumer; by default literal identifier hidden, raw session values absent.
- JTL failure diagnosis reported HTTP_Check, HTTP 200, possible business assertion failure when parent sample excluded. Exact digest and matched label populations verified observed candidate pass and improvement. Unknown business label and incorrect digest refused.
- Exactly two sessions and two checks; read-only tools never replayed. No external target, user plan or live tenant. This does not prove broader conditional/dependency graphs or causal correlation in arbitrary JMX.
