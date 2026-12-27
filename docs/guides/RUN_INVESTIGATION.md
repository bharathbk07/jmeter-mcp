# Managed run preflight and investigation — development stage 4

The four new tools are read-only. Use the existing exact-review and native approval tools for execution. Managed execution is currently the existing bounded localhost single-group profile, not general external load authorization or fully managed multi-group orchestration.

- `preflight_run(plan_file,plan_sha256,data_file?,unique_key_column?)` checks exact reviewed saved JMX, configured authorized managed origin and existing strict managed profile, required data, and minimum workspace disk space. Owner JVM memory/CPU snapshot included. No network probe or test execution. A pass supports reviewing the bounded managed preview only.
- `get_failed_samples(jtl_file,max_rows?,exclude_labels?)` uses actual completed CSV JTL, returns bounded failed rows, response code, timestamp, duration and classification; notes if failureMessage was recorded. It redacts all raw messages, credentials and payload. HTTP 2xx failed samples may provide business assertion evidence. Exclude parent transaction labels when analyzing HTTP rows.
- `get_run_history(history_root?,limit?)` lists metadata from new private managed-run manifest files: exact run ID, plan digest, timestamp, observed state, business pass signal and native JTL location if present. History survives client reconnection/restart in its run directory; older runs without manifest not inferred. A recorded running state is not live-verified after a process loss—use current exact run status for live control.
- `analyze_generator_health(status_file?)` reads actual current owner JVM or recorded managed child CPU/heap/thread count/GC snapshot. Flags are simple pressure hints; do not interpret cumulative GC as a per-second rate or attribute application latency to generator saturation without time-aligned evidence.

[Actual native managed run evidence](../../evidence/macos-run-investigation-2026-12-28.md).
