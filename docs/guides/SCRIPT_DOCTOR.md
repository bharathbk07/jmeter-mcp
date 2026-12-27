# Script Doctor — v0.16.0 development stage 1

Script Doctor works on a **saved JMX inside the configured artifact workspace**, not the currently open unsaved GUI plan. Save a user-approved copy first. It never executes XML or custom scripts, overwrites source files, or opens the GUI. To use a repaired draft, review it and open it through the normal native approval workflow.

## Six tools

1. `validate_plan(plan_file)`: secure structural parse, digest-bound node IDs, duplicate sibling labels, disabled parent samples, HTTP requests outside transactions, missing request-scoped assertions, explicit timeout advisory, heavy listeners, missing CSV filename, custom scripts/plugin elements, and unresolved simple variable candidates. These are static hints, not proof of failure; inherited configs, variable order, functions and runtime code need verification. No raw payload values or variable names returned.
2. `diff_test_plans(baseline_jmx,candidate_jmx)`: compare structural paths, added/removed/type changes, rename, enabled and changed property names. Positions can shift after insertions; no inferred stable identity.
3. `preview_plan_patch(plan_file,plan_sha256,operations)`: review up to 50 bounded maintenance operations. Each operation contains `node_id`, `operation`, `value`. Obtain IDs and exact digest in validate_plan.
4. `apply_plan_patch(...,preview_sha256,output_jmx)`: recheck exact source and preview result; create a **new** draft only after every operation validates. No write on rejection.
5. `checkpoint_plan(plan_file,plan_sha256,checkpoint_jmx)`: create a new private byte-identical checkpoint.
6. `rollback_plan(checkpoint_jmx,checkpoint_sha256,output_jmx)`: make a new byte-identical restoration draft; does not discard the current plan.

Supported patch operations: rename literal label; disable non-root element; enable Generate parent sample for native Transaction Controller; native Thread Group user/ramp literals; native HTTP sampler connect and response timeouts. Arbitrary XML, Groovy, arbitrary network target changes, enables and overwrites are not supported.

## Example
Ask your MCP client to validate the saved source, checkpoint it, preview a parent-sample fix and a bounded workload change, apply only the reviewed patch to a new JMX, compare the drafts and open the reviewed JMX if desired. Run a single approved localhost smoke before expanding the authorized workload. Use exact source/preview digests, not a previously observed node path alone.

## Boundaries
4 MiB JMX, 5,000 native tree nodes, 40 tree levels. DTD/external entity and symlink/traversal checks. Reports never include raw property values, request/response payloads, credentials or file contents. The raw checkpoint/patch is private in the local workspace and may contain the user's original credentials; do not publish it. Live multi-edit atomic transactions, semantic moved-node identity, dynamic correlation and replay diagnosis are upcoming stages; this stage deliberately uses safe saved drafts.

[Measured native MCP and CLI replay evidence](../../evidence/macos-script-doctor-2026-12-28.md)
