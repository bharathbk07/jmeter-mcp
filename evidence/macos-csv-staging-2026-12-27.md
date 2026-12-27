# v0.13 native CSV data staging qualification

Apple Silicon macOS, Corretto 21, stock JMeter 5.6.3, pinned Feather Wand 4.1.1. Experimental artifact SHA-256: `7183bbf387460f497bc73b5689a55dd0392f95c859d181a0c291ded7e3ca8656`.

- Actual MCP generated a new native CSV Data Set Config under the existing Thread Group with reserved per-worker filename property, explicit ordered variable names, quoted UTF-8, no recycle, stop on EOF, all-thread sharing. Original JMX remained byte-identical.
- Single managed native child: 2 users × 2 iterations; 4 distinct source records consumed, 4 successful parents, 8 HTTP requests; each source ID seen on both requests of its iteration. Quoted comma/quote, newline, Unicode and URL-sensitive values preserved.
- Actual native TLS RMI cluster: 2 workers with 2 users per worker × 2 iterations; 4 aggregate users, 8 distinct records, 8 parent/16 HTTP successful samples. Both worker metrics reconciled. The native controller JTL established each worker consumed its own unique 4-record shard, no cross-worker overlap. Worker private staged bytes were verified against approved hashes and native remote filename binding used the worker-local path.
- Insufficient dataset, missing dataset, duplicate identity within file and across shards, wrong header/order, function-like data, unapproved filename, stale CSV digest, changed manifest digest and modified shard bytes refused before execution.
- Final regression: 58 actual MCP tools, 2 archive unit tests, managed positive/failure/cancellation/deadline, native trace-linked RCA and Dynatrace no-tenant refusal, HAR native/managed fresh correlation, JTL/report/SLA/baseline/live thread, GUI revision rename/save/restart passed.
- Independent remote hosts and automated remote file transfer remain unqualified; all workers and targets were isolated local JVMs and localhost fixture. No actual tenant, live production data, credentials, raw JTL or binaries committed.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
