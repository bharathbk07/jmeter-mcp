# JMeter MCP

**Local-first AI-assisted Apache JMeter integration · v0.5.0 development checkpoint**

[Architecture](docs/ARCHITECTURE.md) · [Roadmap](docs/ROADMAP.md) · [Tool reference](docs/TOOLS.md) · [Security](docs/SECURITY.md) · [Changelog](CHANGELOG.md)

| Capability | Evidence |
|---|---|
| Standalone MCP | Verified |
| Embedded GUI | Compiled, live test pending |
| Live GUI attachment | Pending |
| Advanced native script test | Verified locally |
| Standalone revision & installed inventory | Verified |
| Standalone guarded tree edits/save/replace | 13 tools verified |
| Bounded external confirmation | Timeout, disconnect, late answer rejected |
| Native HTML report | Fresh native JMeter CLI round-trip verified; MCP report tool pending |
| Distributed run via MCP | Pending |

This is not a finished MCP release or a new load-testing engine. It is an experimentally compiled compatibility extension to Feather Wand 4.1.1, with a separate read-only compatibility client. It deliberately reuses JMeter's native test tree, sampler and engine functionality rather than cloning the 24 existing MCP tools.

## Verified in the lab

* Stock Apache JMeter 5.6.3, Linux amd64, Java 21; Feather Wand 4.1.1 binary verified against GitHub SHA-256 `1ac86dd1259aec6a7d54c7981ae91ea1394fab38c3f2355406ddae08858227a3`.
* Actual standalone HTTP MCP handshake; missing bearer token HTTP 401; foreign Origin HTTP 403; local endpoint and clean daemon exit on stdin EOF.
* Existing 24 tools include native tree, schema, element changes, save/open, run/stop, results, parameterization and correlation. Actual advanced localhost test: 16/16 samples (10 HTTP + 6 transaction); negative business assertion 3/5 passed (3 HTTP + 2 transaction), including an HTTP 200 failure and stop-thread. Two users' complex CSV, Groovy, extraction and assertion logic exercised. Native save preserved 32 element names/types and changed 2 threads to 1. Headless `open_plan` required confirmation and was declined with no approving client; negative test was started fresh, not a retried declined action.
* New `get_runtime_info` tool returns the actual JMeter and Java versions, explicit endpoint mode, bridge version, random instance identity, OS/architecture and capability list. Client insists on the tested baseline combo and the selected mode; rejects stale instance, wrong versions and mismatched capability lists. It bypasses network proxy settings only for its explicitly selected local MCP endpoint and rejects redirects. Source compiled with JDK 21 targeting Java 17; runtime tested with Java 21. See `evidence/`.

## Checkpoint 0.2: standalone plan state and installed extension inventory

- `HeadlessPlanSession.runtimePlanState()` captures revision, dirty flag and associated-file presence under its existing native read lock. The live MCP test observed clean revision 2, edited/dirty revision 3, saved/clean revision 4. No file path or plan contents are returned.
- `get_runtime_info` now reports the sorted installed `lib/ext` JAR names and SHA-256 hashes, plus an aggregate fingerprint. The compatibility client recomputes the fingerprint and can reject a runtime that differs from an explicitly selected expected fingerprint (`--expect-inventory`). The stock JMeter copy had 15 JARs; a previously isolated copy with the Dummy Sampler installed had 16, with different verified fingerprints. Both ran the advanced native test successfully and correctly detected intentional business failures.
- This is deliberately a conservative installed-directory snapshot, not proof of loaded classes, transitive dependencies, external classpaths, or a cryptographically authenticated build. Checkpoint 0.4 consumes the observed revision and instance ID for eleven standalone tree-edit and save tools; open/import are also guarded in checkpoint 0.5; correlation and parameterization still need qualification. Embedded GUI runtime state is still reported unavailable.

## Checkpoint 0.3: guarded standalone scalar updates and saves

