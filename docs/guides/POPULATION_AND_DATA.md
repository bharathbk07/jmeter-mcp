# Test data and population planner — development stage 3

Three added tools work on scoped local CSV and saved JMX; no execution is implicit.

- `validate_test_data(csv_file, required_variables, unique_key_columns?, required_records)`: strict UTF-8 header CSV, quoted records, column mapping, count of blank required rows, composite identity duplicates and usable records versus declared required capacity. No data values returned. Supply unique key columns when records must be unique; do not infer uniqueness when omitted.
- `preview_population_plan`: review every enabled native standard Thread Group by digest-bound node ID. Supply each group's weight_pct, entire measured iteration duration, additional think seconds, pacing seconds/mode and transaction count per iteration. Choose precisely one basis:
  - users: aggregate total_users; largest-remainder split, sum exact. 10 users split 70/30 produces 7/3.
  - tps: aggregate target_tps and TPS weights; ceil the users needed per group using measured cycle length. 20 TPS, 70/30, 1 second per 1-transaction iteration gives 14/6.
- `apply_population_plan`: exact source/preview digest and new JMX path. Writes a native scheduled Thread Group draft with approved users/ramp/duration and looping. Duration includes ramp. Does not modify existing timers or promise achieved TPS. Inspect actual pacing; measured full cycle contains timings already included, so do not double-count think time.

Native runtime with authorized localhost confirmed 7 and 3 distinct VUs for two groups. Request counts were 55/24 for the bounded fixture, not proof of fixed TPS or 70/30 request ratio. Concurrent native groups and actual load must be verified in a controlled run. Per-worker group allocation is part of [central distributed control](../project/CENTRAL_DISTRIBUTED_CONTROL.md).
