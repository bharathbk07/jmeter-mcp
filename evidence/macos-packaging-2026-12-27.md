# Apple Silicon acceptance evidence — 2026-12-27

- Native Apache JMeter 5.6.3, macOS 27.3 aarch64, Amazon Corretto 21.0.13.1. Stock GUI launcher loaded the synthetic JMX; the OS listed JMeter as a running app.
- Upstream SHA-256 and Apache SHA-512 checked; JDK checksum checked against official Corretto download. Two locally built JARs compared byte-for-byte identical: `35741aa38b0d524cec3c57b0d5ee7a1e7949f94df30302880a326ca1c79eaa73`. Reproducibility claim is limited to this compiler/platform pair.
- Package unit tests: 2/2. All tests use synthetic localhost data, no user credentials or production targets.
- GUI process group termination is not a normal menu Quit demonstration. Native GUI tree was queried via MCP, not visually captured; GUI revision protection is missing. First harness attempt stopped the shell wrapper only, leaving the owned JVM alive; corrected by launching and terminating the isolated process group, then rerunning successfully.

## Packaged standalone
```text
packaged launcher: authenticated 25 tools, 15 guarded; owner-only token file; redacted handshake
packaged runtime: stale literal 1/2 then approved correlation fresh 2/2
standalone parent EOF stopped daemon, closed loopback endpoint and deleted owned token file
```

SLF4J warned no provider was found; log binding cleanup pending.

## Native embedded GUI
```text
Native GUI: normal JMeter bin/jmeter startup, automatic embedded MCP, 25 tools; GUI revision guard unavailable
Renamed 'Correlation fixture/Users/Start session' to 'MCP GUI renamed session'. New element id: 'Correlation fixture/Users/MCP GUI renamed session'.
Live GUI-owned tree renamed through MCP; original JMX unchanged until explicit save
Explicit native save updated JMX
Owned GUI process termination stopped endpoint (not menu Quit)
Native restart reopened saved rename; fresh identity; stale expected instance rejected by compatibility client
```

## Standalone full regression
```text
no approval subscriber: rejected immediately, no revision change
initial revision 2 dirty False extension count 15 fingerprint 49731ae11146118ab2e05b66f5bd2c34f8df17c870945da4ee48a2909d37cc9d
good Total samples: 16, passed: 16, failed: 0
guard checks: missing/wrong instance/invalid revision rejected; concurrent writes 1 accepted, 1 stale; stale save produced no file
plan state: revision/dirty (2, False) (4, True) (5, False)
save round-trip: 32 native elements preserved, thread count 2 -> 1
tree tools: 10 native editing/save operations verified; missing/stale revisions rejected, native approval for move/delete and distinct denied deletion preserved, edited plan replay 8/8
fresh native CLI round-trip: 8/8 JTL samples, HTML report Total 5 HTTP requests / 0 errors
timeout failed closed; elapsed 8.01 seconds; late decision rejected
disconnect failed closed; elapsed 1.24 seconds; late decision rejected
guarded open/import: exact approvals, stale rejects, dirty refusal, forbidden DOCTYPE rejected, native save verified; user denial preserved
no approval subscriber: rejected immediately, no revision change
initial revision 2 dirty False extension count 15 fingerprint 49731ae11146118ab2e05b66f5bd2c34f8df17c870945da4ee48a2909d37cc9d
fail Total samples: 5, passed: 3, failed: 2
25 tools; distinct daemon instances; compatibility negative controls passed; 23 actual local API requests
```

## Correlation and portable CSV
```text
baseline stale recorded literal: 1/2 passed, business assertion failed despite HTTP 200
correlation: newer scan ID and edited revision reject old selections; native extractor applied; fresh session 2/2 passes
fresh multi-user playback 1 : 4/4 passed, distinct CSV users, each token propagated and consumed
fresh multi-user playback 2 : 4/4 passed, distinct CSV users, each token propagated and consumed
parameterization: preview read-only, stale apply wrote no CSV, approved apply generated native CSV config and data; saved XML verified
relocated native CLI: 4/4; two expected synthetic users from relative CSV with unrelated working directory
missing CSV negative: never passed business check or positive 4-sample acceptance
```

**Evidence index:** [Current v0.14 qualification](../docs/project/QUALIFICATION.md). This preserves the original milestone scope, not a rerun of every scenario.
