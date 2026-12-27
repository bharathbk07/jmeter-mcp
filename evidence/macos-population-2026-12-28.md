# Native population and test-data preflight — 28 December 2026

v0.16 development backend SHA-256 `fe1239a9c47a8591fd08e5c67c93ed8b4ac041a8b244aa891e57e9bd160d264c` on Apple Silicon / native JMeter 5.6.3 / Corretto 21.

- Actual packaged MCP: 72 discovered tools. CSV with four quoted Unicode/multiline rows validated; duplicate identity, blank required row, missing mapping and insufficient capacity correctly failed; no raw values returned.
- Preview 70/30 VUs from 10 aggregate yielded 7/3; 20 target TPS at one-second cycles estimated 14/6. Incomplete group list and stale preview refused; original JMX byte-identical and no traffic during preview.
- Reviewed new native JMX draft applied scheduler, users, and ramp as expected. Actual localhost CLI test measured distinct native thread names 7 and 3 across the two groups; all recorded samples passed and server observed 55/24 requests. This is bounded synthetic evidence, not an achieved TPS benchmark.
