#!/usr/bin/env python3
"""Export actual local JMeter worker inventory; no network, credentials, or dataset contents."""
import argparse,hashlib,json,os,pathlib,re,subprocess
from datetime import datetime,timezone
from package_plugin import jmeter_version
from distributed_lab import inventory

def digest(path,max_bytes):
    before=path.stat()
    if path.is_symlink() or not path.is_file() or before.st_size>max_bytes:raise ValueError('Expected bounded regular file')
    with path.open('rb') as f:out=hashlib.file_digest(f,'sha256').hexdigest()
    after=path.stat()
    if (before.st_size,before.st_mtime_ns,before.st_ino)!=(after.st_size,after.st_mtime_ns,after.st_ino):raise ValueError('File changed during inventory')
    return out

def export(jm,java,worker,threads,root,file):
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}',worker):raise ValueError('Use a literal worker ID')
    if not 1<=threads<=1000000:raise ValueError('Invalid thread allocation')
    version=jmeter_version(jm)
    ver=subprocess.run([str(java/'bin/java'),'-version'],capture_output=True,text=True,check=True,timeout=15)
    m=re.search(r'version "(\d+)(?:[."]|$)',ver.stdout+ver.stderr)
    if not m:raise ValueError('Cannot identify Java major version')
    entries=[];h=hashlib.sha256()
    for jar in sorted((jm/'lib/ext').glob('*.jar')):
        sha=digest(jar,512*1024*1024);entries.append({'name':jar.name,'sha256':sha});h.update((jar.name+'\0'+sha+'\n').encode())
    root=root.resolve();relative=pathlib.Path(file)
    if relative.is_absolute() or '..' in relative.parts:raise ValueError('Data file must be scoped relative')
    path=root
    for part in relative.parts:
        path=path/part
        if path.is_symlink():raise ValueError('Symlink data paths refused')
    data_sha=digest(path,32*1024*1024)
    return {'workerId':worker,'threads':threads,'jmeterVersion':version,'javaFeature':int(m.group(1)),'pluginInventorySha256':h.hexdigest(),'runtimeInventorySha256':inventory(jm),'installedExtensions':entries,'dataSha256':data_sha,'exportedAt':datetime.now(timezone.utc).isoformat(),'note':'Actual operator-local file and Java inventory. Not an authenticated network identity or proof of worker connection.'}

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--java-home',type=pathlib.Path,required=True);p.add_argument('--worker-id',required=True);p.add_argument('--threads',type=int,required=True);p.add_argument('--data-root',type=pathlib.Path,required=True);p.add_argument('--data-file',required=True);p.add_argument('--output',type=pathlib.Path,required=True);a=p.parse_args()
    obj=export(a.jmeter_home.resolve(),a.java_home.resolve(),a.worker_id,a.threads,a.data_root,a.data_file)
    fd=os.open(a.output,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    with os.fdopen(fd,'w') as f:json.dump(obj,f,indent=2)
    print('Worker metadata exported; no dataset values returned.')
if __name__=='__main__':main()
