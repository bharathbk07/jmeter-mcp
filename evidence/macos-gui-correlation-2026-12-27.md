# Native live GUI differential correlation — 27 December 2026

Apple Silicon macOS, JMeter 5.6.3, Java 21, Feather Wand 4.1.1, bridge 0.14.0. Experimental source follow-up JAR SHA-256 `d708cc6bd227cdc5783a4322d298cd10f6459a737e89ce6fff44dc6595fd805b`. Test runs used a disposable authentic Swing JMeter window, explicit loopback synthetic API, separate native probe JVM, and a fixture-only test confirmation gate. The packaged server retains its production Swing gate; the manual dialog lifecycle is unverified here.

| Check | Observed |
|---|---|
| Denied scan | Error, no HTTP traffic or native tree change |
| Two sessions | 4 actual HTTP calls; distinct generated session IDs |
| Candidate | Exactly one `sessionId` producer/consumer; unused nonce excluded; no raw token returned |
| Scan | GUI snapshot and source JMX SHA unchanged |
| Denied apply | Native tree unchanged |
| Cancellation | Active isolated child cancelled; no result or GUI change |
| Superseded scan | Rejected, plan unchanged |
| Edited revision | Rejected, plan unchanged |
| Approved latest selection | Exactly one native JSON extractor and updated argument; save explicit |
| Saved native plan | Two parent controllers, Generate parent sample preserved, one extractor |
| Fresh native replay | 2 HTTP requests + 2 parent rows, all 4 passed; server observed exact fresh token consumption |
| Regression | 7 unit tests, standalone package approval/correlation, live GUI authoring, native save/reopen and HTTP 200 business-error negative passed |

![Owned native JMeter fixture window after save](../docs/media/v0.14/native-gui-differential-correlation.png)

Screenshot was captured from the actual fixture process only; title path cropped. [Guide](../docs/guides/GUI_CORRELATION.md), [acceptance lab](../tests/labs/gui_correlation_lab.py), [live GUI schema](../docs/tools-v0.14.json).

No real credentials, remote endpoint, performance capacity claim, production installation or broad multi-thread-group correlation qualification.
