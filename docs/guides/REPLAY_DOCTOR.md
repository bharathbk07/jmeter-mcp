# Replay Doctor — development stage 2

Use only saved scoped JMX and completed local CSV JTL. The three new tools are read-only. They never start traffic or mutate a plan. For an actual fresh replay, use reviewed existing managed-run tools and business assertions.

- `trace_variable_dependencies(plan_file, include_variable_names=false)`: structural producer/consumer graph for native CSV/User Defined Variables and extractors such as JSON, regex and boundary. Identifiers are hidden by default; explicit opt-in returns identifiers, not values. Relations distinguish plausible earlier same-thread-group candidates, configuration scope, later/same-sampler extractors and different thread groups. Conditional paths, nested reuse, Groovy/functions and actual runtime order are uncertain. Review every candidate.
- `diagnose_replay_failure(jtl_file, exclude_labels?, max_failures?)`: earliest observed failed sample per thread, with elapsed time, HTTP code and bounded classification. Exclude exact parent transaction labels to focus on HTTP requests. HTTP 2xx with failed sample is a possible business assertion failure, not necessarily the specific cause. No response-body evidence is invented; if the test did not record it the tool cannot recover it.
- `validate_correlation_replay(baseline_jtl, baseline_sha256, candidate_jtl, candidate_sha256, required_business_labels, min_samples_per_label)`: compares completed, exact-digest result sets and checks equal populations, minimum records, expected labels and zero candidate failures at reviewed business labels. The user must confirm the candidate was an actual fresh run with comparable inputs and meaningful assertions. This is evidence of observed improvement, not proof of causal isolation.

Actual fixture: native login issued independent changing session tokens. Baseline used a stale literal and HTTP 200 business assertion failed; candidate native JSON extractor plus variable passed a fresh independent native replay. The tools confirmed earlier producer and matched-label improvement without another request.

[Evidence](../../evidence/macos-replay-doctor-2026-12-28.md)
