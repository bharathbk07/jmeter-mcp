#!/usr/bin/env python3
"""Build a reproducible local experimental JMeter plugin from the pinned MIT upstream JAR.

No download or installation takes place. Signed/duplicate input archives are refused.
"""
import argparse, hashlib, json, os, pathlib, re, shutil, subprocess, tempfile, zipfile

UPSTREAM_SHA256='1ac86dd1259aec6a7d54c7981ae91ea1394fab38c3f2355406ddae08858227a3'
UPSTREAM_VERSION='4.1.1'
BASELINE_JMETER='5.6.3'
BRIDGE_VERSION='0.16.0'
ARTIFACT_NAME=f'jmeter-mcp-foundation-{BRIDGE_VERSION}-experimental.jar'
META='META-INF/jmeter-mcp-foundation.properties'
NOTICE='META-INF/jmeter-mcp-foundation-LICENSE.txt'
DAEMON='org/qainsights/jmeter/ai/daemon/FeatherWandDaemonMain.class'
OVERLAYS={'org/qainsights/jmeter/ai/mcpserver/ObservabilityRunTools','org/qainsights/jmeter/ai/mcpserver/BrowserExperienceTools','org/qainsights/jmeter/ai/mcpserver/ClusterConfigurationTools','org/qainsights/jmeter/ai/mcpserver/RunInvestigationTools','org/qainsights/jmeter/ai/mcpserver/PopulationTools','org/qainsights/jmeter/ai/mcpserver/ReplayDoctorTools','org/qainsights/jmeter/ai/mcpserver/ScriptDoctorTools','org/qainsights/jmeter/ai/gui/AiMenuCreator','org/qainsights/jmeter/ai/mcpserver/LocalSessionMcpServer','org/qainsights/jmeter/ai/daemon/DaemonAgentRunner','org/qainsights/jmeter/ai/daemon/DaemonEventBus','org/qainsights/jmeter/ai/daemon/DaemonHttpServer','org/qainsights/jmeter/ai/daemon/HeadlessPlanSession','org/qainsights/jmeter/ai/mcpserver/FeatherWandMcpServer','org/qainsights/jmeter/ai/mcpserver/McpServerProtocol','org/qainsights/jmeter/ai/mcpserver/RuntimeInfoTool','org/qainsights/jmeter/ai/mcpserver/EngineeringTools','org/qainsights/jmeter/ai/mcpserver/HarEngineeringTools','org/qainsights/jmeter/ai/mcpserver/GuiRevisionGuard','org/qainsights/jmeter/ai/mcpserver/BrowserRecordingTools','org/qainsights/jmeter/ai/mcpserver/DistributedTools','org/qainsights/jmeter/ai/mcpserver/DynatraceTraceTools','org/qainsights/jmeter/ai/mcpserver/ManagedRunTools','org/qainsights/jmeter/ai/mcpserver/ManagedNativeRun','org/qainsights/jmeter/ai/mcpserver/ManagedPlanPolicy','org/qainsights/jmeter/ai/mcpserver/WorkerDataTools','org/qainsights/jmeter/ai/mcpserver/HarCorrelation','org/qainsights/jmeter/ai/mcpserver/TraceRunCapture','org/qainsights/jmeter/ai/mcpserver/TraceInvestigationTools','org/qainsights/jmeter/ai/mcpserver/ManagedDataStaging','org/qainsights/jmeter/ai/mcpserver/ApiDefinitionTools'}

def sha256(path):
    with pathlib.Path(path).open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()

def jmeter_version(home):
    core=pathlib.Path(home)/'lib/ext/ApacheJMeter_core.jar'
    if not core.is_file():raise ValueError('JMeter core JAR not found in selected installation')
    with zipfile.ZipFile(core) as z:
        raw=z.read('META-INF/MANIFEST.MF').decode('utf-8',errors='replace')
    m=re.search(r'^Implementation-Version:\s*([^\r\n]+)',raw,re.M)
    if not m:raise ValueError('Cannot verify JMeter version from native JAR manifest')
    return m.group(1).strip()

def inspect_upstream(z):
    names=z.namelist()
    if len(set(names))!=len(names):raise ValueError('Duplicate JAR entries refused')
    if DAEMON not in names or META in names or NOTICE in names:raise ValueError('Unexpected upstream identity')
    if any(re.match(r'^META-INF/(?:[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)$',n,re.I) for n in names):
        raise ValueError('Signed upstream JAR refused; no signature stripping')
    manifest=z.read('META-INF/MANIFEST.MF')
    if re.search(br'(?im)^.+-Digest(?:-[^:]+)?:',manifest):raise ValueError('Signed digest manifest refused')
    return names

def overlay_class_name(n):return n.endswith('.class') and any(n==base+'.class' or n.startswith(base+'$') for base in OVERLAYS)

