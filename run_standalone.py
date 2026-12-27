#!/usr/bin/env python3
"""Run the locally packaged JMeter MCP in an isolated standalone JVM.

A local owner-only token file is created and removed on shutdown; stdout contains
only a redacted startup record. No global JMeter/proxy configuration is changed.
"""
import argparse,json,os,pathlib,queue,re,signal,stat,subprocess,tempfile,threading,zipfile
from package_plugin import ARTIFACT_NAME,BASELINE_JMETER,BRIDGE_VERSION,UPSTREAM_SHA256,META,DAEMON,jmeter_version,sha256

def validate_artifact(plugin):
    checksum=plugin.with_name(plugin.name+'.sha256')
    if not checksum.is_file():raise ValueError('Missing artifact SHA-256 sidecar')
    expected=checksum.read_text(encoding='ascii').split()[0]
    if not re.fullmatch('[0-9a-f]{64}',expected) or sha256(plugin)!=expected:raise ValueError('Packaged artifact SHA-256 mismatch')
    with zipfile.ZipFile(plugin) as z:
        metadata=dict(line.split('=',1) for line in z.read(META).decode('ascii').splitlines() if '=' in line)
        if metadata!={'artifact':'jmeter-mcp-foundation-experimental','bridge.version':BRIDGE_VERSION,'upstream.version':'4.1.1','upstream.sha256':UPSTREAM_SHA256,'jmeter.baseline':BASELINE_JMETER,'java.baseline':'21'}:raise ValueError('Unexpected artifact identity')
        if DAEMON not in z.namelist():raise ValueError('Missing standalone entrypoint')
    return expected

