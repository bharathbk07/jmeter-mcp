# Live GUI differential correlation

Use this source follow-up when an open native JMeter script was recorded with an old session value and the next request fails. It discovers changing response values without copying the real tokens into MCP responses.

## Supported profile

- JMeter 5.6.3, Java 21, embedded GUI mode and current source build. Check `get_runtime_info.guiCorrelationApplySupported`, `guiCorrelationSessions=2`, and `guiCorrelationIsolatedJvm=true`. Older installers do not contain this follow-up.
- One normal Thread Group with named parent Transaction Controllers, unique HTTP-request labels, a response or business assertion under every request and finite configured workload (at most 30 potential HTTP requests for this probe).
- Explicit operator-authorized HTTP loopback origin, for example start JMeter with `-Djmeter.mcp.run.allowed_origin=http://127.0.0.1:8080` in JVM_ARGS. Use the exact port of your disposable local fixture. No arbitrary production endpoints, scripts, CSV, redirects or embedded downloads.
- Top-level JSON string fields, same exact case as one literal query/form argument in a later request. Ambiguous producers, multiple consumers, unchanged fields, existing variables, nested JSON, raw bodies and unsupported structures are excluded. The scan is a candidate finder, not proof of business necessity.

## Steps

1. Ask the assistant to inspect the open plan with `get_tree_state(include_revision=true)`. Use that instance and revision for the next call.
2. Call `find_correlation_candidates` with `expected_instance_id` and `expected_revision`. The normal GUI confirmation is required before two fresh one-user, one-iteration native replays execute in a separate child JVM. They do not edit or save the open tree. A deadline and `stop_test` bound the probe.
3. Review the candidate's producer, exact JSON field, consumer and suggested variable. Raw sampled values are not returned. A zero-candidate response means the supported profile found no unambiguous changing field; do not invent an extractor.
4. Call `apply_correlation` with the latest `scan_id`, one `candidate_ids` entry, and the current instance/revision. Confirm the native dialog. A fresh scan invalidates previous IDs; an intervening GUI edit invalidates the scan.
5. Inspect the tree: the producer owns a native JSON Extractor, alongside its assertion; the consumer argument uses the resulting `${variable}`. The original JMX file is untouched until explicit save.
6. Save to a reviewed path, replay with a fresh authorized session, and verify business assertions, not only HTTP 200. Parent sample flags are unchanged.

![Native JMeter tree after applying the detected session field](../media/v0.14/native-gui-differential-correlation.png)

## Reproduce

```sh
python3 tests/labs/gui_correlation_lab.py --jmeter-home "$JMETER_HOME" \
  --plugin-jar "$PLUGIN_JAR" --java-home "$JAVA_HOME"
```

The default disposable native GUI test uses a **test-only** injected gate to exercise approval and denial; it is not compiled into the packaged plugin. Add `--manual` to exercise the normal native approval dialogs yourself. Review only the named synthetic fixture. See [measured evidence](../../evidence/macos-gui-correlation-2026-12-27.md). The actual production dialog lifecycle is not claimed as independently qualified by the fixture test.
