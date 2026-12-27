"""Authenticate to native JMeter launched from a packaged GUI.

Regular app-image smoke uses isolated temp data. The lifecycle test may call
smoke() with the real default data directory on a disposable hosted runner.
"""
import argparse
import json
import os
import pathlib
import platform
import signal
import subprocess
import sys
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from compatibility import check, CompatibilityError


def smoke(image: pathlib.Path, data: pathlib.Path, *, default_launch=False):
    windows = platform.system() == "Windows"
    executable = image / ("JMeter MCP.exe" if windows else "Contents/MacOS/JMeter MCP")
    if not executable.is_file():
        raise FileNotFoundError("Native launcher missing")
    if default_launch:
        if not windows or os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted":
            raise RuntimeError("Default-data smoke is limited to disposable hosted Windows CI")
        expected_data = pathlib.Path(os.environ["LOCALAPPDATA"]) / "JMeter MCP"
        if data != expected_data or data.exists():
            raise RuntimeError("Refusing to use existing user data")
    expected = {x["name"] for x in json.loads((ROOT / "docs/tools-v0.14.json").read_text(encoding="utf-8"))}
    if len(expected) != 60:
        raise RuntimeError("Unexpected documented tool count")
    cmd = [str(executable.resolve())]
    if not default_launch:
        cmd += ["--smoke-data-dir", str(data)]
    proc = subprocess.Popen(cmd, start_new_session=not windows,
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        deadline = time.monotonic() + 90
        while time.monotonic() < deadline:
            if proc.poll() is not None:
                raise RuntimeError("Native launcher exited prematurely")
            try:
                text = (data / "connection.txt").read_text(encoding="utf-8")
                url = next(x.split(": ", 1)[1] for x in text.splitlines()
                           if x.startswith("Endpoint: "))
                if default_launch and url != "http://127.0.0.1:7414/mcp":
                    raise RuntimeError("Unexpected default endpoint")
                tokenfile = data / "private-home/.jmeter-ai/mcp-token"
                info = check(url, tokenfile.read_text().strip(), "embedded-gui")
                if info["bridgeVersion"] != "0.14.0" or set(info["tools"]) != expected:
                    raise RuntimeError("Packaged tools differ from documented manifest")
                result = {"platform": platform.system(), "arch": platform.machine(),
                          "JMeter": info["jmeterVersion"], "javaFeature": info["javaFeature"],
                          "bridge": info["bridgeVersion"], "tools": len(info["tools"]),
                          "authenticatedGui": True, "spaceInPath": " " in str(data),
                          "defaultLaunch": default_launch}
                print(json.dumps(result, indent=2), flush=True)
                return result
            except (OSError, ValueError, KeyError, StopIteration, CompatibilityError):
                time.sleep(1)
        raise RuntimeError("Packaged GUI endpoint did not become ready")
    finally:
        if windows:
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        else:
            try:
                os.killpg(proc.pid, signal.SIGTERM)
            except ProcessLookupError:
                pass
        try:
            proc.wait(timeout=20)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=10)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--image", type=pathlib.Path, required=True)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="jmeter-mcp app smoke ") as td:
        smoke(args.image, pathlib.Path(td) / "private data")


if __name__ == "__main__":
    main()