def classpath(home,plugin):
    jars=sorted((home/'lib').glob('*.jar'))+sorted((home/'lib/ext').glob('*.jar'))
    paths=[str(plugin)]
    for jar in jars:
        if jar.resolve()==plugin.resolve():continue
        with zipfile.ZipFile(jar) as z:
            if DAEMON in z.namelist():raise ValueError('A second Feather Wand/JMeter MCP plugin is installed. Use a clean JMeter copy.')
        paths.append(str(jar))
    return os.pathsep.join(paths)

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--token-file',type=pathlib.Path,required=True,help='New owner-only token file in an existing private directory');p.add_argument('--plan',type=pathlib.Path,required=True);p.add_argument('--port',type=int,default=0);p.add_argument('--workspace',type=pathlib.Path,help='Explicit test-artifact workspace for engineering file tools');p.add_argument('--browser-node',type=pathlib.Path);p.add_argument('--browser-script',type=pathlib.Path);p.add_argument('--browser-playwright',type=pathlib.Path);p.add_argument('--browser-executable',type=pathlib.Path);p.add_argument('--browser-allowed-origin');p.add_argument('--distributed-python',type=pathlib.Path);p.add_argument('--distributed-script',type=pathlib.Path);p.add_argument('--distributed-jmeter-home',type=pathlib.Path);p.add_argument('--run-allowed-origin');p.add_argument('--dynatrace-host');p.add_argument('--dynatrace-token-file',type=pathlib.Path);p.add_argument('--java',default='java');p.add_argument('--watch-stdin',action='store_true',help='Also stop when the launcher parent closes stdin');a=p.parse_args()
    home=a.jmeter_home.resolve();plugin=a.plugin_jar.resolve();plan=a.plan.resolve();token_file=a.token_file.absolute()
    if jmeter_version(home)!=BASELINE_JMETER:raise ValueError('Only JMeter 5.6.3 is qualified')
    if not plan.is_file() or plan.suffix.lower()!='.jmx':raise ValueError('Select an existing local JMX file')
    if not 0<=a.port<=65535:raise ValueError('Port must be 0..65535')
    digest=validate_artifact(plugin);cp=classpath(home,plugin)
    java=subprocess.run([a.java,'-version'],capture_output=True,text=True,check=True)
    if not re.search(r'\bversion\s+"21(?:[.\"]|$)',java.stdout+java.stderr):raise ValueError('Use Java 21')
    if token_file.exists() or token_file.is_symlink():raise FileExistsError('Token path must be new')
    parent=token_file.parent.stat()
    if parent.st_uid!=os.getuid() or parent.st_mode & 0o077:raise ValueError('Token directory must be owned by you and mode 0700')
    stopped=threading.Event();proc=None;identity=None
    def request_stop(*_):stopped.set()
    signal.signal(signal.SIGTERM,request_stop);signal.signal(signal.SIGINT,request_stop)
    if a.watch_stdin:
        import sys
        def stdin_watch():
            try:
                while sys.stdin.buffer.read(65536):pass
            finally:stopped.set()
        threading.Thread(target=stdin_watch,daemon=True).start()
    with tempfile.TemporaryDirectory(prefix='jmeter-mcp-standalone-') as work:
        work=pathlib.Path(work);isolated_home=work/'home';isolated_home.mkdir(mode=0o700);props=work/'local.properties'
        props.write_text('jmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\njmeter.ai.agent.review.mode=review\n',encoding='utf-8')
        env={'PATH':os.environ['PATH'],'HOME':str(isolated_home),'FEATHER_WAND_TELEMETRY':'0','LANG':os.environ.get('LANG','C.UTF-8')}
        try:
            browser_props=[f'-Djmeter.mcp.browser.{key}={value.resolve() if isinstance(value,pathlib.Path) else value}' for key,value in [('node',a.browser_node),('script',a.browser_script),('playwright',a.browser_playwright),('executable',a.browser_executable),('allowed_origin',a.browser_allowed_origin)] if value is not None]
            distributed_props=[f'-Djmeter.mcp.distributed.{key}={value.resolve()}' for key,value in [('python',a.distributed_python),('script',a.distributed_script),('jmeter_home',a.distributed_jmeter_home)] if value is not None]
            dynatrace_props=([f'-Djmeter.mcp.dynatrace.host={a.dynatrace_host}'] if a.dynatrace_host else [])+([f'-Djmeter.mcp.dynatrace.token_file={a.dynatrace_token_file.absolute()}'] if a.dynatrace_token_file else [])
            run_props=[f'-Djmeter.mcp.run.allowed_origin={a.run_allowed_origin}'] if a.run_allowed_origin else []
            proc=subprocess.Popen([a.java,f'-Duser.home={isolated_home}',*browser_props,*distributed_props,*dynatrace_props,*run_props,*([f'-Djmeter.mcp.workspace={a.workspace.resolve()}'] if a.workspace else []),'-Djava.awt.headless=true','-cp',cp,'org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain','--jmeter-home',str(home),'--user-properties',str(props),'--plan',str(plan),'--port',str(a.port),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,cwd=work,env=env)
            q=queue.Queue()
            def read():
                for line in proc.stdout:
                    try:item=json.loads(line)
                    except ValueError:continue
                    if item.get('ready'):q.put(item)
                q.put(None)
            threading.Thread(target=read,daemon=True).start()
            handshake=q.get(timeout=60)
            if not handshake or stopped.is_set():raise RuntimeError('Daemon stopped before ready')
            from compatibility import check
            info=check(handshake['mcpUrl'],handshake['token'],'standalone')
            # Exclusive, non-following creation; owner-only regardless of umask.
            fd=os.open(token_file,os.O_CREAT|os.O_EXCL|os.O_WRONLY|getattr(os,'O_NOFOLLOW',0),0o600)
            with os.fdopen(fd,'w',encoding='utf-8') as f:
                identity=os.fstat(f.fileno());f.write(handshake['token']+'\n');f.flush()
            print(json.dumps({'ready':True,'mcpUrl':handshake['mcpUrl'],'tokenFile':str(token_file),'jmeterVersion':info['jmeterVersion'],'bridgeVersion':info['bridgeVersion'],'ownerMode':info['ownerMode'],'toolCount':len(info['tools']),'artifactSha256':digest}),flush=True)
            while not stopped.wait(.25):
                code=proc.poll()
                if code is not None:
                    if code!=0:raise RuntimeError(f'Daemon exited with status {code}')
                    break
        finally:
            if proc is not None:
                try:proc.stdin.close()
                except BrokenPipeError:pass
                try:proc.wait(timeout=15)
                except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            if identity is not None:
                try:
                    current=token_file.lstat()
                    if current.st_dev==identity.st_dev and current.st_ino==identity.st_ino:token_file.unlink()
                except FileNotFoundError:pass
if __name__=='__main__':main()
