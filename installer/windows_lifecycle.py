"""Install the actual EXE, launch normally, uninstall, and check data retention.

This destructive package test is deliberately restricted to a fresh GitHub-
hosted Windows runner, not developer or user PCs. Fails on preexisting paths.
OpenJDK 21 WindowsHelper.createExePackageHandlers specifies /qn /norestart
for install and the literal uninstall argument for the EXE wrapper.
"""
import argparse
import json
import os
import pathlib
import platform
import socket
import subprocess
import sys
import time

from smoke_installer import smoke
from verify_package import verify


def execute(package, args):
    result = subprocess.run([str(package), *args], timeout=300)
    if result.returncode != 0:
        raise RuntimeError(f"Installer operation {args[0]} failed: {result.returncode}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("package", type=pathlib.Path)
    args = parser.parse_args()
    if (platform.system() != "Windows" or os.environ.get("GITHUB_ACTIONS") != "true"
            or os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted"):
        raise RuntimeError("Run only on a disposable GitHub-hosted Windows runner")
    package = args.package.resolve()
    verify(package)
    local = pathlib.Path(os.environ["LOCALAPPDATA"])
    installed = local / "JMeter MCP Program"
    data = local / "JMeter MCP"
    if installed.exists() or data.exists():
        raise RuntimeError("Refusing to touch an existing installation or workspace")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 7414))
    # Test the actual EXE using the supported jpackage wrapper operations.
    execute(package, ["/qn", "/norestart"])
    if not (installed / "JMeter MCP.exe").is_file():
        raise RuntimeError("Expected separately installed executable missing")
    try:
        result = smoke(installed, data, default_launch=True)
        # Test the actual installed console companion, not just the image.
        subprocess.run([sys.executable,str(pathlib.Path(__file__).with_name("bridge_smoke.py")),"--image",str(installed)],check=True,timeout=240)
        marker = data / "workspace" / "installer-retention-fixture.txt"
        payload = "synthetic workspace retention fixture"
        marker.write_text(payload, encoding="utf-8")
        if not (data / "settings.properties").is_file():
            raise RuntimeError("Default settings not created")
    finally:
        # Smoke finished or failed; uninstall only the just-installed package.
        execute(package, ["uninstall"])
    for _ in range(20):
        if not (installed / "JMeter MCP.exe").exists():
            break
        time.sleep(1)
    else:
        raise RuntimeError("Installed launcher remains after uninstall")
    if marker.read_text(encoding="utf-8") != payload or not (data / "settings.properties").is_file():
        raise RuntimeError("Uninstall removed or modified the user workspace")
    print(json.dumps({**result, "actualExeInstall": True,
                      "actualExeUninstall": True, "separateProgramAndData": True,
                      "workspaceRetained": True, "installedStdioBridge": True}, indent=2), flush=True)


if __name__ == "__main__":
    main()
