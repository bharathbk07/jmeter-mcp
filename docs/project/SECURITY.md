# Security and privacy

This repository is a development experiment. Do not deploy the overlay in a production JMeter installation. Local MCP authentication protects the endpoint, but the AI client may still be cloud-backed. Keep tokens, personal data, raw HAR and unreviewed JMX out of chats and public Git. See [client configuration](../setup/CLIENT_CONNECTION.md) for how to connect safely.

## Verified controls

- Manual GUI mode binds only 127.0.0.1 with native consent and ephemeral negotiated sessions. The server rejects unpaired clients, foreign Host/Origin and invalid content types. Legacy automatic/standalone modes use private bearer tokens.
- The advanced bearer-mode compatibility client permits only `http://127.0.0.1:<port>/mcp`, bypasses environmental proxies for that endpoint, and rejects redirects. Tokens are read from owner-only files and not printed.
- Tests use synthetic localhost endpoints and disable upstream telemetry. The test does not require a cloud AI model or provider API key.
- The build checks the SHA-256 of the pinned upstream release JAR. The repository includes no third-party executable binaries or credentials.

- Thirteen standalone edit/save/replace tools compare the selected instance and exact revision under the session write lock; they reject stale edits before mutation.

- Synthetic authenticated SSE subscriber exercised explicit approval and denial on exact fixture moves/deletes; never use this fixture to auto-approve real edits.

- External standalone destructive approvals are required even if the in-app assistant is in full-auto mode. They expire and are invalidated on detected disconnect, interruption or shutdown; late answers cannot resurrect them. A physical disconnect may not be observed immediately, so the configured deadline bounds the wait.
- Native dirty-plan and XML import guards are retained; the bridge does not sandbox JMX or attest to the bytes of a changed external file.

- Correlation apply requires a scan ID and current revision, disallows ambiguous sampler names/variable conflicts, and emits candidate metadata rather than raw token values. Parameterization applies require revision and approval; preview is read-only. Use synthetic or approved test data: preview can include literal values and the scan actually sends network requests.

- v0.7 engineering artifacts require an explicitly configured workspace, reject symlink traversal, bound input size and do not overwrite existing report/HAR/JMX paths. Native GUI revision-checked rename/save and stale rejection were verified. Other guarded GUI operations remain experimental.
- Browser HAR recording requires explicit external approval, an operator-configured target origin (loopback by default), and a separate temporary browser context. The local HAR is owner-only; no system proxy or certificate change is needed. MCP reconnect and exact recording-ID stop were verified. HAR may include sensitive payloads; do not commit or send it unreviewed.

## Outstanding controls

Authentication does not by itself make destructive or arbitrary test actions safe. The compatibility tool does not authorize execution, and supports only the tested JMeter/Java/backend baseline. Complete loaded-class/dependency inventory, general-purpose approval UI, broader target/plan allowlisting beyond bounded managed local runs, native HTTP proxy recorder qualification, and authenticated independent distributed-worker identification are still under development.

JMX may include passwords, authorization headers, proprietary URLs, executable Groovy/Java elements, and sensitive test data. Do not include real plans or data, token files, JTLs, keystores, user properties or logs containing secrets in commits. Confirm the upstream telemetry setting is disabled before running a private experiment. A 200 response or process exit code 0 does not guarantee business success.

Report a suspected vulnerability privately to the repository owner; do not post credentials or real production request payloads in an issue.

- v0.8 local distributed smoke checks require explicit confirmation, a fixed synthetic plan and loopback-only native TLS worker sockets. The adapter cannot execute arbitrary JMX or contact arbitrary hosts.
- Live Dynatrace requires explicit confirmation, a configured exact SaaS host and owner-only token file. No automatic queries or raw response/log disclosure; no arbitrary DQL, redirects or unbounded result downloads. The transport contract is mock-tested, not qualified against a real tenant.

- v0.9 managed runs use a bounded HTTP-only loopback profile, strict XML parser and allowed native element/property checks, exact saved plan SHA-256 and explicit external confirmation. The child JVM does not modify the current GUI tree. New result directories are private. Execution of arbitrary JMX, scripts, external endpoints, unknown plugins and dynamic hosts is not enabled by this managed interface.

- v0.10 reviewed distributed runs multiply the approved bounded loopback workload across only owned local TLS workers, verify the exact snapshot digest and reconcile native worker rows. Worker shards remain private local files; preview returns counts and digests, never row content. Independent worker upload, external target execution and authenticated remote machine identity are not enabled.

- v0.11 advanced HAR correlation does not expose captured token values. Only exact same-origin approved-style evidence is converted into native extractors and a fresh empty Cookie Manager; static cookie/authorization headers are not imported. Captured JMeter expressions are refused. Managed execution allows only the narrow generated boundary/header patterns and explicit correlation variables, not arbitrary custom regex/header configuration. Drafts are never played automatically.

- v0.12 W3C trace propagation is an explicit managed-start opt-in and is not the default. It runs only in the bounded local child; no user JMX mutation and no raw headers or response bodies in trace metadata. Local evidence joins use exact trace IDs/request time, not payload contents. The approved Dynatrace normalized export contains only explicit span fields and writes an owner-only new JSON; no token or raw body is returned.

- v0.13 CSV Data Set Config allows only an exact reserved per-worker file property, explicit reviewed header schema, no recycle, stop on EOF and all-thread sharing. Staging checks exact source/manifest/shard digests, row capacity and duplicate rows; optional unique key enforced across all workers. Dataset values are not printed or sent; native JTL may include scoped request URLs, so keep it private. No external upload or arbitrary CSV path.

- v0.14 API definition conversion requires the exact reviewed source digest, explicit target origin, ordered steps and expected HTTP statuses. Preview omits payload values and credentials; Postman scripts, saved auth and unreviewed headers are not imported. Known sensitive literals are replaced by placeholders. Payload import is opt-in; review generated drafts locally before execution. No source server access or automatic execution occurs.

get_test_results and find_correlation_candidates execute the current plan, not passive reads. GUI differential correlation is restricted to the operator-authorized loopback origin and a native one-group profile. Two single-iteration probes run in a separate JVM with deadlines; raw values stay inside the child. No script, CSV, redirects, or implicit auto-apply. Native confirmation is still mandatory. The test-only gate is excluded from the plugin. GUI run_test also requires current instance/revision and explicit native confirmation. Scoped CSV listeners include native response/assertion messages (potentially sensitive) for HTML reporting but not request/response payloads or headers; avoid sharing raw JTL. The native run guard refuses an existing absolute Simple Data Writer output to avoid mixing runs. Published v0.14 screenshots capture only the isolated synthetic plan/report, with local title path cropped; static schemas and aggregate evidence contain no private raw data or tokens.

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](QUALIFICATION.md).

Manual GUI mode binds only 127.0.0.1 and checks Host, Origin, JSON content type and session headers. New client pairing defaults to Deny, then generates an ephemeral session ID on approval. Stop revokes all sessions; the default workspace is local. The green icon checks listener and registry readiness, not client trust or optional service availability. Legacy standalone bearer mode remains an advanced mode.
