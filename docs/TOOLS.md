# MCP tool reference

The following 25 tools were discovered from the actual patched standalone server. Availability is not equivalent to end-to-end validation. Most tools are inherited from Feather Wand; only `get_runtime_info` is newly implemented here. Consult `tools/list` for the exact live schemas.

| Tool | Required inputs |
| --- | --- |
| `get_tree_state` | None |
| `get_element_config` | `element_id` |
| `get_element_children` | `element_id` |
| `get_element_schema` | `element_type` |
| `list_java_sampler_clients` | None |
| `add_element` | `element_type`, `parent_id`, `expected_instance_id`, `expected_revision` (standalone) |
| `update_element_property` | `element_id`, `property`, `value`, `expected_instance_id`, `expected_revision` (standalone) |
| `set_property_list` | `element_id`, `property`, `values`, `expected_instance_id`, `expected_revision` (standalone) |
| `set_structured_property_list` | `element_id`, `property`, `entries`, `expected_instance_id`, `expected_revision` (standalone) |
| `delete_element` | `element_id`, `expected_instance_id`, `expected_revision` (standalone) |
| `toggle_element` | `element_id`, `enabled`, `expected_instance_id`, `expected_revision` (standalone) |
| `move_element` | `element_id`, `new_parent_id`, `expected_instance_id`, `expected_revision` (standalone) |
| `duplicate_element` | `element_id`, `expected_instance_id`, `expected_revision` (standalone) |
| `rename_element` | `element_id`, `new_name`, `expected_instance_id`, `expected_revision` (standalone) |
| `reorder_element` | `element_id`, `new_index`, `expected_instance_id`, `expected_revision` (standalone) |
| `run_test` | None |
| `stop_test` | None |
| `get_test_results` | None |
| `save_plan` | `expected_instance_id`, `expected_revision` (standalone) |
| `open_plan` | `file_path`, `expected_instance_id`, `expected_revision` (standalone) |
| `import_plan_content` | `jmx_content`, `expected_instance_id`, `expected_revision` (standalone) |
| `find_correlation_candidates` | None |
| `apply_correlation` | `scan_id`, candidate selection, `expected_instance_id`, `expected_revision` (standalone) |
| `parameterize_values` | `element_id`; apply with `values` also requires `expected_instance_id`, `expected_revision` (standalone) |
| `get_runtime_info` | None |

See the [upstream documentation](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1/docs) for inherited behavior. Approval-dependent actions must not be retried after denial.

## Revision checks (standalone)

The thirteen core edit/save/replace tools and `apply_correlation` require the exact identity and revision from `get_runtime_info`. A stale response is an instruction to review the current tree, not to auto-retry. Parameterization preview is read-only; apply also requires instance/revision. v0.7 includes GUI revision guards; rename, stale rejection and explicit save were exercised on macOS. Other GUI edits still require qualification. See [engineering tools](ENGINEERING_TOOLS.md).

External standalone destructive confirmation expires (default 30 seconds); always review the exact action in a trusted authenticated client and do not replay an expired confirmation. `get_runtime_info` advertises `externalDestructiveApprovalRequired` and `approvalTimeoutSeconds`.

`find_correlation_candidates` executes a single-thread single-loop probe, so use only an authorized local/test target. The standalone response includes `scanId`, `planRevision` and candidates. An apply requires the matching `scan_id`; a later scan or plan edit invalidates prior selections. Always replay a fresh session and check business assertions; this is not a general differential detector.