def write_entry(out,name,data,mode=0o644):
    meta=zipfile.ZipInfo(name,date_time=(1980,1,1,0,0,0));meta.create_system=3;meta.external_attr=(mode&0xffff)<<16;meta.compress_type=zipfile.ZIP_STORED if name.endswith('/') else zipfile.ZIP_DEFLATED
    out.writestr(meta,data,compresslevel=6)

def build(args):
    base=pathlib.Path(__file__).resolve().parents[1]
    jar=args.feather_wand_jar.resolve();home=args.jmeter_home.resolve();out=args.output.resolve()
    if sha256(jar)!=UPSTREAM_SHA256:raise ValueError('Upstream JAR SHA-256 does not match v4.1.1')
    if jmeter_version(home)!=BASELINE_JMETER:raise ValueError('Only JMeter 5.6.3 is qualified for this package')
    with zipfile.ZipFile(jar) as upstream:inspect_upstream(upstream)
    version=subprocess.run([args.javac,'-version'],capture_output=True,text=True,check=True)
    if not re.search(r'\bjavac\s+21(?:\.|\s|$)',version.stdout+version.stderr):raise ValueError('Use a JDK 21 compiler')
    out.mkdir(parents=True,exist_ok=True);target=out/ARTIFACT_NAME;checksum=out/(ARTIFACT_NAME+'.sha256')
    if target.exists() or checksum.exists():raise FileExistsError('Choose a new output directory; existing artifacts are not overwritten')
    sources=sorted(str(p) for p in (base/'src').rglob('*.java'));assert sources
    cp=os.pathsep.join([str(jar),str(home/'lib/*'),str(home/'lib/ext/*')])
    with tempfile.TemporaryDirectory(prefix='jmeter-mcp-build-') as work:
        work=pathlib.Path(work);classes=work/'classes';classes.mkdir()
        subprocess.run([args.javac,'--release','17','-proc:none','-encoding','UTF-8','-cp',cp,'-d',str(classes),*sources],check=True)
        files={p.relative_to(classes).as_posix():p for p in classes.rglob('*.class')}
        if not OVERLAYS<={name[:-6] for name in files if '$' not in name} or not all(overlay_class_name(n) for n in files):raise ValueError('Unexpected compiled overlay class set')
        license_path=base/'LICENSE';license_bytes=license_path.read_bytes()
        metadata=(f'artifact=jmeter-mcp-foundation-experimental\nbridge.version={BRIDGE_VERSION}\nupstream.version={UPSTREAM_VERSION}\nupstream.sha256={UPSTREAM_SHA256}\njmeter.baseline={BASELINE_JMETER}\njava.baseline=21\n').encode('ascii')
        staged=work/ARTIFACT_NAME
        with zipfile.ZipFile(jar) as src, zipfile.ZipFile(staged,'w',allowZip64=True) as dst:
            entries=inspect_upstream(src)
            # Drop only classes that the current source set owns (including old inner classes).
            final=(set(entries)-{n for n in entries if overlay_class_name(n)})|set(files)|{META,NOTICE}
            ordered=['META-INF/MANIFEST.MF']+sorted(final-{'META-INF/MANIFEST.MF'})
            for name in ordered:
                if name in files:data=files[name].read_bytes();mode=0o644
                elif name==META:data=metadata;mode=0o644
                elif name==NOTICE:data=license_bytes;mode=0o644
                else:data=src.read(name);mode=(src.getinfo(name).external_attr>>16) or (0o755 if name.endswith('/') else 0o644)
                write_entry(dst,name,data,mode)
        with zipfile.ZipFile(staged) as z:
            if z.testzip() is not None or len(z.namelist())!=len(set(z.namelist())) or z.read(META)!=metadata or DAEMON not in z.namelist():raise ValueError('Packaged JAR integrity failure')
            for name,p in files.items():
                if z.read(name)!=p.read_bytes():raise ValueError('Overlay byte mismatch: '+name)
        # Exclusive destination creation prevents accidental overwrite.
        with staged.open('rb') as src,target.open('xb') as dst:shutil.copyfileobj(src,dst)
        digest=sha256(target)
        with checksum.open('x',encoding='ascii') as f:f.write(f'{digest}  {ARTIFACT_NAME}\n')
    print(json.dumps({'artifact':str(target),'sha256':digest,'upstream':UPSTREAM_VERSION,'jmeter':BASELINE_JMETER,'bridge':BRIDGE_VERSION},indent=2))

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--feather-wand-jar',type=pathlib.Path,required=True);p.add_argument('--output',type=pathlib.Path,required=True);p.add_argument('--javac',default='javac');a=p.parse_args();build(a)
if __name__=='__main__':main()
