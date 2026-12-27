"""Verify a desktop installer against its adjacent SHA-256 sidecar.

A checksum detects corruption, not authenticity; follow OS trust policy.
"""
import argparse
import hashlib
import pathlib
import re

PACKAGE_NAME = re.compile(r"JMeter-MCP-0\.14\.0-(?:macos-arm64\.dmg|windows-x64\.exe)")


def verify(package: pathlib.Path) -> str:
    if not PACKAGE_NAME.fullmatch(package.name):
        raise ValueError("Unexpected desktop installer filename")
    checksum = package.with_name(package.name + ".sha256")
    if any(p.is_symlink() or not p.is_file() for p in (package, checksum)):
        raise ValueError("Installer and checksum must be regular local files")
    if checksum.stat().st_size > 256:
        raise ValueError("Invalid checksum file size")
    match = re.fullmatch(r"([0-9a-f]{64})  " + re.escape(package.name) + r"\n?", checksum.read_text(encoding="ascii"))
    if not match:
        raise ValueError("Checksum must name this exact installer")
    with package.open("rb") as stream:
        actual = hashlib.file_digest(stream, "sha256").hexdigest()
    if actual != match.group(1):
        raise ValueError("Installer checksum mismatch")
    return actual


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("package", type=pathlib.Path)
    args = parser.parse_args()
    try:
        print(f"Verified SHA-256: {verify(args.package)}  {args.package.name}")
    except (OSError, ValueError) as exc:
        parser.exit(1, f"Verification failed: {exc}\n")


if __name__ == "__main__":
    main()
