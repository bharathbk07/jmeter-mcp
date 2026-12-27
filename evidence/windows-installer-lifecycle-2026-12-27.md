# Windows installer 1.14.1 lifecycle — actual CI evidence

Source commit `4bfb20da6bb6f8802cf9bc24cfbdade71546193b`.
[Complete native CI run](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136).
Both jobs succeeded. The first nested installation-path candidate failed WiX linking before installation; the corrected distinct single-level program directory passed.

## Windows x64

[Native Windows 2025 job](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/job/161181459939) passed regression tests, package build, authenticated app-image smoke, package checksum, real EXE install, default GUI launch and uninstall, and artifact upload.

Observed safe fields from the actual lifecycle log:

```json
{
  "JMeter": "5.6.3",
  "javaFeature": 21,
  "bridge": "0.14.0",
  "tools": 60,
  "authenticatedGui": true,
  "defaultLaunch": true,
  "actualExeInstall": true,
  "actualExeUninstall": true,
  "separateProgramAndData": true,
  "workspaceRetained": true
}
```

[Windows EXE artifact](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982838384) SHA-256:
`8b18e263a5c29ea63fc585414203168c4b15c7adb0a076d308881d2855658c33`.
Verified from actual CI job output. The program lives separately from the runtime data folder; an explicit synthetic workspace marker and settings survived the actual uninstall.

## Mac ARM64

[Native Mac job](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/job/161181459671): regression tests, package build, authenticated 60-tool native app-image smoke and checksum passed. [Mac artifact](https://github.com/bharathbk07/jmeter-mcp/actions/runs/52125965136/artifacts/17982806267) SHA-256: `54302df7d6fc8dae5b822769aa33499ace43b1b7d0c651ab314ae2580e2a019f`.

Both workflow artifacts expire January 10, 2027. No independent physical Windows PC, signing/notarization, normal menu Quit, production load or external tenant qualification is claimed. Earlier Windows EXEs should not be used for installation due to possible workspace/program location overlap. No actual private customer data was involved.
