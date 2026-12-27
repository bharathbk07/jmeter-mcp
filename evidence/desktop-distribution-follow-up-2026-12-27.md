# Installer distribution follow-up — 2026-12-27

Mac local checkout, Apple Silicon. Verified the two existing downloaded artifacts using the new source verifier; no binaries changed.

- Five synthetic unit tests: valid digest, tampered installer, wrong filename, missing sidecar and multiple entries; all passed.
- Mac local DMG: SHA-256 `a299cd8213947944c7feed3840ead4820ecabb02f1ac5673d2080988dc852da2`.
- Windows x64 EXE: SHA-256 `1642719e281d11263a55578efa8e9dd6eed7ed1b608ee92b3f21fce5b490dcab`.
- Fresh launch of the installed Mac app from an isolated data directory with spaces, using the hardened smoke harness: authenticated embedded GUI, JMeter 5.6.3, Java 21, bridge 0.14.0, exact 60-tool manifest match.
- CI now uploads an installer only after regression tests, native GUI app-image smoke and package checksum verification succeed. New workflow build results are distinct from the prior [verified Windows](windows-desktop-installer-2026-12-27.md) and [Mac](macos-desktop-installer-2026-12-27.md) runs.
- Windows EXE setup/uninstall and signing remain unqualified. No user plans, tokens, external targets or tenant data were used.
