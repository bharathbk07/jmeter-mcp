# v0.10 managed distributed and worker data qualification

Apple Silicon macOS, stock Apache JMeter 5.6.3 and Corretto 21, pinned Feather Wand 4.1.1. Experimental JAR SHA-256: `8d460b6386068e13edc4ec74da8dca68c59c0ef2b13c8a5ece5a18d9f637bb97`. The Python worker harness is part of the source checkout and is configured explicitly.

- Worker CSV test used seven synthetic records, including a quoted comma, quote, embedded newline, Unicode Tamil and an existing duplicate. Approved round-robin allocation was 4/3; each shard's parsed records matched its source positions, owner-only mode and SHA-256 matched. Denied/stale requests wrote no directories and malformed CSV was refused.
- Actual stock local JMeter/JDK and two shard inventories were hashed. Correct manifest passed; changed shard digest and changed full runtime digest were rejected. This is file-level evidence on one machine, not authenticated remote host attestation.
- Through packaged MCP, a saved native JMX was reviewed and distributed across two separate native TLS worker JVMs: 2 aggregate users, 8 parent transactions and 16 HTTP requests per worker, 16 parent/32 HTTP total, zero errors, both workers reconciled, no unattributed samples. Live native controller JTL observations were present before completion.
- Deliberately failing run yielded 16 failed HTTP samples and 16 failed parent transactions, with complete transport but failed business outcome.
- Exact source digest, explicit aggregate allocation and external approval required; denial, stale digest and wrong aggregate user count rejected before writing an output directory. Original JMX unchanged and reconnect retained the same MCP instance.
- Cancellation was requalified after identifying a shell-wrapper lifecycle race. The harness now owns the actual controller and worker JVM PIDs and waits for them. Exact-ID stop while live results were arriving halted new HTTP request arrivals; in-flight responses may finish locally. The test fixture checks arrivals separately from completions.

- Final native regression: 54 MCP tools discovered; prior generated TLS smoke/missing-worker rejection and exact cancel, native HAR managed replay, reporting, JTL, SLA/baseline, thread metrics and native GUI revision/rename/save/restart passed. Separate v0.10 native GUI launcher was started and authenticated with 54 tools, then only its owned test process was stopped.

Only synthetic loopback targets were used. Independent machines, automatic file staging, CSV Data Set execution by the bounded distributed profile, arbitrary user plugins/scripts and live Dynatrace tenant remain pending. Prior v0.9 managed execution evidence remains historical.

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
