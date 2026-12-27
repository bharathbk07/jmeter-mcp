# Live native GUI authoring — v0.14 source follow-up

**When to use this:** you already have JMeter open and want an assistant to create or update native elements directly, not generate a separate copy silently.

**What you need:** a compatible embedded GUI connection, an identified live plan, and an observed revision from the same tree snapshot. Save a backup or new path when editing important scripts.

**What you get:** edits in the original native GUI; nothing is saved automatically. The verified example below constructs the exact transaction/request/assertion/extractor hierarchy.

Use the **embedded-gui** MCP in original JMeter, not a separate disk copy. The optional atomic snapshot feature is advertised by `get_runtime_info.atomicGuiTreeSnapshotSupported=true`. Older development binaries may lack it; use the current source build or a subsequently qualified desktop package. The original text response remains the default; standalone behavior is unchanged.

## Reliable editing workflow

1. Inspect `get_runtime_info`: confirm mode, compatibility and atomic snapshot capability.
2. Call `get_tree_state` with `{"depth":-1,"include_revision":true}`. This returns **one JSON object** with `tree` (native JMeter text tree and element path IDs), `instanceId`, `planRevision`, `planDirty`, and `associatedFile`, captured in the same Swing event-dispatch turn. It does not save or run the plan.
3. Use `get_element_schema` to inspect valid parent and property keys. Construct exactly the intended hierarchy. For each mutation copy `instanceId` to `expected_instance_id` and `planRevision` to `expected_revision`. Re-read the atomic snapshot after every change; element IDs can change.
4. A stale revision or wrong instance means no edit; refresh and review instead of retrying blindly. If a run is active, stop it deliberately before editing. Destructive actions require the native approval dialog; do not auto-confirm. This is not a multi-operation atomic transaction.
5. Explicitly save to a new reviewed JMX path, reopen, and use bounded authorized synthetic playback. HTTP 200 alone is not business success.

Example, using the actual current group path and observed guard values (placeholders):

```json
{
  "element_type": "TransactionController",
  "parent_id": "Test Plan/Thread Group",
  "name": "TXN_01_Authenticate",
  "config": {"TransactionController.parent": true},
  "expected_instance_id": "<from current snapshot>",
  "expected_revision": 12
}
```

Use `add_element` for HTTP requests, Response Assertions and native extractors, then `set_property_list` for complete assertion patterns and `set_structured_property_list` for parameters/headers. The test authors two transactions directly in native JMeter, not by generating and loading the JMX from scratch.

![Actual native GUI after explicit save and reopen](../media/v0.14/native-gui-live-authoring.png)

Verified parent sample hierarchy, two native requests, response and business assertions, boundary token extraction, scalar/structured and string-list editing, toggle and rename, concurrent stale-write rejection, original file unchanged before save, save/reopen, fresh native replay and HTTP-200 business-error negative control. Native post-processors run before assertions regardless of visual sibling order.

Still pending: native GUI destructive move/delete/import approval lifecycle, broader correlation profiles, normal Quit and wider JMeter versions. No production targets are tested.

For multiple journeys in one plan, use [same-plan workflows](MULTI_GROUP_PLAN.md). For a limited automatic two-session scan and reviewed apply, see [live GUI differential correlation](GUI_CORRELATION.md).

## Reproduce

```sh
python3 tests/labs/gui_authoring_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar "$PLUGIN_JAR" --java-home "$JAVA_HOME"
```

On macOS optionally provide new `--schema-output` and `--screenshot` paths; capture requires OS screen permission and only selects the owned fixture window. Do not publish unredacted title paths. [Evidence and actual screenshot](../../evidence/macos-gui-authoring-2026-12-27.md).
