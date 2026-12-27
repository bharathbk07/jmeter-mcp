"""Native original GUI correlation: disposable local fixture only.

Default: test-only isolated Swing fixture gate (not packaged), checks denial and
approval. --manual uses unmodified production native confirmation dialogs.
"""
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import concurrent.futures
import argparse,csv,hashlib,json,os,pathlib,shutil,signal,socket,subprocess,tempfile,threading,time,xml.etree.ElementTree as ET
from compatibility import check,rpc,CompatibilityError
from correlation_lab import Handler,State,make_plan,ThreadingHTTPServer
from fixtures import advanced_lab as jmx
from package_plugin import jmeter_version
from run_standalone import validate_artifact

def fixture(folder,port):
    plan=make_plan(folder,port)
    tree=ET.parse(plan);gt=tree.getroot().find('./hashTree/hashTree/hashTree')
    elements=list(gt);assert len(elements)==4
    for e in elements:gt.remove(e)
    for i in range(2):
        tx,th=jmx.node(gt,'TransactionController','TransactionControllerGui',f'TXN_0{i+1}')
        jmx.bo(tx,'TransactionController.parent',True);jmx.bo(tx,'TransactionController.includeTimers',False)
        sampler,sh=elements[2*i:2*i+2]
        for e in list(sh):sh.remove(e)
        th.append(sampler);th.append(sh);jmx.assertcode(sh,'200')
        if i==1:
            assertion,_=jmx.node(sh,'ResponseAssertion','AssertionGui','Business success')
            coll=ET.SubElement(assertion,'collectionProp',name='Asserion.test_strings')
            jmx.st(coll,'1','"ok":true');jmx.st(assertion,'Assertion.test_field','Assertion.response_data');jmx.ip(assertion,'Assertion.test_type',16)
    tree.write(plan,encoding='utf-8',xml_declaration=True)
    return plan

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java-home',type=pathlib.Path,required=True);p.add_argument('--schema-output',type=pathlib.Path);p.add_argument('--manual',action='store_true');p.add_argument('--screenshot',type=pathlib.Path)
    a=p.parse_args();validate_artifact(a.plugin_jar.resolve());assert jmeter_version(a.jmeter_home.resolve())=='5.6.3'
    with tempfile.TemporaryDirectory(prefix='gui-correlation-fixture-') as t:
        root=pathlib.Path(t);jm=root/'jmeter';shutil.copytree(a.jmeter_home.resolve(),jm);shutil.copyfile(a.plugin_jar.resolve(),jm/'lib/ext'/a.plugin_jar.name)
        home=root/'home';home.mkdir(mode=0o700);folder=root/'fixture';folder.mkdir()
        delay=threading.Event();entered=threading.Event()
        class DelayedHandler(Handler):
            def do_GET(self):
                if delay.is_set():
                    entered.set();time.sleep(4)
                    return
                return super().do_GET()
        server=ThreadingHTTPServer(('127.0.0.1',0),DelayedHandler);server.state=State();threading.Thread(target=server.serve_forever,daemon=True).start()
        plan=fixture(folder,server.server_port);digest=hashlib.sha256(plan.read_bytes()).hexdigest()
        with socket.socket() as s:s.bind(('127.0.0.1',0));port=s.getsockname()[1]
        url=f'http://127.0.0.1:{port}/mcp';tokenfile=home/'.jmeter-ai/mcp-token'
        with (jm/'bin/user.properties').open('a') as f:f.write(f'\njmeter.ai.mcp.server.enabled={str(a.manual).lower()}\njmeter.ai.mcp.server.port={port}\njmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\njmeter.ai.agent.review.mode=review\nonload.expandtree=true\n')
        java=a.java_home.resolve();env={**os.environ,'JAVA_HOME':str(java),'PATH':str(java/'bin')+os.pathsep+os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','JVM_ARGS':f'-Duser.home={home} -Djmeter.mcp.run.allowed_origin=http://127.0.0.1:{server.server_port}'}
        out=(root/'gui.out').open('w')
        if a.manual:
            command=['bash',str(jm/'bin/jmeter'),'-t',str(plan),'-j',str(root/'gui.log')]
        else:
            classes=root/'classes';classes.mkdir()
            cp=os.pathsep.join([str(jm/'bin/ApacheJMeter.jar'),str(jm/'lib/ext'/a.plugin_jar.name),str(jm/'lib/*'),str(jm/'lib/ext/*')])
            src=_REPO/'tests/java/org/qainsights/jmeter/ai/mcpserver/GuiCorrelationFixtureMain.java'
            subprocess.run([str(java/'bin/javac'),'-proc:none','-cp',cp,'-d',str(classes),str(src)],check=True)
            command=[str(java/'bin/java'),f'-Duser.home={home}',f'-Djmeter.mcp.run.allowed_origin=http://127.0.0.1:{server.server_port}','-cp',cp+os.pathsep+str(classes),'org.qainsights.jmeter.ai.mcpserver.GuiCorrelationFixtureMain',str(root),str(port),str(plan),f'http://127.0.0.1:{server.server_port}']
        proc=subprocess.Popen(command,cwd=folder,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
        def raw(name,args,timeout=120):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=timeout)
        def call(name,args,timeout=120):
            r=raw(name,args,timeout);assert not r['isError'],(name,r['content'][0]['text']);return r['content'][0]['text']
        def snap():return json.loads(call('get_tree_state',{'depth':-1,'include_revision':True},20))
        def guard(s):return {'expected_instance_id':s['instanceId'],'expected_revision':s['planRevision']}
        def pick(scan):
            eligible=[c for c in scan['candidates'] if c['sourceSampler']=='Start session' and c['parameter'].lower()=='sessionid' and c['targetSamplers']==['Validate session']]
            assert len(eligible)==1,scan
            return eligible[0]['id']
        try:
            print('Fixture GUI PID group',proc.pid,flush=True)
            for _ in range(90):
                if proc.poll() is not None:raise RuntimeError('GUI exited')
                if tokenfile.is_file():
                    try:
                        token=tokenfile.read_text().strip();info=check(url,token,'embedded-gui')
                        if 'Correlation fixture' in snap()['tree']:break
                    except (OSError,ValueError,CompatibilityError):pass
                time.sleep(1)
            else:raise RuntimeError('GUI readiness timeout')
            assert info['guiCorrelationApplySupported'] is True
            schema=rpc(url,token,'tools/list')['tools'];assert len(schema)==60
            baseline=snap()
            if not a.manual:
                denied=raw('find_correlation_candidates',guard(baseline))
                assert denied['isError'] and not server.state.events and snap()==baseline,denied
                print('Denied probe: no HTTP traffic or native GUI changes.',flush=True)
            print('APPROVAL 1: synthetic exact loopback probe (Correlation fixture)',flush=True)
            first=json.loads(call('find_correlation_candidates',guard(baseline)));cid=pick(first)
            assert snap()==baseline and hashlib.sha256(plan.read_bytes()).hexdigest()==digest
            assert first['classification']=='two_session_differential_requires_fresh_business_replay' and len(server.state.events)==4
            assert len({e['token'] for e in server.state.events if e['action']=='start'})==2
            assert 'session-' not in json.dumps(first)
            assert not any(c['parameter']=='nonce' for c in first['candidates'])
            if not a.manual:
                denied=raw('apply_correlation',{'scan_id':first['scanId'],'candidate_ids':[cid],**guard(baseline)})
                assert denied['isError'] and snap()==baseline
                print('Denied apply: exact plan unchanged.',flush=True)
            print('First bounded probe returned one session candidate, no raw token and unchanged GUI/disk.',flush=True)
            if not a.manual:
                delay.set()
                with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                    pending=pool.submit(raw,'find_correlation_candidates',guard(baseline))
                    assert entered.wait(15),'No isolated request started'
                    call('stop_test',{})
                    cancelled=pending.result(timeout=15)
                    assert cancelled['isError'] and snap()==baseline,cancelled
                delay.clear()
                print('Cancelled isolated child: no candidate or GUI change.',flush=True)
            print('APPROVAL 2: new synthetic probe of same revision',flush=True)
            second=json.loads(call('find_correlation_candidates',guard(baseline)));cid2=pick(second)
            assert first['scanId']!=second['scanId'] and snap()==baseline
            print('APPROVAL 3: intentional old-scan rejection test on disposable fixture',flush=True)
            stale=raw('apply_correlation',{'scan_id':first['scanId'],'candidate_ids':[cid],**guard(baseline)})
            assert stale['isError'] and 'stale_scan' in stale['content'][0]['text'],stale
            assert snap()==baseline
            call('update_element_property',{'element_id':'Correlation fixture/Users','property':'ThreadGroup.ramp_time','value':'2',**guard(snap())})
            print('APPROVAL 4: intentional edited-revision rejection on disposable fixture',flush=True)
            changed=snap();stale=raw('apply_correlation',{'scan_id':second['scanId'],'candidate_ids':[cid2],**guard(changed)})
            assert stale['isError'] and 'stale_scan' in stale['content'][0]['text'],stale
            assert snap()==changed
            print('APPROVAL 5: fresh reviewed synthetic probe',flush=True)
            third=json.loads(call('find_correlation_candidates',guard(changed)));cid3=pick(third)
            print('APPROVAL 6: exact selected session candidate on disposable fixture',flush=True)
            applied=json.loads(call('apply_correlation',{'scan_id':third['scanId'],'candidate_ids':[cid3],**guard(snap())}))
            assert applied['applied']==1 and applied['validationRequired']
            edited=snap();assert edited['planDirty'] and 'Correlate ' in edited['tree']
            assert hashlib.sha256(plan.read_bytes()).hexdigest()==digest
            saved=folder/'gui-correlated.jmx';call('save_plan',{'file_path':str(saved),**guard(edited)})
            xml=ET.parse(saved).getroot();assert len(list(xml.iter('JSONPostProcessor')))==1
            assert len(list(xml.iter('TransactionController')))==2 and all(x.find("boolProp[@name='TransactionController.parent']").text=='true' for x in xml.iter('TransactionController'))
            print('Latest selection applied to live GUI only, native JSON extractor saved and parent sample flags unchanged.',flush=True)
            if a.screenshot:
                if a.screenshot.exists():raise FileExistsError(a.screenshot)
                swift_code=r"""import CoreGraphics
import Foundation
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly,.excludeDesktopElements],kCGNullWindowID) as? [[String:Any]] ?? []
for w in list {
    if let layer=w[kCGWindowLayer as String] as? Int, layer == 0,
       let bounds=w[kCGWindowBounds as String] as? [String:Any],
       let width=bounds["Width"] as? Double, width>600,
       let height=bounds["Height"] as? Double, height>350,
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
                if len(windows)!=1:raise RuntimeError('Cannot identify exactly one owned fixture window')
                subprocess.run(['/usr/sbin/screencapture','-x','-o','-l',str(windows[0]),str(a.screenshot.resolve())],check=True,timeout=15)

            offset=len(server.state.events)
            jtl=folder/'fresh.jtl'
            cli=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(saved),'-l',str(jtl),'-j',str(root/'cli.log')],cwd=folder,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=75)
            assert cli.returncode==0,cli.stdout
            rows=list(csv.DictReader(jtl.open()));assert len(rows)==4 and all(r['success']=='true' for r in rows),rows
            with server.state.lock:events=server.state.events[offset:]
            assert len(events)==2 and events[1]['ok'] and events[0]['token']==events[1]['token']
            print('Fresh native replay: 2 HTTP requests plus 2 parent rows passed; dynamic token consumed successfully.',flush=True)
            if a.schema_output:
                with a.schema_output.open('x',encoding='utf-8') as f:json.dump(sorted(schema,key=lambda x:x['name']),f,indent=2);f.write('\n')
        except Exception:
            print('GUI logs (synthetic fixture only):', (root/'gui.out').read_text()[-6000:],flush=True)
            if (root/'gui.log').exists():print((root/'gui.log').read_text()[-6000:],flush=True)
            raise
        finally:
            try:os.killpg(proc.pid,signal.SIGTERM)
            except ProcessLookupError:pass
            try:proc.wait(timeout=20)
            except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait(timeout=10)
            out.close();server.shutdown();server.server_close()
if __name__=='__main__':main()
