"""Synthetic archive tests; do not substitute for actual packaged runtime tests."""

import sys as _sys, pathlib as _pathlib
_sys.path.insert(0, str(_pathlib.Path(__file__).resolve().parents[2] / "scripts"))
import pathlib,tempfile,unittest,warnings,zipfile
from package_plugin import inspect_upstream,DAEMON,META,NOTICE,write_entry,sha256
class ArchiveTests(unittest.TestCase):
    def fake(self,p,extras=(),manifest=b'Manifest-Version: 1.0\r\n\r\n'):
        with warnings.catch_warnings():
            warnings.simplefilter('ignore',UserWarning)
            with zipfile.ZipFile(p,'w') as z:
                z.writestr('META-INF/MANIFEST.MF',manifest);z.writestr(DAEMON,b'fixture');
                for n,b in extras:z.writestr(n,b)
    def test_guardrails(self):
        with tempfile.TemporaryDirectory() as t:
            p=pathlib.Path(t)/'input.jar';self.fake(p)
            with zipfile.ZipFile(p) as z:self.assertIn(DAEMON,inspect_upstream(z))
            for entries,manifest in [((('META-INF/TEST.SF',b'x'),),b'Manifest-Version: 1.0\r\n\r\n'),(((DAEMON,b'duplicate'),),b'Manifest-Version: 1.0\r\n\r\n'),((),b'Manifest-Version: 1.0\r\nSHA-256-Digest: fake\r\n\r\n'),(((META,b'other'),),b'Manifest-Version: 1.0\r\n\r\n')]:
                self.fake(p,entries,manifest)
                with zipfile.ZipFile(p) as z,self.assertRaises(ValueError):inspect_upstream(z)
    def test_deterministic_writing(self):
        with tempfile.TemporaryDirectory() as t:
            paths=[pathlib.Path(t)/f'{i}.jar' for i in range(2)]
            for p in paths:
                with zipfile.ZipFile(p,'w') as z:write_entry(z,'META-INF/MANIFEST.MF',b'Manifest-Version: 1.0\r\n\r\n');write_entry(z,'fixture.class',b'abc')
            self.assertEqual(sha256(paths[0]),sha256(paths[1]))
if __name__=='__main__':unittest.main()
