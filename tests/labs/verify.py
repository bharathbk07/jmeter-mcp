"""Reproduce the local-only MCP acceptance checkpoint, with a fresh dummy API."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse, concurrent.futures, csv, json, os, pathlib, queue, shutil, subprocess, tempfile, threading, time
import xml.etree.ElementTree as ET
from compatibility import check, rpc, validate_info, CompatibilityError
from fixtures import advanced_lab as lab
from tree_edit_lab import exercise_tree
from approval_lab import exercise_approvals

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--jmeter-home',required=True,type=pathlib.Path)
p.add_argument('--feather-wand-jar',required=True,type=pathlib.Path)
a=p.parse_args()
base=pathlib.Path(__file__).resolve().parents[2]
jmeter=a.jmeter_home.resolve(); jar=a.feather_wand_jar.resolve()
cp=os.pathsep.join([str(base/'classes'),str(jar),str(jmeter/'lib/*'),str(jmeter/'lib/ext/*')])

def call(h,name,args):
    result=rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args},timeout=35 if name=='get_test_results' else 15)
    if result.get('isError'):raise RuntimeError(result['content'][0]['text'])
    return result['content'][0]['text']

def start(folder,plan):
    props=folder/'local.properties';props.write_text('jmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\njmeter.ai.agent.review.mode=full-auto\n')
    home=folder/'home';home.mkdir(exist_ok=True)
    env={'PATH':os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','LANG':'C.UTF-8'}
    err=(folder/'daemon.log').open('w')
    proc=subprocess.Popen(['java',f'-Duser.home={home}','-Djava.awt.headless=true','-Djmeter.mcp.approval.timeout.seconds=8','-cp',cp,'org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain','--jmeter-home',str(jmeter),'--user-properties',str(props),'--plan',str(plan),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=err,env=env,text=True,cwd=folder)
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
                assert len(info['tools'])>=36
                assert info['planRevisionAvailable'] and not info['planDirty'] and info['associatedFile']
                t0=time.monotonic();no_subscriber=rpc(h['mcpUrl'],h['token'],'tools/call',{'name':'open_plan','arguments':{'file_path':str(plan),'expected_instance_id':info['instanceId'],'expected_revision':info['planRevision']}})
                assert no_subscriber['isError'] and 'declined_by_user' in no_subscriber['content'][0]['text'] and time.monotonic()-t0<5
                assert check(h['mcpUrl'],h['token'],'standalone',info['instanceId'])['planRevision']==info['planRevision']
                print('no approval subscriber: rejected immediately, no revision change',flush=True)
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
                outcome=call(h,'get_test_results',{'timeout_seconds':25})
                expected='Total samples: 16, passed: 16, failed: 0' if mode=='good' else 'Total samples: 5, passed: 3, failed: 2'
                assert expected in outcome,outcome
                print(mode,expected,flush=True)
                if mode=='good':
                    assert set(info['revisionGuardedTools'])=={'update_element_property','save_plan','add_element','set_property_list','set_structured_property_list','delete_element','toggle_element','move_element','duplicate_element','rename_element','reorder_element','open_plan','import_plan_content','apply_correlation','parameterize_values'}
                    base_args={'element_id':'Advanced API order lifecycle/API users','property':'ThreadGroup.num_threads'}
                    guard={'expected_instance_id':info['instanceId'],'expected_revision':info['planRevision']}
                    def raw(name,args):return rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args})
                    missing=raw('update_element_property',{**base_args,'value':'9'})
                    assert missing.get('isError') and 'expected_instance_id' in missing['content'][0]['text']
                    wrong=raw('update_element_property',{**base_args,'value':'9',**guard,'expected_instance_id':'wrong'})
                    assert wrong.get('isError') and 'instance_mismatch' in wrong['content'][0]['text']
                    invalid=raw('update_element_property',{**base_args,'value':'9',**guard,'expected_revision':2.0})
                    assert invalid.get('isError') and 'invalid_revision' in invalid['content'][0]['text']
                    assert check(h['mcpUrl'],h['token'],'standalone',info['instanceId'])['planRevision']==info['planRevision']
                    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                        futures={pool.submit(raw,'update_element_property',{**base_args,'value':value,**guard}):value for value in ('1','3')}
                        answers=[(futures[f],f.result()) for f in futures]
                    accepted=[v for v,r in answers if not r['isError']]
                    rejected=[r for v,r in answers if r['isError']]
                    assert len(accepted)==1 and len(rejected)==1 and 'stale_revision' in rejected[0]['content'][0]['text'],answers
                    edited=check(h['mcpUrl'],h['token'],'standalone',info['instanceId'],info['pluginInventorySha256'])
                    assert edited['planRevision']==info['planRevision']+1 and edited['planDirty']
                    assert 'ThreadGroup.num_threads = '+accepted[0] in call(h,'get_element_config',{'element_id':base_args['element_id']})
                    stale_file=folder/'stale-save.jmx'
                    stale=raw('save_plan',{'file_path':str(stale_file),**guard})
                    assert stale['isError'] and 'stale_revision' in stale['content'][0]['text'] and not stale_file.exists()
                    if accepted[0]!='1':
                        call(h,'update_element_property',{**base_args,'value':'1','expected_instance_id':info['instanceId'],'expected_revision':edited['planRevision']})
                        edited=check(h['mcpUrl'],h['token'],'standalone',info['instanceId'])
                    saved=folder/'modified.jmx';call(h,'save_plan',{'file_path':str(saved),'expected_instance_id':info['instanceId'],'expected_revision':edited['planRevision']})
                    savedInfo=check(h['mcpUrl'],h['token'],'standalone',info['instanceId'],info['pluginInventorySha256'])
                    assert savedInfo['planRevision']>edited['planRevision'] and not savedInfo['planDirty']
                    print('guard checks: missing/wrong instance/invalid revision rejected; concurrent writes 1 accepted, 1 stale; stale save produced no file',flush=True)
                    print('plan state: revision/dirty', (info['planRevision'],info['planDirty']), (edited['planRevision'],edited['planDirty']), (savedInfo['planRevision'],savedInfo['planDirty']),flush=True)
                    before=ET.parse(plan).getroot();after=ET.parse(saved).getroot()
                    structure=lambda root:[(e.tag,e.get('testname')) for e in root.iter() if e.get('testname') and e.tag!='elementProp']
                    assert structure(before)==structure(after)
                    assert [e.text for e in after.iter() if e.get('name')=='ThreadGroup.num_threads']==['1']
                    print('save round-trip: 32 native elements preserved, thread count 2 -> 1',flush=True)
                    final=exercise_tree(h,folder)
                    # Reload the saved JMX in a fresh native JMeter CLI process; verify the generated report.
                    jtl=folder/'roundtrip.jtl';report=folder/'roundtrip-report'
                    native=subprocess.run(['bash',str(jmeter/'bin/jmeter'),'-n','-t',str(final),'-l',str(jtl),'-e','-o',str(report),'-j',str(folder/'roundtrip.log')],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=75,cwd=folder)
                    assert native.returncode==0,native.stdout
                    rows=list(csv.DictReader(jtl.open()));assert len(rows)==8 and all(x['success']=='true' for x in rows),rows
                    stats=json.loads((report/'statistics.json').read_text());assert stats['Total']['sampleCount']==5 and stats['Total']['errorCount']==0,stats
                    assert (report/'index.html').exists()
                    print('fresh native CLI round-trip: 8/8 JTL samples, HTML report Total 5 HTTP requests / 0 errors',flush=True)
                    exercise_approvals(h,folder,plan)
                else:assert 'API_03_Create_Order [200]' in outcome
            finally:stop(proc,err)
        assert len(set(instances))==2
        assert len(lab.events)==23, len(lab.events)
        print('expanded tool set; distinct daemon instances; compatibility negative controls passed; 23 actual local API requests',flush=True)
    finally:server.shutdown()
