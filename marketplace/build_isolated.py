#!/usr/bin/env python3
"""Build the independent GUI plugin prototype; keeps the existing published JAR untouched."""
import argparse, hashlib, pathlib, subprocess, tempfile, zipfile, sys
BASE=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(BASE/'scripts'))
from package_plugin import write_entry, jmeter_version
from run_standalone import validate_artifact
def sha(path):
    with path.open('rb') as r:return hashlib.file_digest(r,'sha256').hexdigest()
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--backend',type=pathlib.Path,required=True)
    p.add_argument('--jmeter-home',type=pathlib.Path,required=True)
    p.add_argument('--javac',required=True)
    p.add_argument('--output',type=pathlib.Path,required=True)
    a=p.parse_args();backend=a.backend.resolve();jm=a.jmeter_home.resolve()
    assert jmeter_version(jm)=='5.6.3'
    with zipfile.ZipFile(backend) as z:
        assert z.testzip() is None
        assert 'org/qainsights/jmeter/ai/gui/AiMenuCreator.class' in z.namelist()
        assert z.read('META-INF/jmeter-mcp-foundation.properties').startswith(b'artifact=jmeter-mcp-foundation-experimental')
    digest=validate_artifact(backend);output=a.output.resolve()
    if output.exists():raise FileExistsError(output)
    output.parent.mkdir(parents=True,exist_ok=True)
    marker='io.github.bharathbk07.jmetermcp.gui.McpMenuCreator'
    with tempfile.TemporaryDirectory(prefix='marketplace-wrapper-') as tmp:
        classes=pathlib.Path(tmp)
        subprocess.run([a.javac,'--release','17','-proc:none','-cp',str(jm/'lib/ext/*')+__import__('os').pathsep+str(jm/'lib/*'),'-d',str(classes),str(BASE/'marketplace/java/io/github/bharathbk07/jmetermcp/gui/McpMenuCreator.java')],check=True)
        with zipfile.ZipFile(output,'x',allowZip64=True) as jar:
            write_entry(jar,'META-INF/MANIFEST.MF',b'Manifest-Version: 1.0\r\nJMeter-Skip-Class-Scanning: true\r\n\r\n')
            write_entry(jar,'META-INF/services/org.apache.jmeter.gui.plugin.MenuCreator',(marker+'\n').encode())
            write_entry(jar,'META-INF/jmeter-mcp-private/backend.jar',backend.read_bytes())
            write_entry(jar,'META-INF/jmeter-mcp-private/backend.sha256',(digest+'\n').encode())
            write_entry(jar,'META-INF/LICENSE.txt',(BASE/'LICENSE').read_bytes())
            for f in sorted(classes.rglob('*.class')):write_entry(jar,f.relative_to(classes).as_posix(),f.read_bytes())
    checksum=output.with_name(output.name+'.sha256')
    with checksum.open('x',encoding='ascii') as out:out.write(f'{sha(output)}  {output.name}\n')
    print('Isolated plugin',output,'SHA-256',sha(output),'inner backend',digest)
if __name__=='__main__':main()
