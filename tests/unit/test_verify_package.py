import hashlib
import pathlib
import tempfile
import unittest
from installer.verify_package import verify


class InstallerChecksumTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.package = pathlib.Path(self.temp.name) / "JMeter-MCP-0.14.0-windows-x64.exe"
        self.package.write_bytes(b"synthetic test fixture")
        self.checksum = self.package.with_name(self.package.name + ".sha256")
        self.digest = hashlib.sha256(self.package.read_bytes()).hexdigest()
        self.checksum.write_text(f"{self.digest}  {self.package.name}\n")

    def test_matches(self):
        self.assertEqual(verify(self.package), self.digest)

    def test_tampered_installer(self):
        self.package.write_bytes(b"modified")
        with self.assertRaisesRegex(ValueError, "mismatch"):
            verify(self.package)

    def test_wrong_name(self):
        self.checksum.write_text(f"{self.digest}  other.exe\n")
        with self.assertRaisesRegex(ValueError, "exact installer"):
            verify(self.package)

    def test_missing_checksum(self):
        self.checksum.unlink()
        with self.assertRaisesRegex(ValueError, "regular local"):
            verify(self.package)

    def test_multiple_entries(self):
        self.checksum.write_text(self.checksum.read_text() * 2)
        with self.assertRaises(ValueError):
            verify(self.package)


if __name__ == "__main__":
    unittest.main()
