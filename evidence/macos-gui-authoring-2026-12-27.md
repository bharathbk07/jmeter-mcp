# Native GUI authoring qualification — 2026-12-27

Apple Silicon macOS, original Apache JMeter 5.6.3, Corretto Java 21, Feather Wand 4.1.1; overlay v0.14.0 SHA-256 `18a6c612a9b9b1f1d8dcc027b5e4fb9620e81745e92efc819bc0cf50e4ca46c9`. Native JMeter started from the original bin/jmeter shell wrapper with an isolated local home and fresh token. All requests targeted a synthetic loopback API. No real customer plan, credentials or production load.

Observed output:

```
Atomic snapshot: legacy text and same-turn instance/revision/dirty/tree confirmed
Native GUI construction: 2 named parent transactions, 2 requests, 2 assertions, 1 boundary extractor; stale edits and concurrent conflict rejected; source untouched until save
Native GUI reopened authored JMX with fresh instance identity
Actual native replay: 2 synthetic HTTP calls, fresh token propagated once, all native result rows passed: 4
Negative control: HTTP 200 with stale token failed the native business assertion
```

- Exact 60-tool live GUI schema exported; legacy get_tree_state text stayed available. Atomic snapshot returned paths and guard values together. Missing/invalid arguments and stale revisions rejected; two concurrent writes from one snapshot yielded one success and one stale rejection.
- Native XML checked exact hashTree hierarchy and two Generate parent sample flags. One Boundary Extractor is a sibling of its request's response assertion, not a child of it. One additional response assertion checks business success.
- Native fresh replay passed 4 result rows (2 HTTP + 2 native transaction parents, tracked separately). Actual synthetic server observed exactly two HTTP calls; session ID propagated and was consumed. Deliberate stale-token control produced HTTP 200 and failed the business assertion.
- Screenshot of original GUI after save/reopen, title path and lower empty space cropped; no mockup or raw HAR/JTL uploaded.

![Actual reopened native script tree](../docs/media/v0.14/native-gui-live-authoring.png)

This is local functional verification, not capacity/load testing or complete qualification of every GUI mutation. Native destructive move/delete/import approval flow, automatic GUI correlation apply, independent remote hosts and normal menu Quit remain separate gates.