`update_element_property` and `save_plan` require `expected_instance_id` and `expected_revision` in standalone MCP mode. Fetch `get_runtime_info` and the relevant plan tree, inspect the intended change, then send the exact observed identity/revision. A different instance, a missing or invalid revision, or any concurrent revision change rejects the request before writing. Never automatically retry a stale mutation; review the refreshed tree and intended change first.

Example (illustrative values, not an actual endpoint):

```json
{"name":"update_element_property","arguments":{"element_id":"Test Plan/Thread Group","property":"ThreadGroup.num_threads","value":"2","expected_instance_id":"<instanceId from get_runtime_info>","expected_revision":2}}
```

After the accepted edit, fetch a new revision before `save_plan`. The `revisionGuardedTools` field advertises current coverage. See the expanded coverage in checkpoint 0.4. The guard checks and calls the native tool under the same session write lock. It does not guard every mutation yet, guarantee filesystem-atomic writes, detect edits made by another external process to a JMX file, or qualify live GUI operation. Existing confirmations are retained.

Actual concurrent standalone test: two clients submitted edits at the same revision. One was accepted and one returned `stale_revision`; the winning property value matched the live tree, and a stale save created no file. Missing guards, wrong instance IDs and a noninteger revision were also rejected. The 16/16 positive and intentional 3/5 negative returns were retained.

## Checkpoint 0.4: guarded native tree tools and confirmation handoff

The standalone MCP endpoint now requires the exact selected instance ID and revision for all eleven core tree-edit/save tools: add, scalar property update, flat list update, structured list update, rename, enable/disable, duplicate, reorder, move, delete and save. `get_runtime_info` and `tools/list` derive coverage from one registry list. A stale request is rejected under the session write lock before the underlying native tool executes.

The actual test adds two controllers and a timer to a synthetic JMeter plan, renames and toggles a controller, duplicates and reorders the timer, moves and deletes distinct fixture nodes, replaces assertion/header lists, saves native JMX and validates its contents. A separate authenticated localhost test subscriber receives the actual `confirm_requested` events for move/delete, verifies the exact synthetic fixture arguments, and sends explicit yes/no decisions. A denied deletion leaves the original node and revision unchanged. Stale actions and missing guards are rejected, and a replay after the edits passes 8/8 samples. Both stock and Dummy Sampler-enabled JMeter installations were exercised. The test also reloads the final saved JMX with a fresh native JMeter CLI to verify the round trip, JTL results and native HTML report; HTML report generation is not yet exposed as an MCP tool. The fixture subscriber is test-only and must never be used to auto-approve real plan edits.

Destructive confirmations still use the upstream gate. Checkpoint 0.5 covers bounded standalone external approval and open/import. A general-purpose approval UI, arbitrary path names, complete file-atomic updates, GUI live edits, correlation and parameterization remain unqualified. The upstream resolver uses names and sibling indexes and can be ambiguous with unusual names containing path separators; normal fixture names were tested.

## Checkpoint 0.5: bounded external approval and plan replacement

Standalone external MCP always requires explicit approval for destructive tools, independent of the in-app assistant's review preference. The native confirmation event contains the arguments, a single-use confirmation ID, and an expiry in seconds. External approval waits are bounded (default 30 seconds, JVM property `jmeter.mcp.approval.timeout.seconds`, clamped to 2–120 seconds). A pending request is associated with the original SSE subscribers; detected loss of all original subscribers, deadline, stop/close, denial or interruption fails closed. A new subscriber cannot resurrect a completed request, and a late or duplicate decision is rejected. Detection of a physical network disconnect depends on TCP/stream failure detection; the deadline remains the upper bound. No action is automatically retried. The existing tool error for a declined or expired approval is `declined_by_user` and a `confirm_closed` event is emitted. Read `get_runtime_info` for the current policy and timeout.

