# One-command native desktop MCP bridge — 27 December 2026

Experimental installer metadata 1.14.2. Apple Silicon macOS, stock JMeter 5.6.3, Java 21, Feather Wand 4.1.1, bridge 0.14.0. The bundled stdio launcher is a separate executable inside the **same** desktop application and uses the verified native overlay JAR SHA-256 `1e22cf3d56ae90f8eaeb0802e258ef0fba8c1b6d8b5f96ea56496923814ec949`.

| Test | Observed |
| --- | --- |
| Generated config | Exact executable command, no token, URL, interpreter or args |
| Cold launch | Actual isolated native GUI started from the packaged companion |
| Stale endpoint negative | Preexisting fake connection never contacted |
| Concurrent start | Two simultaneous MCP clients, one shared native instance, exact 60 tools |
| Same plan | One harmless native fixture thread group added through the first client, visible through the second |
| Stale revision | Rejected, no stale fixture group created |
| Disconnect | Client EOF left native GUI and unsaved fixture live |
| Reconnect | Fresh client saw same instance and unsaved fixture |
| Closed GUI | Existing bridge returned error rather than silently reconnecting; fresh client started new native instance |
| Existing installed GUI | Separate no-argument source candidate reused user's already-open GUI without edits; exit left it running |
| Regression | Native packaged authenticated GUI smoke and 7 unit tests passed |

The tests use a disposable local data directory and do not execute a test plan. Protected calls still go through the existing native JMeter approval mechanism; no automatic approval or separate approval subscriber is implemented. The packaged bridge does not create a detached standalone plan. No Windows claim is made until the hosted native bridge/lifecycle jobs complete; independent Windows customer machines and Codex UI behavior after installing still need verification.

[Executable setup](../docs/setup/ONE_COMMAND_MCP.md) · [Smoke lab](../installer/bridge_smoke.py).
