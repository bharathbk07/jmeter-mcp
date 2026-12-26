# Security and privacy

This repository is a development experiment. Do not deploy the overlay in a production JMeter installation.

## Verified controls

- MCP requests use a selected loopback endpoint and bearer token. Missing authentication and foreign Origin requests were rejected in the local lab.
- The compatibility client permits only `http://127.0.0.1:<port>/mcp`, bypasses environmental proxies for that endpoint, and rejects redirects. Tokens are read from owner-only files and not printed.
- Tests use synthetic localhost endpoints and disable upstream telemetry. The test does not require a cloud AI model or provider API key.
- The build checks the SHA-256 of the pinned upstream release JAR. The repository includes no third-party executable binaries or credentials.

- Thirteen standalone edit/save/replace tools compare the selected instance and exact revision under the session write lock; they reject stale edits before mutation.

- Synthetic authenticated SSE subscriber exercised explicit approval and denial on exact fixture moves/deletes; never use this fixture to auto-approve real edits.

- External standalone destructive approvals are required even if the in-app assistant is in full-auto mode. They expire and are invalidated on detected disconnect, interruption or shutdown; late answers cannot resurrect them. A physical disconnect may not be observed immediately, so the configured deadline bounds the wait.
- Native dirty-plan and XML import guards are retained; the bridge does not sandbox JMX or attest to the bytes of a changed external file.

- Correlation apply requires a scan ID and current revision, disallows ambiguous sampler names/variable conflicts, and emits candidate metadata rather than raw token values. Parameterization applies require revision and approval; preview is read-only. Use synthetic or approved test data: preview can include literal values and the scan actually sends network requests.

## Outstanding controls

Authentication does not by itself make destructive or arbitrary test actions safe. The compatibility tool does not authorize execution, and supports only the tested JMeter/Java/backend baseline. Complete loaded-class/dependency inventory, approval handoff for headless mutations, runtime target allowlisting, recording transport isolation, and authenticated distributed-worker identification are still under development.

JMX may include passwords, authorization headers, proprietary URLs, executable Groovy/Java elements, and sensitive test data. Do not include real plans or data, token files, JTLs, keystores, user properties or logs containing secrets in commits. Confirm the upstream telemetry setting is disabled before running a private experiment. A 200 response or process exit code 0 does not guarantee business success.

Report a suspected vulnerability privately to the repository owner; do not post credentials or real production request payloads in an issue.
