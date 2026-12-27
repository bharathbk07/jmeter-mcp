# Native API authoring (v0.14)

**When to use this:** you have an API specification or collection but no JMeter test plan.

**What you need:** a supported local OpenAPI or Postman file, an authorized target and a private MCP workspace. Decide what each business transaction is named and which HTTP/business responses are expected.

**What you get:** a new native JMX draft, not an automatically running test. First preview the source, then select operations, then review and explicitly execute the saved plan.

Use supported local [OpenAPI 3.0](https://spec.openapis.org/oas/v3.0.3) JSON/YAML or [Postman v2.1 collections](https://schema.postman.com/collection/v2.1.0). The OpenAPI path reuses the pinned Feather Wand parser; the Postman path reads nested folders without executing source scripts. No source host is contacted.

1. Call `preview_api_definition` with the scoped local `source_file` and `source_kind` (exact lower-case openapi or postman as advertised by tools/list). Review stable operation indexes, paths, HTTP methods, declared/example status codes, field names, body modes and omitted credential/script counts. Retain the returned source SHA-256.
2. Call `convert_api_definition_to_jmx` with the same source, exact `source_sha256`, explicit reviewed `target_origin`, new `output_jmx` and ordered `steps`. Each step requires `request_index`, `transaction_name` and `expected_status`. Optional `sampler_name`, `path_values`, `bindings`, `extractors` and `business_assertions` are explicit decisions. Set `include_payloads: true` only for reviewed JSON/form imports.
3. Example step (replace indexes and JSON paths with those observed in your reviewed source):

```json
{"request_index":1,"transaction_name":"TXN_01_Authenticate","expected_status":201,"bindings":[{"location":"json","field":"/username","variable":"user_id"},{"location":"json","field":"/password","variable":"password"}],"extractors":[{"variable":"api_session","json_path":"$.sessionToken"}],"business_assertions":[{"json_path":"$.ok","expected":"true"}]}
```

A later step may bind a query/form field or JSON string to `api_session`. An explicit `path_values` mapping supplies safe literal segments only. The generated tree is Test Plan → Thread Group → contiguous named Transaction Controller (Generate parent sample=true) → HTTP requests → sibling native response assertions and extractors. Native post-processors run before assertions. Explicit expected error status uses native AssumeSuccess plus an exact status assertion, not blanket error suppression.

4. Review the new private native JMX and required input variables. Use [managed CSV staging](MANAGED_CSV_DATA.md) for authorized test data, then explicitly preview and approve local managed playback. No automatic test run takes place.

## Scope and limitations

The source origin is replaced by the reviewed target; saved Postman auth, scripts and arbitrary headers are excluded. Sensitive known literals are replaced with placeholders; review all remaining content before saving or sharing. Supported bindings are query/form fields and simple JSON string pointers; not arbitrary JSON escaping, dynamic paths, multipart, XML, GraphQL, mixed query/body or auth negotiation. Source digest changes, unsafe path bindings and unsupported declared statuses fail before output. Managed replay retains its separate bounded local execution policy.

See [macOS qualification](../../evidence/macos-api-authoring-2026-12-27.md).

![Actual generated native API tree](../media/v0.14/native-gui-api-tree.png)

![Actual native API managed-run statistics](../media/v0.14/native-api-statistics.png)

**Current v0.14 checkpoint:** [qualification, screenshots and measured results](../project/QUALIFICATION.md).
