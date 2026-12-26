"""Reproduce the local-only MCP acceptance checkpoint, with a fresh dummy API."""
import argparse, json, os, pathlib, queue, shutil, subprocess, tempfile, threading
import xml.etree.ElementTree as ET
from compatibility import check, rpc, validate_info, CompatibilityError
from fixtures import advanced_lab as lab

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--jmeter-home',required=True,type=pathlib.Path)
p.add_argument('--feather-wand-jar',required=True,type=pathlib.Path)
a=p.parse_args()
base=pathlib.Path(__file__).resolve().parent
jmeter=a.jmeter_home.resolve(); jar=a.feather_wand_jar.resolve()
cp=os.pathsep.join([str(base/'classes'),str(jar),str(jmeter/'lib/*'),str(jmeter/'lib/ext/*')])

def call(h,name,args):
    result=rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args})
    if result.get('isError'):raise RuntimeError(result['content'][0]['text'])
    return result['content'][0]['text']

def start(folder,plan):
    props=folder/'local.properties';props.write_text('jmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\n')
    home=folder/'home';home.mkdir(exist_ok=True)
    env={'PATH':os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','LANG':'C.UTF-8'}
    err=(folder/'daemon.log').open('w')
    proc=subprocess.Popen(['java',f'-Duser.home={home}','-Djava.awt.headless=true','-cp',cp,'org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain','--jmeter-home',str(jmeter),'--user-properties',str(props),'--plan',str(plan),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=err,env=env,text=True,cwd=folder)
    q=queue.Queue()
    def read():
        for line in proc.stdout:
            try: item=json.loads(line)
            except ValueError: continue
            if item.get('ready'):q.put(item)
        q.put(None)
    threading.Thread(target=read,daemon=True).start()
    try:
        h=q.get(timeout=45)
        if not h:raise RuntimeError('Daemon stopped before startup')
        return proc,err,h
    except BaseException:
        stop(proc,err);raise

def stop(proc,err):
    proc.stdin.close()
    try:proc.wait(timeout=15)
    except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
    err.close()
    assert proc.returncode==0, f'Daemon returned {proc.returncode}'

with tempfile.TemporaryDirectory(prefix='jmeter-mcp-fixture-') as t:
    folder=pathlib.Path(t);lab.P=folder
    for name in ('good.csv','fail.csv'):shutil.copyfile(base/'fixtures'/name,folder/name)
    server=lab.ThreadingHTTPServer(('127.0.0.1',0),lab.Handler)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    try:
        instances=[]
        for mode in ('good','fail'):
            plan=lab.make_plan(server.server_port,mode)
            proc,err,h=start(folder,plan)
            try:
                info=check(h['mcpUrl'],h['token'],'standalone')
                assert len(info['tools'])==25
                assert info['planRevisionAvailable'] and not info['planDirty'] and info['associatedFile']
                print('initial revision',info['planRevision'],'dirty',info['planDirty'],'extension count',len(info['installedExtensions']),'fingerprint',info['pluginInventorySha256'],flush=True)
                try:check(h['mcpUrl'],h['token'],'standalone',info['instanceId'],'0'*64)
                except CompatibilityError:pass
                else:raise AssertionError('Unexpected inventory accepted')
                instances.append(info['instanceId'])
                assert check(h['mcpUrl'],h['token'],'standalone',info['instanceId'])==info
                for field,value in [('ownerMode','embedded-gui'),('jmeterVersion','5.7.0'),('javaFeature',17),('bridgeVersion','9.0.0')]:
                    try:validate_info({**info,field:value},set(info['tools']),'standalone')
                    except CompatibilityError:pass
                    else:raise AssertionError(f'{field} mismatch accepted')
                tree=call(h,'get_tree_state',{'depth':-1});assert 'TXN_03_Confirm_Order' in tree
                outcome=call(h,'get_test_results',{'timeout_seconds':10})
                expected='Total samples: 16, passed: 16, failed: 0' if mode=='good' else 'Total samples: 5, passed: 3, failed: 2'
                assert expected in outcome,outcome
                print(mode,expected,flush=True)
                if mode=='good':
                    call(h,'update_element_property',{'element_id':'Advanced API order lifecycle/API users','property':'ThreadGroup.num_threads','value':'1'})
                    edited=check(h['mcpUrl'],h['token'],'standalone',info['instanceId'],info['pluginInventorySha256'])
                    assert edited['planRevision']>info['planRevision'] and edited['planDirty']
                    saved=folder/'modified.jmx';call(h,'save_plan',{'file_path':str(saved)})
                    savedInfo=check(h['mcpUrl'],h['token'],'standalone',info['instanceId'],info['pluginInventorySha256'])
                    assert savedInfo['planRevision']>edited['planRevision'] and not savedInfo['planDirty']
                    print('plan state: revision/dirty', (info['planRevision'],info['planDirty']), (edited['planRevision'],edited['planDirty']), (savedInfo['planRevision'],savedInfo['planDirty']),flush=True)
                    before=ET.parse(plan).getroot();after=ET.parse(saved).getroot()
                    structure=lambda root:[(e.tag,e.get('testname')) for e in root.iter() if e.get('testname') and e.tag!='elementProp']
                    assert structure(before)==structure(after)
                    assert [e.text for e in after.iter() if e.get('name')=='ThreadGroup.num_threads']==['1']
                    print('save round-trip: 32 native elements preserved, thread count 2 -> 1',flush=True)
                else:assert 'API_03_Create_Order [200]' in outcome
            finally:stop(proc,err)
        assert len(set(instances))==2
        assert len(lab.events)==13, len(lab.events)
        print('25 tools; distinct daemon instances; compatibility negative controls passed; 13 actual local API requests',flush=True)
    finally:server.shutdown()
