"""Actual original JMeter GUI authoring, atomic snapshots and loopback replay.

Only synthetic fixtures and a disposable JMeter copy; never touches user plans.
"""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse
import concurrent.futures
import csv
import hashlib
import json
import os
import pathlib
import shutil
import signal
import socket
import subprocess
import tempfile
import threading
import time
import xml.etree.ElementTree as ET

from compatibility import check, rpc, CompatibilityError
from correlation_lab import Handler, State, make_plan, ThreadingHTTPServer
from package_plugin import jmeter_version
from run_standalone import validate_artifact


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jmeter-home',required=True,type=pathlib.Path)
    parser.add_argument('--plugin-jar',required=True,type=pathlib.Path)
    parser.add_argument('--java-home',required=True,type=pathlib.Path)
    parser.add_argument('--schema-output',type=pathlib.Path,help='Optional new file for actual live GUI tools/list JSON')
    parser.add_argument('--screenshot',type=pathlib.Path,help='Optional window-only macOS capture; requires screen capture permission')
    a=parser.parse_args();source=a.jmeter_home.resolve();artifact=a.plugin_jar.resolve();java=a.java_home.resolve()
    assert jmeter_version(source)=='5.6.3';validate_artifact(artifact)
    with tempfile.TemporaryDirectory(prefix='gui-authoring-fixture-') as td:
        root=pathlib.Path(td);jm=root/'jmeter';shutil.copytree(source,jm)
        shutil.copyfile(artifact,jm/'lib/ext'/artifact.name)
        fixture=root/'fixture';fixture.mkdir();home=root/'home';home.mkdir(mode=0o700)
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.state=State()
        threading.Thread(target=server.serve_forever,daemon=True).start()
        plan=make_plan(fixture,server.server_port)
        tree=ET.parse(plan);group_tree=tree.getroot().find('./hashTree/hashTree/hashTree')
        assert group_tree is not None
        for node in list(group_tree):group_tree.remove(node)
        tree.write(plan,encoding='utf-8',xml_declaration=True)
        original_digest=hashlib.sha256(plan.read_bytes()).hexdigest()
        with socket.socket() as s:s.bind(('127.0.0.1',0));port=s.getsockname()[1]
        url=f'http://127.0.0.1:{port}/mcp';token_path=home/'.jmeter-ai/mcp-token'
        with (jm/'bin/user.properties').open('a') as f:
            f.write(f'\njmeter.ai.mcp.server.enabled=true\njmeter.ai.mcp.server.port={port}\njmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\njmeter.ai.agent.review.mode=review\nonload.expandtree=true\n')
        env={**os.environ,'JAVA_HOME':str(java),'PATH':str(java/'bin')+os.pathsep+os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','JVM_ARGS':f'-Duser.home={home}'}
        def launch(file,n):
            out=(root/f'gui-{n}.stdout').open('w')
            proc=subprocess.Popen(['bash',str(jm/'bin/jmeter'),'-t',str(file),'-j',str(root/f'gui-{n}.log')],cwd=fixture,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
            return proc,out
        def stop(proc,out):
            try:os.killpg(proc.pid,signal.SIGTERM)
            except ProcessLookupError:pass
            try:proc.wait(timeout=20)
            except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait(timeout=10)
            out.close()
        def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=25)
        def call(name,args):
            result=raw(name,args)
            if result.get('isError'):raise AssertionError((name,result['content'][0]['text']))
            return result['content'][0]['text']
        def snapshot():return json.loads(call('get_tree_state',{'depth':-1,'include_revision':True}))
        def guard(s):return {'expected_instance_id':s['instanceId'],'expected_revision':s['planRevision']}
        def ready(proc):
            for _ in range(90):
                if proc.poll() is not None:raise RuntimeError('GUI exited')
                if token_path.is_file():
                    try:
                        t=token_path.read_text().strip();info=check(url,t,'embedded-gui')
                        r=rpc(url,t,'tools/call',{'name':'get_tree_state','arguments':{'depth':-1,'include_revision':True}})
                        if not r['isError']:
                            snap=json.loads(r['content'][0]['text'])
                            if 'Correlation fixture' in snap['tree']:return t,info,snap
                    except (OSError,CompatibilityError,ValueError,KeyError):pass
                time.sleep(1)
            raise RuntimeError('GUI startup timeout')
        def edit(name,args):
            before=snapshot();assert before['instanceId']==instance
            result=call(name,{**args,**guard(before)})
            after=snapshot();assert after['planRevision']>before['planRevision'],(name,before,after)
            stale=raw(name,{**args,**guard(before)})
            assert stale['isError'] and 'stale_revision' in stale['content'][0]['text'],(name,stale)
            assert snapshot()==after,(name,'stale mutation changed snapshot')
            return result
        def add(typ,parent,name,config=None):
            schema=call('get_element_schema',{'element_type':typ})
            if config:
                for key in config:assert key in schema,(typ,key,schema)
            edit('add_element',{'element_type':typ,'parent_id':parent,'name':name,**({'config':config} if config else {})})
            return parent+'/'+name
        proc,out=launch(plan,1)
        try:
            token,info,start=ready(proc);instance=start['instanceId']
            assert info['atomicGuiTreeSnapshotSupported'] is True
            assert 'Correlation fixture' in call('get_tree_state',{'depth':-1})
            assert snapshot()==start
            bad=raw('get_tree_state',{'depth':-1,'include_revision':'yes'})
            assert bad['isError']
            missing=raw('rename_element',{'element_id':'Correlation fixture/Users','new_name':'Unexpected'})
            assert missing['isError'] and snapshot()==start
            live_schema=rpc(url,token,'tools/list')['tools']
            assert len(live_schema)==60
            snapshot_schema=next(x for x in live_schema if x['name']=='get_tree_state')
            assert snapshot_schema['inputSchema']['properties']['include_revision']['type']=='boolean'
            print('Atomic snapshot: legacy text and same-turn instance/revision/dirty/tree confirmed',flush=True)
            group='Correlation fixture/Users'
            txn=add('TransactionController',group,'TXN_01_Authenticate',{'TransactionController.parent':True})
            request=add('HTTPSamplerProxy',txn,'HTTP_01_Start',{'HTTPSampler.domain':'127.0.0.1','HTTPSampler.port':str(server.server_port),'HTTPSampler.protocol':'http','HTTPSampler.path':'/start','HTTPSampler.method':'GET'})
            edit('set_structured_property_list',{'element_id':request,'property':'HTTPsampler.Arguments','entries':[{'name':'username','value':'alice-demo'}]})
            a1=add('ResponseAssertion',request,'Assert status',{'Assertion.test_field':'Assertion.response_code','Assertion.test_type':8,'Asserion.test_strings':['201']})
            edit('set_property_list',{'element_id':a1,'property':'Asserion.test_strings','values':['200']})
            boundary=add('BoundaryExtractor',request,'Correlate session',{'BoundaryExtractor.refname':'session_id','BoundaryExtractor.lboundary':'"sessionId":"','BoundaryExtractor.rboundary':'"'})
            txn2=add('TransactionController',group,'TXN_02_Validate',{'TransactionController.parent':True})
            consumer=add('HTTPSamplerProxy',txn2,'HTTP_02_Check',{'HTTPSampler.domain':'127.0.0.1','HTTPSampler.port':str(server.server_port),'HTTPSampler.protocol':'http','HTTPSampler.path':'/check','HTTPSampler.method':'GET'})
            edit('set_structured_property_list',{'element_id':consumer,'property':'HTTPsampler.Arguments','entries':[{'name':'sessionId','value':'${session_id}'}]})
            business=add('ResponseAssertion',consumer,'Assert business response',{'Assertion.test_field':'Assertion.response_data','Assertion.test_type':16,'Asserion.test_strings':['false']})
            edit('set_property_list',{'element_id':business,'property':'Asserion.test_strings','values':['"ok":true']})
            edit('rename_element',{'element_id':business,'new_name':'Assert business success'})
            business=consumer+'/Assert business success'
            edit('toggle_element',{'element_id':business,'enabled':False})
            edit('toggle_element',{'element_id':business,'enabled':True})
            # Two clients reuse one atomic tree snapshot; exactly one wins.
            pre=snapshot();args={'element_id':consumer,'property':'HTTPSampler.response_timeout',**guard(pre)}
            with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                replies=list(pool.map(lambda v:raw('update_element_property',{**args,'value':v}),['3000','4000']))
            assert sum(not r['isError'] for r in replies)==1
            assert any(r['isError'] and 'stale_revision' in r['content'][0]['text'] for r in replies),replies
            assert hashlib.sha256(plan.read_bytes()).hexdigest()==original_digest
            saved=fixture/'authored.jmx';edit('save_plan',{'file_path':str(saved)})
            assert not snapshot()['planDirty']
            x=ET.parse(saved).getroot()
            controllers=list(x.iter('TransactionController'))
            assert len(controllers)==2 and all(c.find("boolProp[@name='TransactionController.parent']").text=='true' for c in controllers)
            assert len(list(x.iter('HTTPSamplerProxy')))==2 and len(list(x.iter('ResponseAssertion')))==2 and len(list(x.iter('BoundaryExtractor')))==1
            # JMeter JMX encodes every native element immediately followed by its hashTree.
            def pairs(h):
                v=list(h);assert len(v)%2==0
                assert all(v[i+1].tag=='hashTree' for i in range(0,len(v),2))
                return [(v[i],v[i+1]) for i in range(0,len(v),2)]
            [(test,th)]=pairs(x.find('hashTree'));assert test.tag=='TestPlan'
            [(tg,gh)]=pairs(th);assert tg.tag=='ThreadGroup'
            txns=pairs(gh);assert [e.get('testname') for e,h in txns]==['TXN_01_Authenticate','TXN_02_Validate']
            for (tx,sub),expected_children in zip(txns,[['ResponseAssertion','BoundaryExtractor'],['ResponseAssertion']]):
                [(sampler,sh)]=pairs(sub);assert sampler.tag=='HTTPSamplerProxy'
                assert [e.tag for e,h in pairs(sh)]==expected_children
            print('Native GUI construction: 2 named parent transactions, 2 requests, 2 assertions, 1 boundary extractor; stale edits and concurrent conflict rejected; source untouched until save',flush=True)
        finally:stop(proc,out)
        proc,out=launch(saved,2)
        try:
            token,info,reopened=ready(proc)
            assert reopened['instanceId']!=instance and all(v in reopened['tree'] for v in ('TXN_01_Authenticate','TXN_02_Validate','Correlate session','Assert business success'))
            print('Native GUI reopened authored JMX with fresh instance identity',flush=True)
            if a.screenshot:
                # Capture only the JMeter window that belongs to our isolated process group.
                # Do not capture the desktop or any other user's window.
                if a.screenshot.exists():raise FileExistsError(a.screenshot)
                swift_code = r"""import CoreGraphics
import Foundation
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly,.excludeDesktopElements],kCGNullWindowID) as? [[String:Any]] ?? []
for w in list {
    if let title=w[kCGWindowName as String] as? String, title.contains("authored.jmx"),
       let pid=w[kCGWindowOwnerPID as String] as? Int,
       let id=w[kCGWindowNumber as String] as? Int {
        print("\(pid) \(id)")
    }
}
"""
                candidates=subprocess.run(['swift','-e',swift_code],capture_output=True,text=True,timeout=45,check=True).stdout.splitlines()
                windows=[]
                for line in candidates:
                    pid,wid=map(int,line.split())
                    try:
                        if os.getpgid(pid)==proc.pid:windows.append(wid)
                    except ProcessLookupError:pass
                if len(windows)!=1:raise RuntimeError('Could not uniquely identify owned native JMeter window')
                subprocess.run(['/usr/sbin/screencapture','-x','-o','-l',str(windows[0]),str(a.screenshot.resolve())],check=True,timeout=15)

        finally:stop(proc,out)
        jtl=fixture/'gui-authored.jtl'
        native=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(saved),'-l',str(jtl),'-j',str(root/'replay.log')],cwd=fixture,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=75)
        assert native.returncode==0,native.stdout
        rows=list(csv.DictReader(jtl.open()));assert rows and all(r['success']=='true' for r in rows),rows
        with server.state.lock:events=list(server.state.events)
        assert len(events)==2 and events[0]['action']=='start' and events[1]['action']=='check' and events[1]['ok'] and events[0]['token']==events[1]['token']
        print('Actual native replay: 2 synthetic HTTP calls, fresh token propagated once, all native result rows passed:',len(rows),flush=True)
        # Negative control on a disposable copy: same HTTP status, broken business token.
        altered=ET.parse(saved)
        matched=[p for p in altered.getroot().iter('stringProp') if p.get('name')=='Argument.value' and p.text=='${session_id}']
        assert len(matched)==1
        matched[0].text='stale-synthetic-token'
        negative=fixture/'negative.jmx';altered.write(negative,encoding='utf-8',xml_declaration=True)
        njtl=fixture/'negative.jtl'
        native=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(negative),'-l',str(njtl),'-j',str(root/'negative.log')],cwd=fixture,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=75)
        assert native.returncode==0,native.stdout
        negative_rows=list(csv.DictReader(njtl.open()))
        assert any(r['label']=='HTTP_02_Check' and r['responseCode']=='200' and r['success']=='false' for r in negative_rows),negative_rows
        print('Negative control: HTTP 200 with stale token failed the native business assertion',flush=True)
        if a.schema_output:
            with a.schema_output.open('x',encoding='utf-8') as f:json.dump(live_schema,f,indent=2);f.write('\n')
        server.shutdown();server.server_close()
if __name__=='__main__':main()
