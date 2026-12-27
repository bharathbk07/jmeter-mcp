"""Exercise the real Plugins Manager CLI against a fixture-only loopback catalogue.
Does not install into the user's JMeter or make requests to the public marketplace.
"""
import argparse, contextlib, hashlib, http.server, json, os, pathlib, shutil, subprocess, tempfile, threading, urllib.parse, time, re
BASE=pathlib.Path(__file__).resolve().parents[2]
def digest(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ('jmeter-home','java-home','manager','cmdrunner','candidate','upstream','previous-fixture'):
        p.add_argument('--'+name,type=pathlib.Path,required=True)
    a=p.parse_args()
    assert digest(a.manager)=='bc5a9916da44b19f26dada0a09fd7df17f60026dc5d71d30e6f983ef515fa99d'
    assert digest(a.cmdrunner)=='f7674154e38428e6bab0261c7dc8af1b9c59f241df4d58a077462432b8fac64e'
    with tempfile.TemporaryDirectory(prefix='mcp-manager-fixture-') as temp:
        root=pathlib.Path(temp);jm=root/'jmeter';shutil.copytree(a.jmeter_home.resolve(),jm)
        home=root/'home';home.mkdir();ext=jm/'lib/ext'
        shutil.copyfile(a.manager,ext/a.manager.name)
        shutil.copyfile(a.cmdrunner,jm/'lib'/a.cmdrunner.name)
        original=ext/a.upstream.name;shutil.copyfile(a.upstream,original)
        fixture_plan=root/'preserve.jmx';fixture_plan.write_text('synthetic plan sentinel');original_hash=digest(original)
        baseline={f.name:digest(f) for f in ext.glob('*.jar')}
        plugin_id='bharathbk-jmeter-mcp'
        match=re.fullmatch(r'jmeter-mcp-(\d+\.\d+\.\d+)\.jar',a.candidate.name);assert match,'Use an exact versioned candidate filename';version=match.group(1)
        prior_name='jmeter-mcp-0.0.1.jar'  # synthetic predecessor, never a published release
        files={prior_name:a.previous_fixture.resolve(),a.candidate.name:a.candidate.resolve(),a.upstream.name:a.upstream.resolve()}
        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                path=urllib.parse.urlsplit(self.path).path
                if path=='/repo/':
                    payload=json.dumps(catalogue).encode()
                    self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(payload)));self.end_headers();self.wfile.write(payload);return
                name=path.removeprefix('/artifacts/')
                f=files.get(name)
                if f is None:self.send_error(404);return
                self.send_response(200);self.send_header('Content-Length',str(f.stat().st_size));self.end_headers()
                with f.open('rb') as inp:shutil.copyfileobj(inp,self.wfile)
            def log_message(self,*_):pass
        server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler)
        base=f'http://127.0.0.1:{server.server_port}'
        url=lambda name:base+'/artifacts/'+name
        draft=json.loads((BASE/'marketplace/descriptor.draft.json').read_text())
        draft['versions']={'0.0.1':{'downloadUrl':url(prior_name),'depends':['jmeter-core','jmeter-components']},version:{'downloadUrl':url(a.candidate.name),'depends':['jmeter-core','jmeter-components']}}
        catalogue=[
            {'id':'jmeter-core','name':'JMeter Core','markerClass':'org.apache.jmeter.engine.JMeterEngine','canUninstall':False,'versions':{'':{}}},
            {'id':'jmeter-components','name':'JMeter Components','markerClass':'org.apache.jmeter.sampler.DebugSampler','canUninstall':False,'versions':{'':{}}},
            {'id':'feather-wand-jmeter-ai-agent','name':'Feather Wand','markerClass':'org.qainsights.jmeter.ai.gui.AI','versions':{'4.1.1':{'downloadUrl':url(a.upstream.name)}}},
            draft]
        for entry in catalogue:
            entry.setdefault('description','Local fixture plugin');entry.setdefault('helpUrl',base+'/repo/');entry.setdefault('vendor','Local fixture')
        threading.Thread(target=server.serve_forever,daemon=True).start()
        try:
            with (jm/'bin/jmeter.properties').open('a') as f:f.write(f'\njpgc.repo.address={base}/repo/\njpgc.repo.sendstats=false\njpgc.repo.timeout=10000\n')
            env={k:os.environ[k] for k in ('PATH','LANG','SYSTEMROOT','SystemRoot','TEMP','TMP','COMSPEC','WINDIR') if k in os.environ}
            env['HOME']=str(home)
            java=str(a.java_home.resolve()/'bin'/('java.exe' if os.name=='nt' else 'java'))
            def command(*args):
                run=subprocess.run([java,'-Djava.awt.headless=true',f'-Duser.home={home}','-jar',str(jm/'lib'/a.cmdrunner.name),'--tool','org.jmeterplugins.repository.PluginManagerCMD',*args],cwd=jm/'bin',env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=45)
                print(*args, '=>',run.returncode,run.stdout[-2200:],flush=True)
                assert run.returncode==0,run.stdout
                return run.stdout
            available=command('available');assert plugin_id in available
            command('status')
            def wait_file(path,expected=None,absent=False):
                until=time.monotonic()+45
                while time.monotonic()<until:
                    try:
                        if absent and not path.exists():return
                        if not absent and path.is_file() and digest(path)==expected:return
                    except (FileNotFoundError,PermissionError):pass
                    time.sleep(.25)
                raise AssertionError(f'Expected manager file state not reached: {path.name}; ext: {[x.name for x in ext.iterdir()]}')
            command('install',plugin_id+'=0.0.1');wait_file(ext/prior_name,digest(a.previous_fixture))
            before=command('status');assert plugin_id+'=0.0.1' in before,before
            command('install',plugin_id+'='+version);wait_file(ext/prior_name,absent=True)
            wait_file(ext/a.candidate.name,digest(a.candidate))
            after=command('status');assert plugin_id+'='+version in after,after
            assert 'feather-wand-jmeter-ai-agent=4.1.1' in after,after
            command('uninstall',plugin_id);wait_file(ext/a.candidate.name,absent=True)
            final=command('status');assert plugin_id+'=' not in final,final
            assert {f.name:digest(f) for f in ext.glob('*.jar')}==baseline
            assert digest(original)==original_hash and fixture_plan.read_text()=='synthetic plan sentinel'
            print('Actual Plugins Manager: discover, install synthetic predecessor, update candidate, detect both, uninstall only MCP, native JARs and plan preserved.',flush=True)
        finally:server.shutdown();server.server_close()
if __name__=='__main__':main()