`open_plan` and `import_plan_content` now require expected instance and revision too, expanding guarded coverage to 13 tools. The external approval is still required; the native handler independently refuses replacement while running or when unsaved changes exist without explicit `force=true`. Imports retain native XML validation (1 MiB size limit and no DOCTYPE). This is not a sandbox for arbitrary JMX execution and does not lock the external source file against replacement by another process. Import and open themselves do not execute the contained test.

The integration fixture sets an 8-second approval timeout and an in-app full-auto preference to verify external approval still cannot be bypassed. Tests use only synthetic plans on localhost. They explicitly withhold an answer or disconnect, reject a late approval, preserve a denied import and an unsaved plan, reject a stale revision and forbidden DOCTYPE, then explicitly approve distinct valid replacements and save the imported plan. The test subscriber is not a real-user auto-approval tool.

## Reproduce locally (isolated test only)

Requirements: Python 3.11+, JDK 21 (`java`, `javac`), separately downloaded JMeter 5.6.3 and official [Feather Wand v4.1.1](https://github.com/QAInsights/jmeter-ai/releases/tag/v4.1.1) JAR; no cloud model or API key is needed. Verify the JMeter distribution against Apache checksum. Do not install this experimental override on an existing production JMeter installation.

```sh
export JMETER_HOME=/absolute/path/apache-jmeter-5.6.3
export FEATHER_WAND_JAR=/absolute/path/jmeter-agent-4.1.1.jar
bash build.sh
python3 verify.py --jmeter-home "$JMETER_HOME" --feather-wand-jar "$FEATHER_WAND_JAR"
```

`build.sh` compiles only the seven changed/new Java source files against the pinned release JAR and actual JMeter libraries. `verify.py` uses the compiled classes before the pinned JAR, starts a localhost-only synthetic API, launches actual standalone MCP, verifies tool discovery and version guards, runs positive/negative plans and stops the authorized local processes. Do not distribute compiled override classes as a production JMeter plugin. The GUI server construction path is patched and compiled in the same source, but has not yet been started in a real GUI. A separate source build/package with proper artifact identity is required before deployment. The GUI lifecycle and compatible later JMeter versions are not qualified.

The compatibility client itself is read-only:

```sh
python3 compatibility.py --url http://127.0.0.1:7397/mcp --token-file /absolute/path/owner-only-token --mode embedded-gui
```

That example requires a running endpoint built with this extension, not stock JMeter or the unmodified upstream release. Use `--mode standalone` for an explicitly selected standalone endpoint. Never infer GUI capability from matching JMeter version alone; do not send tools before the compatibility handshake succeeds.

## Open acceptance gates

* Real GUI automatically starts/stops in-process endpoint; authenticated external connection and unsaved edits. Xvfb could not bind its Unix sockets in this isolated environment; Mac was offline. No actual live GUI test or installation.
* Guarded correlation/parameterization apply, production approval UX and broader reconnect/recording handling, live GUI revision and dirty state, complete loaded-class and dependency inventory, compatibility matrix, and ownership guards. Standalone now exposes a lock-consistent read-only revision/dirty snapshot and distinct installed lib/ext fingerprints; these are not mutation enforcement or loaded-class attestation.
* Approval handoff for destructive headless MCP calls, qualified local recording and reconnect (HTTP/HTTPS), correlation and parameterization preview/apply, plugin installation, async run lifecycle, native HTML reports with typed transaction/request metrics, and distributed controller/worker readiness and shard verification.
* Upstream has REST recording and additional IDE functionality; absence from current 24 MCP tools does not mean absent from its product. Do not implement another tool if an existing tested one meets the requirement.

## Credits

Based on [Feather Wand v4.1.1](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1), copyright NaveenKumar Namachivayam, MIT license (included as `LICENSE`). The three adapted source files retain their original package names for this local proof. Apache JMeter is the underlying native engine ([Apache JMeter](https://jmeter.apache.org/), Apache-2.0). No third-party binary is bundled. This is an independent development experiment and is not an official release of either project.
