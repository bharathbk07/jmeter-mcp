# Native managed run investigation — 28 December 2026

Development backend v0.16.0 SHA-256 `a60aa1d447607ab0b064d8cc34321f3ba9844230b811f75d52f27ac3bba86f7c`, stock JMeter 5.6.3/Corretto 21/Apple Silicon.

- Real packaged standalone MCP discovered 76 tools. Preflight accepted exact reviewed localhost plan, refused another port and stale digest; no traffic during preflight.
- Existing native managed runner executed two distinct approved runs via actual SSE confirmation, one pass and one deliberate HTTP-200 failed response assertion. Child runner produced native JTL and generator CPU/heap/GC/thread status snapshots. New manifest recorded both unique run IDs and plan digests.
- Failure tool found the recorded HTTP 200 failed sample excluding transaction parent, without returning raw response/failure text. History returned both manifests with distinct business pass states; current JVM and recorded child health scopes distinguished. Exactly two synthetic service requests; read-only investigations never reran tests.
- Local disk/CPU snapshots are evidence, not capacity or root-cause proof. No external target, remote host, user plan or monitoring tenant.
