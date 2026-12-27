# Development roadmap

The project is currently an experimental foundation, not a production release.

| Gate | Scope | Status |
| --- | --- | --- |
| 0 | Existing MCP survey and hands-on test against native JMeter | Verified |
| 1 | Authentication, compatibility handshake, embedded/standalone lifecycle, revision/dirty state, plugin inventory | Standalone and native GUI handshake, revision/dirty snapshot and installed JAR fingerprint verified; broader compatibility pending |
| 2 | Create/open/edit/save native plans, typed element schemas, safe mutation and round trip checks | Thirteen standalone edit/save/replace tools plus correlation and parameterization apply guarded and tested |
| 3 | Browser recording, correlation, complex parameterization, assertions, transaction naming, plugin and scripting workflows | Advanced fixture, native correlation and parameterization, isolated browser HAR and reconnect, three-session same-origin header/boundary/cookie/form/JSON and multiple named transaction grouping and v0.14 reviewed native OpenAPI/Postman authoring verified; broader variable formats, path alignment and application-specific extraction pending |
| 4 | Approved async runs, stop/status, JTL, native HTML reports, workload and error summaries | Native live thread metrics, scoped approved managed async runs with distinct live TPS/RPS, JTL, SLA/baseline, pacing and HTML report verified; wider workload and remote execution pending |
| 5 | Distributed JMeter controller/worker verification, data distribution, TLS RMI and per-worker evidence | Manifest validation, actual reviewed bounded local JMX across two native TLS workers, per-worker results, CSV shard/inventory preflight and missing-worker negative verified; v0.13 actual private per-worker native CSV staging and disjoint consumption qualified. Independent hosts, remote data transfer and broader plans pending |
| 6 | Error investigation, macOS and GUI verification, packaging, compatibility matrix and end-to-end acceptance | Mac package, GUI startup/live edit/save and restart, standalone and native CLI regression passed; revision-checked GUI construction and editing, atomic tree/revision snapshot, native save/reopen and correlated replay verified; destructive GUI edits, broader GUI correlation profiles, normal Quit and compatibility matrix pending; approved two-session GUI JSON correlation verified using fixture-only gate |

## Same-plan concurrent journeys

Local GUI authoring, shared Test Fragment/Module Controller transaction, group and plan scoped CSV listeners, explicit approval/revision guard, concurrent native execution and per-group/overall JTL analysis are qualified on the synthetic macOS fixture. Multi-group managed execution, distributed worker partitioning, standalone-only authoring extensions, richer cross-group correlation and independent Windows feature qualification remain pending. [Guide](../guides/MULTI_GROUP_PLAN.md).

## Acceptance rules

- Validate each newly supported JMeter version through actual integration tests; a newer version number is not sufficient.
- Prove the GUI starts/stops its own MCP endpoint with explicit toolbar action and external clients can inspect and edit live unsaved plans without process injection.
- Keep test execution local and authorized; never execute an arbitrary production JMX or unreviewed Groovy script as a validation step.
- Re-run successful and deliberately failing business scenarios, including an HTTP 200 business error.
- Demonstrate safe proxy-isolated recording and disconnect recovery, cross-session correlation, CSV parameterization, and plugin availability in both modes.
- Demonstrate native CLI report generation and distributed worker configuration with controlled local fixtures before production release.

The v0.8/v0.12 Dynatrace adapters support bounded trace-ID preview, approved execute/poll and normalized span export. The contracts are mock-tested; actual tenant permission and live query qualification remain pending. v0.12 trace-linked investigation is native local-fixture qualified; causal inference and independent remote instrumentation remain pending.

v0.14 adds native API authoring from local OpenAPI JSON/YAML or Postman v2.1 JSON. Native replay of OpenAPI JSON and Postman, expected HTTP 404 and URL-encoded form cases verified. Complex auth, dynamic paths, scripts, unsupported body formats and broad compatibility remain pending.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](QUALIFICATION.md).

## Marketplace publication
The existing Feather Wand catalogue marker conflicts with the current overlay. Independent namespace, dependency isolation, native lifecycle and Plugins Manager coexistence tests precede a permanent release and official catalogue PR. [Submission plan](../../marketplace/README.md).
