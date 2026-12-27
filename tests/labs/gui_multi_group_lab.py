"""One native plan authored through authenticated MCP: two concurrent journeys, a shared
parent transaction, separate scoped listeners and explicit per-group result populations."""
import sys,pathlib,os,json,subprocess,tempfile,threading,time,signal,socket,shutil,csv,argparse
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
BASE=pathlib.Path(__file__).resolve().parents[2]
sys.path[:0]=[str(BASE),str(BASE/'scripts')]
from compatibility import check,rpc,CompatibilityError
from fixtures import advanced_lab as jmx
from package_plugin import jmeter_version
from run_standalone import validate_artifact

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--jmeter-home',required=True,type=pathlib.Path);p.add_argument('--plugin-jar',required=True,type=pathlib.Path)
    p.add_argument('--java-home',required=True,type=pathlib.Path);p.add_argument('--schema-output',type=pathlib.Path);p.add_argument('--screenshot',type=pathlib.Path)
    a=p.parse_args();validate_artifact(a.plugin_jar.resolve());assert jmeter_version(a.jmeter_home.resolve())=='5.6.3'
    with tempfile.TemporaryDirectory(prefix='gui-multi-group-fixture-') as tmp:
        root=pathlib.Path(tmp);jm=root/'jmeter';shutil.copytree(a.jmeter_home.resolve(),jm)
        shutil.copyfile(a.plugin_jar.resolve(),jm/'lib/ext'/a.plugin_jar.name)
        work=root/'fixture';work.mkdir();home=root/'home';home.mkdir(mode=0o700)
        events=[];lock=threading.Lock();barrier=threading.Barrier(2,timeout=5)
        class Handler(BaseHTTPRequestHandler):
            def log_message(self,*_):pass
            def do_GET(self):
                with lock:events.append(self.path)
                ok=True
                if self.path=='/shared':
                    try:barrier.wait()
                    except threading.BrokenBarrierError:ok=False
                elif self.path=='/b':ok=False
                body=json.dumps({'ok':ok},separators=(',',':')).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
        srv=ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=srv.serve_forever,daemon=True).start()
        xml=ET.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3')
        jmx.node(ET.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Multi group fixture')
        plan=work/'blank.jmx';ET.ElementTree(xml).write(plan,encoding='utf-8',xml_declaration=True)
        orig=plan.read_bytes()
        with socket.socket() as s:s.bind(('127.0.0.1',0));port=s.getsockname()[1]
        url=f'http://127.0.0.1:{port}/mcp';tf=home/'.jmeter-ai/mcp-token'
        with (jm/'bin/user.properties').open('a') as f:f.write('\njmeter.ai.mcp.server.enabled=false\njmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\nonload.expandtree=true\n')
        java=a.java_home.resolve();classes=root/'classes';classes.mkdir()
        cp=os.pathsep.join([str(jm/'bin/ApacheJMeter.jar'),str(jm/'lib/ext'/a.plugin_jar.name),str(jm/'lib/*'),str(jm/'lib/ext/*')])
        src=BASE/'tests/java/org/qainsights/jmeter/ai/mcpserver/GuiMultiGroupFixtureMain.java'
        subprocess.run([str(java/'bin/javac'),'-proc:none','-cp',cp,'-d',str(classes),str(src)],check=True)
        command=[str(java/'bin/java'),f'-Duser.home={home}',f'-Djmeter.mcp.workspace={work}','-cp',cp+os.pathsep+str(classes),'org.qainsights.jmeter.ai.mcpserver.GuiMultiGroupFixtureMain',str(root),str(port)]
        out=(root/'gui.out').open('w');proc=subprocess.Popen(command,cwd=work,env={**os.environ,'JAVA_HOME':str(java),'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0'},stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
        def raw(name,args,timeout=25):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=timeout)
        def call(name,args,timeout=25):
            r=raw(name,args,timeout);assert not r['isError'],(name,r['content'][0]['text'])
            return r['content'][0]['text']
        def snap():return json.loads(call('get_tree_state',{'depth':-1,'include_revision':True}))
        def guard(s):return {'expected_instance_id':s['instanceId'],'expected_revision':s['planRevision']}
        def edit(name,args):
            before=snap();r=call(name,{**args,**guard(before)});assert snap()['planRevision']>before['planRevision'],(name,r);return r
        def add(typ,parent,name,cfg=None):
            call('get_element_schema',{'element_type':typ})
            edit('add_element',{'element_type':typ,'parent_id':parent,'name':name,**({'config':cfg} if cfg is not None else {})})
            return parent+'/'+name
        def request(parent,label,path):
            r=add('HTTPSamplerProxy',parent,label,{'HTTPSampler.domain':'127.0.0.1','HTTPSampler.port':str(srv.server_port),'HTTPSampler.protocol':'http','HTTPSampler.path':path,'HTTPSampler.method':'GET'})
            add('ResponseAssertion',r,'HTTP status',{'Assertion.test_field':'Assertion.response_code','Assertion.test_type':8,'Asserion.test_strings':['200']})
            add('ResponseAssertion',r,'Business success',{'Assertion.test_field':'Assertion.response_data','Assertion.test_type':16,'Asserion.test_strings':['"ok":true']})
            return r
        try:
            for _ in range(75):
                if proc.poll() is not None:raise RuntimeError('GUI exited')
                if tf.is_file():
                    try:
                        token=tf.read_text().strip();info=check(url,token,'embedded-gui')
                        if 'Multi group fixture' in snap()['tree']:break
                    except (OSError,ValueError,CompatibilityError,AssertionError):pass
                time.sleep(1)
            else:raise RuntimeError('GUI not ready')
            assert info['guiSharedTransactionModulesSupported'] and info['guiScopedCsvListenerSupported']
            schema=rpc(url,token,'tools/list')['tools'];assert len(schema)==60
            root_id='Multi group fixture'
            frag=add('TestFragmentController',root_id,'Shared modules')
            shared=add('TransactionController',frag,'TXN_Shared',{'TransactionController.parent':True})
            request(shared,'HTTP_Shared','/shared')
            groups=['Journey A','Journey B']
            for group,tag in zip(groups,['A','B']):
                g=add('ThreadGroup',root_id,group,{'ThreadGroup.num_threads':'1','ThreadGroup.ramp_time':'0'})
                add('ModuleController',g,'Call shared',{'ModuleController.target_id':shared})
                tx=add('TransactionController',g,'TXN_'+tag,{'TransactionController.parent':True})
                request(tx,'HTTP_'+tag,'/'+tag.lower())
                add('SimpleDataWriter',g,group+' results',{'filename':tag+'.jtl'})
            add('SimpleDataWriter',root_id,'Combined results',{'filename':'all.jtl'})
            before=snap()
            bad=raw('add_element',{'element_type':'ModuleController','name':'Bad reference','parent_id':root_id+'/Journey A','config':{'ModuleController.target_id':root_id+'/Journey B/TXN_B'},**guard(before)})
            assert bad['isError'] and snap()==before,bad
            assert plan.read_bytes()==orig
            saved=work/'multi.jmx';edit('save_plan',{'file_path':str(saved)})
            native=ET.parse(saved).getroot()
            assert len(list(native.iter('ThreadGroup')))==2 and len(list(native.iter('TestFragmentController')))==1
            assert len(list(native.iter('ModuleController')))==2 and len(list(native.iter('ResultCollector')))==3
            assert len(list(native.iter('TransactionController')))==3
            for mod in native.iter('ModuleController'):
                assert [x.text for x in mod.find("collectionProp[@name='ModuleController.node_path']")][-3:]==[root_id,'Shared modules','TXN_Shared'],ET.tostring(mod)
            print('Native authoring: one Test Plan, two groups, shared parent transaction, two module references, three scoped listeners.',flush=True)
            if a.screenshot:
                if a.screenshot.exists():raise FileExistsError(a.screenshot)
                swift_code=r'''import CoreGraphics
import Foundation
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly,.excludeDesktopElements],kCGNullWindowID) as? [[String:Any]] ?? []
for w in list {
    if let layer=w[kCGWindowLayer as String] as? Int, layer == 0,
       let bounds=w[kCGWindowBounds as String] as? [String:Any],
       let width=bounds["Width"] as? Double, width>600,
       let height=bounds["Height"] as? Double, height>350,
       let pid=w[kCGWindowOwnerPID as String] as? Int,
       let id=w[kCGWindowNumber as String] as? Int { print("\(pid) \(id)") }
}
'''
                lines=subprocess.run(['swift','-e',swift_code],capture_output=True,text=True,timeout=45,check=True).stdout.splitlines()
                windows=[]
                for line in lines:
                    pid,wid=map(int,line.split())
                    try:
                        if os.getpgid(pid)==proc.pid:windows.append(wid)
                    except ProcessLookupError:pass
                if len(windows)!=1:raise RuntimeError('Cannot uniquely identify the fixture window')
                subprocess.run(['/usr/sbin/screencapture','-x','-o','-l',str(windows[0]),str(a.screenshot.resolve())],check=True,timeout=15)

            before=snap();denied=raw('run_test',guard(before));assert denied['isError'] and not events,denied
            print('Denied run: no HTTP traffic.',flush=True)
            call('run_test',guard(snap()))
            end=time.monotonic()+35
            while time.monotonic()<end:
                info=json.loads(call('get_execution_metrics',{}))
                if len(events)>=4 and not info['running'] and all((work/x).is_file() for x in ('all.jtl','A.jtl','B.jtl')):break
                time.sleep(.2)
            else:raise RuntimeError(('Run did not complete',events,info))
            # Wait for native listener final flush.
            time.sleep(.8)
            rows={name:list(csv.DictReader((work/name).open())) for name in ['all.jtl','A.jtl','B.jtl']}
            assert events.count('/shared')==2 and events.count('/a')==events.count('/b')==1 and not barrier.broken,events
            print('Native concurrent execution: two groups reached shared request barrier together; each ran its own request.',flush=True)
            args={'jtl_file':'all.jtl','thread_groups':groups,'parent_transaction_labels':['TXN_Shared','TXN_A','TXN_B'],'http_request_labels':['HTTP_Shared','HTTP_A','HTTP_B']}
            report=json.loads(call('analyze_jtl',args));print('Measured group counts:',[(x['threadGroup'],x['http']['samples'],x['transactions']['samples'],x['http']['errors'],x['transactions']['errors']) for x in report['threadGroups']],flush=True)
            assert report['http']['samples']==4 and report['transactions']['samples']==4 and report['http']['errors']==report['transactions']['errors']==1,report
            assert len(rows['all.jtl'])==8 and len(rows['A.jtl'])==len(rows['B.jtl'])==4, {k:len(v) for k,v in rows.items()}
            assert all(r['threadName'].startswith('Journey A ') for r in rows['A.jtl']) and all(r['threadName'].startswith('Journey B ') for r in rows['B.jtl'])
            x,y=report['threadGroups'];assert x['http']['samples']==2 and x['transactions']['samples']==2 and x['http']['errors']==0 and y['http']['errors']==1
            assert raw('analyze_jtl',{**args,'thread_groups':['Journey A']})['isError']
            assert raw('analyze_jtl',{**args,'http_request_labels':['HTTP_A']})['isError']
            assert raw('analyze_jtl',{**args,'parent_transaction_labels':['HTTP_A']})['isError']
            reused=raw('run_test',guard(snap()));assert reused['isError'] and 'listener_output_exists' in reused['content'][0]['text'],reused
            assert len(events)==4
            previous=snap();original_results=(work/'all.jtl').read_bytes()
            edit('update_element_property',{'element_id':root_id+'/Combined results','property':'filename','value':'all-next.jtl'})
            edit('update_element_property',{'element_id':root_id+'/Journey A/Journey A results','property':'filename','value':'A-next.jtl'})
            edit('update_element_property',{'element_id':root_id+'/Journey B/Journey B results','property':'filename','value':'B-next.jtl'})
            assert not (work/'all-next.jtl').exists() and len(list(csv.DictReader((work/'all.jtl').open())))==8
            stale=raw('run_test',guard(previous));assert stale['isError'] and 'stale_revision' in stale['content'][0]['text'] and len(events)==4,stale
            call('run_test',guard(snap()))
            end=time.monotonic()+35
            while time.monotonic()<end:
                if len(events)>=8 and not json.loads(call('get_execution_metrics',{}))['running'] and (work/'all-next.jtl').is_file():break
                time.sleep(.2)
            else:raise RuntimeError('Second concurrent run did not complete')
            time.sleep(.8)
            assert (work/'all.jtl').read_bytes()==original_results and len(list(csv.DictReader((work/'all-next.jtl').open())))==8
            assert events.count('/shared')==4 and events.count('/a')==events.count('/b')==2
            print('Second native concurrent run: new listener files, old combined JTL byte-identical; stale run guard rejected.',flush=True)
            parent_rows=[r for r in rows['all.jtl'] if r['label'].startswith('TXN_')]
            with (work/'parent-only.jtl').open('w',newline='') as f:
                writer=csv.DictWriter(f,fieldnames=list(parent_rows[0]));writer.writeheader();writer.writerows(parent_rows)
            parent_only=json.loads(call('analyze_jtl',{**args,'jtl_file':'parent-only.jtl'}))
            assert parent_only['http']['requestsPerSecond'] is None and parent_only['http']['observed'] is False and len(parent_only['unobservedHttpLabels'])==3
            print('Parent-only JTL: HTTP throughput unavailable, not falsely reported as zero.',flush=True)
            dashboard=json.loads(call('generate_html_dashboard',{'jtl_file':'all.jtl','output_dir':'html'},110))
            assert dashboard['status']=='generated' and (work/'html/index.html').is_file()
            print('Native HTML report generated from combined JTL.',flush=True)
            # Native serialization and headless reopen: verify module paths survive the process boundary.
            for group,tag in zip(groups,['A','B']):
                edit('update_element_property',{'element_id':root_id+'/'+group+'/'+group+' results','property':'filename','value':tag+'-reopen.jtl'})
            edit('update_element_property',{'element_id':root_id+'/Combined results','property':'filename','value':'all-reopen.jtl'})
            reopened=work/'multi-reopen.jmx';edit('save_plan',{'file_path':str(reopened)})
            env={**os.environ,'JAVA_HOME':str(java),'HOME':str(home),'JVM_ARGS':f'-Duser.home={home}','FEATHER_WAND_TELEMETRY':'0'}
            cli=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(reopened),'-j',str(root/'reopened.log')],cwd=work,env=env,capture_output=True,text=True,timeout=60)
            assert cli.returncode==0,cli.stdout
            assert events.count('/shared')==6 and events.count('/a')==events.count('/b')==3 and not barrier.broken
            readback=json.loads(call('analyze_jtl',{**args,'jtl_file':'all-reopen.jtl'}))
            assert readback['http']['samples']==readback['transactions']['samples']==4 and len(list(csv.DictReader((work/'all-reopen.jtl').open())))==8
            print('Saved single JMX reopened in stock native CLI: shared module paths resolved, all 8 rows recorded and analyzed.',flush=True)

            print('Native CSV listeners reconciled: 8 combined, 4 per group; distinct RPS/TPS; HTTP 200 business failure isolated to Journey B; wrong classifications rejected.',flush=True)
            if a.schema_output:
                with a.schema_output.open('x') as f:json.dump(sorted(schema,key=lambda q:q['name']),f,indent=2);f.write('\n')
        except Exception:
            if (work/'html.report.log').is_file():print('Native report log (synthetic):',(work/'html.report.log').read_text()[-10000:],flush=True)
            print('Synthetic GUI log:',(root/'gui.out').read_text()[-6000:],flush=True)
            if (root/'gui.log').is_file():print((root/'gui.log').read_text()[-6000:],flush=True)
            raise
        finally:
            try:os.killpg(proc.pid,signal.SIGTERM)
            except ProcessLookupError:pass
            try:proc.wait(timeout=15)
            except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL);proc.wait(timeout=10)
            out.close();srv.shutdown();srv.server_close()
if __name__=='__main__':main()
