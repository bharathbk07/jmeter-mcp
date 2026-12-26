# MCP tool reference

The following 25 tools were discovered from the actual patched standalone server. Availability is not equivalent to end-to-end validation. Most tools are inherited from Feather Wand; only `get_runtime_info` is newly implemented here. Consult `tools/list` for the exact live schemas.

| Tool | Required inputs |
| --- | --- |
| `get_tree_state` | None |
| `get_element_config` | `element_id` |
| `get_element_children` | `element_id` |
| `get_element_schema` | `element_type` |
| `list_java_sampler_clients` | None |
| `add_element` | `element_type`, `parent_id` |
| `update_element_property` | `element_id`, `property`, `value`, `expected_instance_id`, `expected_revision` (standalone) |
| `set_property_list` | `element_id`, `property`, `values` |
| `set_structured_property_list` | `element_id`, `property`, `entries` |
| `delete_element` | `element_id` |
| `toggle_element` | `element_id`, `enabled` |
| `move_element` | `element_id`, `new_parent_id` |
| `duplicate_element` | `element_id` |
| `rename_element` | `element_id`, `new_name` |
| `reorder_element` | `element_id`, `new_index` |
| `run_test` | None |
| `stop_test` | None |
| `get_test_results` | None |
| `save_plan` | `expected_instance_id`, `expected_revision` (standalone) |
| `open_plan` | `file_path` |
| `import_plan_content` | `jmx_content` |
| `find_correlation_candidates` | None |
| `apply_correlation` | None |
| `parameterize_values` | `element_id` |
| `get_runtime_info` | None |

See the [upstream documentation](https://github.com/QAInsights/jmeter-ai/tree/v4.1.1/docs) for inherited behavior. Approval-dependent actions must not be retried after denial.

## Revision checks (standalone)

The two guarded tools require the exact identity and revision from `get_runtime_info`. A stale response is an instruction to review the current tree, not to auto-retry. GUI mode and other mutations are not yet qualified.
