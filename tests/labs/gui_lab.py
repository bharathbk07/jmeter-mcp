"""Disposable native JMeter GUI smoke test; no GUI or user install is modified.

Tests startup through bin/jmeter, native in-memory edit, explicit save and restart.
Requires a desktop-capable session. Process termination is NOT normal menu Quit.
"""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse, hashlib, os, pathlib, shutil, signal, socket, subprocess, tempfile, time, stat
from compatibility import check, rpc, CompatibilityError
from package_plugin import jmeter_version
from run_standalone import validate_artifact
from correlation_lab import make_plan


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--jmeter-home',required=True,type=pathlib.Path)
    p.add_argument('--plugin-jar',required=True,type=pathlib.Path)
    p.add_argument('--java-home',required=True,type=pathlib.Path)
    a=p.parse_args(); source=a.jmeter_home.resolve(); artifact=a.plugin_jar.resolve(); java=a.java_home.resolve()
    assert jmeter_version(source)=='5.6.3'; validate_artifact(artifact)
    with tempfile.TemporaryDirectory(prefix='mcp-gui-fixture-') as tmp:
        root=pathlib.Path(tmp); jm=root/'jmeter'; shutil.copytree(source,jm)
        home=root/'home'; home.mkdir(mode=0o700); fixture=root/'fixture'; fixture.mkdir(); plan=make_plan(fixture,1)
        with socket.socket() as s:
            s.bind(('127.0.0.1',0)); port=s.getsockname()[1]
        url=f'http://127.0.0.1:{port}/mcp'; token_path=home/'.jmeter-ai/mcp-token'
        plugin=jm/'lib/ext'/artifact.name; shutil.copyfile(artifact,plugin)
        props=jm/'bin/user.properties'
        with props.open('a') as f:f.write(f'\njmeter.ai.mcp.server.enabled=true\njmeter.ai.mcp.server.port={port}\njmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\njmeter.ai.agent.review.mode=review\n')
        env={**os.environ,'JAVA_HOME':str(java),'PATH':str(java/'bin')+os.pathsep+os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','JVM_ARGS':f'-Duser.home={home}'}
        def launch(n):
            log=root/f'gui-{n}.log'; out=(root/f'gui-{n}.stdout').open('w')
            proc=subprocess.Popen(['bash',str(jm/'bin/jmeter'),'-t',str(plan),'-j',str(log)],cwd=fixture,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
            return proc,out,log
        def stop(proc,out):
            # bin/jmeter is a shell wrapper, not the JVM. Terminate only our isolated process group.
            try:os.killpg(proc.pid,signal.SIGTERM)
            except ProcessLookupError:pass
            try:proc.wait(timeout=20)
            except subprocess.TimeoutExpired:
                os.killpg(proc.pid,signal.SIGKILL);proc.wait(timeout=10)
            out.close()
            deadline=time.monotonic()+15
            while time.monotonic()<deadline:
                with socket.socket() as s:
                    s.settimeout(1)
                    if s.connect_ex(('127.0.0.1',port))!=0:return
                time.sleep(.25)
            raise AssertionError('Endpoint remained listening after owned process group termination')
        def ready(proc,log):
            deadline=time.monotonic()+90
            while time.monotonic()<deadline:
                if proc.poll() is not None:raise RuntimeError(f'Native JMeter exited {proc.returncode}')
                if token_path.is_file():
                    try:
                        assert stat.S_IMODE(token_path.stat().st_mode)==0o600
                        token=token_path.read_text().strip(); info=check(url,token,'embedded-gui')
                        tree=call(token,'get_tree_state',{'depth':-1})
                        if 'Start session' in tree or 'MCP GUI renamed session' in tree:return token,info,tree
                    except (OSError,CompatibilityError,ValueError):pass
                time.sleep(.5)
            # Do not expose private paths or credentials in committed evidence.
            raise RuntimeError('Native GUI MCP startup or plan loading timed out')
        def call(token,name,args):
            result=rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=25)
            if result.get('isError'):raise RuntimeError(result['content'][0]['text'])
            return result['content'][0]['text']
        before=hashlib.sha256(plan.read_bytes()).hexdigest(); proc,out,log=launch(1)
        try:
            token,info,tree=ready(proc,log); assert info['ownerMode']=='embedded-gui' and len(info['tools'])>=36
            assert info['planRevisionAvailable'] is True and len(info['revisionGuardedTools'])==14
            info=check(url,token,'embedded-gui') # Startup may finish loading the plan after initial discovery.
            print('GUI revision stability',[(x['planRevision'],x['planDirty']) for x in [info,check(url,token,'embedded-gui'),check(url,token,'embedded-gui')]],flush=True)
            info=check(url,token,'embedded-gui')
            first=info['instanceId']; assert renamable(tree)
            print('Native GUI: normal JMeter bin/jmeter startup, automatic embedded MCP with GUI revision guard',flush=True)
            guard={'expected_instance_id':info['instanceId'],'expected_revision':info['planRevision']}
            print(call(token,'rename_element',{'element_id':'Correlation fixture/Users/Start session','new_name':'MCP GUI renamed session',**guard}),flush=True)
            stale=rpc(url,token,'tools/call',{'name':'rename_element','arguments':{'element_id':'Correlation fixture/Users/MCP GUI renamed session','new_name':'Stale edit',**guard}});assert stale['isError'] and 'stale_revision' in stale['content'][0]['text']
            print('Stale GUI edit rejected before mutation',flush=True)
            edited=call(token,'get_tree_state',{'depth':-1});assert 'MCP GUI renamed session' in edited and 'Start session' not in edited
            assert hashlib.sha256(plan.read_bytes()).hexdigest()==before
            print('Live GUI-owned tree renamed through MCP; original JMX unchanged until explicit save',flush=True)
            current=check(url,token,'embedded-gui');call(token,'save_plan',{'file_path':str(plan),'expected_instance_id':current['instanceId'],'expected_revision':current['planRevision']})
            assert 'MCP GUI renamed session' in plan.read_text() and hashlib.sha256(plan.read_bytes()).hexdigest()!=before
            print('Explicit native save updated JMX',flush=True)
        finally:stop(proc,out)
        print('Owned GUI process termination stopped endpoint (not menu Quit)',flush=True)
        proc,out,log=launch(2)
        try:
            token,info,tree=ready(proc,log);assert 'MCP GUI renamed session' in tree and info['instanceId']!=first
            try:check(url,token,'embedded-gui',first)
            except CompatibilityError:pass
            else:raise AssertionError('Client accepted stale instance')
            print('Native restart reopened saved rename; fresh identity; stale expected instance rejected by compatibility client',flush=True)
        finally:stop(proc,out)

def renamable(tree):return 'Start session' in tree and 'Users' in tree
if __name__=='__main__':main()
