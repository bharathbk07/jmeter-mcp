# Windows x64 native desktop installer qualification — 2026-12-27

Native GitHub Actions Windows 2025 runner, exact installer source commit 8e984971b5fc180d96de23253bec8107531144d4. [Job](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52105095476/job/161114906866). Build, native authenticated GUI smoke and artifact upload all succeeded.

Observed smoke output (safe fields only):

```json
{
  "platform": "Windows",
  "arch": "AMD64",
  "JMeter": "5.6.3",
  "javaFeature": 21,
  "bridge": "0.14.0",
  "tools": 60,
  "authenticatedGui": true,
  "spaceInPath": true
}
```

Native per-user setup EXE: JMeter-MCP-0.14.0-windows-x64.exe. SHA-256 from the completed build: 1642719e281d11263a55578efa8e9dd6eed7ed1b608ee92b3f21fce5b490dcab. [Download artifact](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52105095476/artifacts/17974632755) (GitHub sign-in; expires 2027-01-10). The ZIP contains the native executable and checksum. Native app-image launcher was executed in a disposable workspace with spaces; get_runtime_info provided the actual native embedded JMeter mode and all 60 advertised tools.

This is **not** independent qualification of the EXE installer/uninstaller, trusted Authenticode signing, Windows local TLS worker adapter, or production workload. No external test target or live Dynatrace tenant was contacted. Source-based setup remains available if organizational policy blocks unsigned binaries.
