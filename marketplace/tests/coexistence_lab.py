"""Real stock JMeter GUI, manual toolbar start/stop, native local pairing, standard
header-managed MCP sessions. Synthetic fixture choices only; no external target."""
import argparse,json,os,pathlib,shutil,signal,socket,subprocess,tempfile,time,urllib.request,urllib.error,uuid
import xml.etree.ElementTree as E
BASE=pathlib.Path(__file__).resolve().parents[2]
import sys
sys.path.insert(0,str(BASE/'scripts'));sys.path.insert(0,str(BASE))
from package_plugin import jmeter_version
from run_standalone import validate_artifact
from fixtures import advanced_lab as jmx
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java-home',type=pathlib.Path,required=True);p.add_argument('--screenshot',type=pathlib.Path);p.add_argument('--upstream',type=pathlib.Path);p.add_argument('--schema-output',type=pathlib.Path);a=p.parse_args()
    assert jmeter_version(a.jmeter_home.resolve())=='5.6.3'
    with tempfile.TemporaryDirectory(prefix='gui-local-control-fixture-') as t:
        root=pathlib.Path(t);jm=root/'jmeter';shutil.copytree(a.jmeter_home.resolve(),jm)
        shutil.copyfile(a.plugin_jar.resolve(),jm/'lib/ext'/a.plugin_jar.name)
        if a.upstream:shutil.copyfile(a.upstream.resolve(),jm/'lib/ext'/a.upstream.name)
        home=root/'home';home.mkdir(mode=0o700);folder=root/'fixture';folder.mkdir()
        xml=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3');jmx.node(E.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Local MCP lifecycle fixture')
        E.ElementTree(xml).write(folder/'blank.jmx',encoding='utf-8',xml_declaration=True)
        replacement=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3');jmx.node(E.SubElement(replacement,'hashTree'),'TestPlan','TestPlanGui','Approved replacement fixture')
        E.ElementTree(replacement).write(folder/'replacement.jmx',encoding='utf-8',xml_declaration=True)
        with socket.socket() as s:s.bind(('127.0.0.1',0));port=s.getsockname()[1]
        url=f'http://127.0.0.1:{port}/mcp';java=a.java_home.resolve();classes=root/'classes';classes.mkdir()
        cp=os.pathsep.join([str(jm/'bin/ApacheJMeter.jar'),str(jm/'lib/ext'/a.plugin_jar.name),str(jm/'lib/*'),str(jm/'lib/ext/*')])
        src=BASE/'marketplace/tests/MarketplaceGuiFixtureMain.java'
        subprocess.run([str(java/'bin'/('javac.exe' if os.name=='nt' else 'javac')),'-proc:none','-cp',cp,'-d',str(classes),str(src)],check=True)
        out=(root/'gui.out').open('w');proc=subprocess.Popen([str(java/'bin'/('java.exe' if os.name=='nt' else 'java')),f'-Duser.home={home}','-cp',cp+os.pathsep+str(classes),'io.github.bharathbk07.jmetermcp.fixture.MarketplaceGuiFixtureMain',str(root),str(port)],cwd=folder,env={**{k:os.environ[k] for k in ('PATH','LANG','LC_ALL','DISPLAY','XAUTHORITY','TMPDIR','SYSTEMROOT','SystemRoot','TEMP','TMP','COMSPEC','WINDIR') if k in os.environ},'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0'},stdout=out,stderr=subprocess.STDOUT,start_new_session=os.name!='nt')
        opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
        def wait_for(state,timeout=45):
            end=time.monotonic()+timeout
            while time.monotonic()<end:
                try:
                    text=(root/'ready.txt').read_text()
                    if state in text and 'menu=true' in text and 'upstreamMenu=' in text:return text
                except FileNotFoundError:pass
                if proc.poll() is not None:raise RuntimeError('Native GUI exited')
                time.sleep(.15)
            raise RuntimeError('Native toolbar state did not arrive: '+state)
        def request(method='POST',rpc_method=None,params=None,session=None,extra=None,notification=False):
            body=None
            if rpc_method:
                obj={'jsonrpc':'2.0','method':rpc_method}
                if not notification:obj['id']=str(uuid.uuid4())
                if params is not None:obj['params']=params
                body=json.dumps(obj).encode()
            hdr={'Accept':'application/json, text/event-stream','Content-Type':'application/json'}
            if session:hdr.update({'Mcp-Session-Id':session,'MCP-Protocol-Version':'2025-03-26'})
            hdr.update(extra or {})
            req=urllib.request.Request(url,data=body,headers=hdr,method=method)
            try:
                with opener.open(req,timeout=40) as r:return r.status,r.headers,r.read()
            except urllib.error.HTTPError as e:return e.code,e.headers,e.read()
        init={'protocolVersion':'2025-03-26','clientInfo':{'name':'Disposable local MCP fixture','version':'1'},'capabilities':{}}
        def pair(choice):
            (root/'consent.txt').write_text(choice)
            return request(rpc_method='initialize',params=init)
        def tool(name,params=None):
            code,_,body=request(rpc_method='tools/call',params={'name':name,'arguments':params or {}},session=sid)
            assert code==200,(name,code,body);return json.loads(body)['result']
        def snapshot():
            r=tool('get_tree_state',{'depth':-1,'include_revision':True});assert not r['isError'];return json.loads(r['content'][0]['text'])
        def check_closed():
            try:
                with socket.create_connection(('127.0.0.1',port),timeout=.5):pass
            except OSError:return
            raise AssertionError('Port remained open')
        try:
            initial=wait_for('Start MCP');assert ('upstreamMenu=true' in initial)==bool(a.upstream),initial;print('Original Feather Wand menu visible:',bool(a.upstream),flush=True);assert 'running=false' in initial and 'state=Stopped' in initial and 'iconOnly=true' in initial;check_closed()
            print('Stock GUI startup: MCP menu and Start MCP toolbar button present, server OFF.',flush=True)
            (root/'command.txt').write_text('start');ready=wait_for('state=Ready');assert 'local=true' in ready and '85 tools exposed' in ready and 'iconOnly=true' in ready and ready.split('size=')[1].splitlines()[0]==initial.split('size=')[1].splitlines()[0]
            assert not (home/'.jmeter-ai/mcp-token').exists(),'Manual mode should not generate a bearer token file'
            print('Actual native Start button started only loopback MCP; no bearer-token file created.',flush=True)
            assert request(rpc_method='tools/list')[0]==400
            assert request(rpc_method='initialize',params=init,extra={'Origin':'https://other.example'})[0]==403
            assert request(rpc_method='initialize',params=init,extra={'Host':'other.example'})[0]==403
            assert request(rpc_method='initialize',params=init,extra={'Content-Type':'text/plain'})[0]==415
            assert not (root/'consent.txt').exists()
            code,hdr,_=pair('deny');assert code==403 and not hdr.get('Mcp-Session-Id'),code
            print('Unpaired access, cross-origin/host and invalid content-type rejected; native pairing denial refused.',flush=True)
            time.sleep(3.2)
            code,hdr,body=pair('allow');assert code==200,code;sid=hdr['Mcp-Session-Id'];assert len(sid)==43
            assert json.loads(body)['result']['serverInfo']['name']=='jmeter-mcp'
            assert request(rpc_method='tools/list',session=sid)[0]==400
            assert request(rpc_method='notifications/initialized',session=sid,notification=True)[0]==202
            code,_,body=request(rpc_method='tools/list',session=sid);assert code==200 and len(json.loads(body)['result']['tools'])==85
            tools=json.loads(body)['result']['tools']
            assert {x['name'] for x in tools}=={x['name'] for x in json.loads((BASE/'docs/tools-v0.14.json').read_text())}|{'validate_plan','diff_test_plans','preview_plan_patch','apply_plan_patch','checkpoint_plan','rollback_plan','trace_variable_dependencies','diagnose_replay_failure','validate_correlation_replay','validate_test_data','preview_population_plan','apply_population_plan','preflight_run','get_failed_samples','get_run_history','analyze_generator_health','preview_cluster_configuration','generate_cluster_configuration','verify_cluster_workers','preview_cluster_run','start_cluster_run','get_cluster_status','stop_cluster_run','analyze_browser_experience','analyze_observability_run'}
            if a.schema_output:
                with a.schema_output.open('x') as f:json.dump(sorted(tools,key=lambda t:t['name']),f,indent=2)
            info=json.loads(tool('get_runtime_info')['content'][0]['text']);assert info['ownerMode']=='embedded-gui' and info['guiManualLocalSessionMode'] and (home/'JMeter-MCP-Workspace').is_dir();assert {e['name'] for e in info['installedExtensions']}>={a.plugin_jar.name}|({a.upstream.name} if a.upstream else set())
            workspace=home/'JMeter-MCP-Workspace'
            shutil.copyfile(folder/'replacement.jmx',workspace/'progress-fixture.jmx')
            code,hdr,body=request(rpc_method='tools/call',params={'name':'validate_plan','arguments':{'plan_file':'progress-fixture.jmx'},'_meta':{'progressToken':'fixture-progress'}},session=sid)
            assert code==200 and hdr.get('Content-Type','').startswith('text/event-stream')
            events=[json.loads(line.removeprefix('data: ')) for line in body.decode().splitlines() if line.startswith('data: ')]
            assert len(events)==3 and events[0]['method']=='notifications/progress' and events[0]['params']['progressToken']=='fixture-progress' and events[0]['params']['progress']==0 and events[1]['params']['progress']==1 and not events[2]['result']['isError'],events
            print('Actual Streamable HTTP opt-in read-only progress SSE: exact token, start and finish notifications, final result.',flush=True)
            run='fixture-run';trace='a'*32;other='b'*32;ts='2026-12-28T00:02:00Z'
            (workspace/'spans.json').write_text(json.dumps([{'runId':run,'traceId':trace,'timestamp':ts,'service':'checkout','durationMs':240,'error':True},{'runId':'other','traceId':trace,'timestamp':ts,'service':'checkout','durationMs':999,'error':False}]))
            (workspace/'logs.json').write_text(json.dumps([{'runId':run,'traceId':trace,'timestamp':ts,'service':'checkout','level':'ERROR','message':'private-secret-not-returned'},{'runId':run,'traceId':other,'timestamp':ts,'service':'checkout','level':'INFO'}]))
            obs=json.loads(tool('analyze_observability_run',{'run_id':run,'trace_ids':[trace],'start_time':'2026-12-28T00:00:00Z','end_time':'2026-12-28T00:05:00Z','span_file':'spans.json','log_file':'logs.json'})['content'][0]['text'])
            assert obs['matchedTraceCount']==1 and obs['ignoredOutOfScopeRows']==2 and not obs['networkAccess'] and 'private-secret-not-returned' not in json.dumps(obs)
            print('Offline normalized span/log join matched the exact run/trace/time; unrelated rows excluded; no log values or tenant requests.',flush=True)
            assert request(method='GET',session=sid)[0]==405
            assert request(rpc_method='tools/list',session=sid,extra={'MCP-Protocol-Version':'unsupported'})[0]==400
            assert request(rpc_method='tools/list',session='x'*43)[0]==404
            original=snapshot()
            open_args={'file_path':str(folder/'replacement.jmx'),'expected_instance_id':original['instanceId'],'expected_revision':original['planRevision']}
            (root/'approval.txt').write_text('Deny')
            denied=tool('open_plan',open_args)
            assert denied['isError'] and not (root/'approval.txt').exists(),denied
            assert snapshot()==original,'Denied open changed the native plan'
            (root/'approval.txt').write_text('Allow')
            approved=tool('open_plan',open_args)
            assert not (root/'approval.txt').exists(),approved
            if approved['isError']:
                assert 'confirm_required' in approved['content'][0]['text'],approved
                assert snapshot()==original,'Non-force dirty open changed fixture'
                # The initial synthetic native fixture may be dirty. Only here, explicitly
                # authorize discarding its disposable contents; never force a user plan.
                (root/'approval.txt').write_text('Allow')
                approved=tool('open_plan',{**open_args,'force':True})
            assert not approved['isError'] and not (root/'approval.txt').exists(),approved
            before=snapshot();assert 'Approved replacement fixture' in before['tree'] and before['planRevision']>original['planRevision']
            print('Actual native open_plan approval dialog: Deny preserved exact tree; Allow opened replacement plan.',flush=True)
            result=tool('add_element',{'parent_id':'Approved replacement fixture' ,'element_type':'ThreadGroup','name':'Session fixture group','expected_instance_id':before['instanceId'],'expected_revision':before['planRevision']})
            assert not result['isError'],result
            after=snapshot();assert 'Session fixture group' in after['tree'] and after['planRevision']>before['planRevision']
            print('Allowed native session, negotiated ID, 85 tools, live bounded native edit and missing-version/session negatives.',flush=True)
            if a.screenshot:
                if a.screenshot.exists():raise FileExistsError(a.screenshot)
                # Render the actual owned Swing content pane in its fixture JVM, not the desktop.
                (root/'capture.txt').write_text('capture')
                until=time.monotonic()+10
                while time.monotonic()<until and not (root/'capture.png').is_file():time.sleep(.15)
                if not (root/'capture.png').is_file():raise RuntimeError('Fixture native GUI rendering unavailable')
                time.sleep(.3);shutil.copyfile(root/'capture.png',a.screenshot)
            # Stop the MCP listener while keeping the same native unsaved tree.
            old_sid=sid;(root/'command.txt').write_text('stop');assert 'running=false' in wait_for('Start MCP')
            check_closed();assert proc.poll() is None
            print('Actual Stop button closed the port while JMeter remained open.',flush=True)
            (root/'command.txt').write_text('start');ready=wait_for('state=Ready');assert 'local=true' in ready and '85 tools exposed' in ready and 'iconOnly=true' in ready and ready.split('size=')[1].splitlines()[0]==initial.split('size=')[1].splitlines()[0]
            assert request(rpc_method='tools/list',session=old_sid)[0]==404
            code,hdr,_=pair('allow');assert code==200;sid=hdr['Mcp-Session-Id'];assert sid!=old_sid
            assert request(rpc_method='notifications/initialized',session=sid,notification=True)[0]==202
            reopened=snapshot();assert 'Session fixture group' in reopened['tree'] and reopened['instanceId']!=before['instanceId']
            assert request(method='DELETE',session=sid)[0]==204 and request(rpc_method='tools/list',session=sid)[0]==404
            (root/'command.txt').write_text('stop');wait_for('Start MCP');check_closed()
            print('Restart revokes old sessions, preserves unsaved native plan, new approval succeeds, DELETE revokes new session.',flush=True)
        except Exception:
            print('Fixture GUI:',(root/'gui.out').read_text()[-5000:],flush=True)
            if (root/'gui.log').exists():print((root/'gui.log').read_text()[-5000:],flush=True)
            raise
        finally:
            try:proc.terminate() if os.name=='nt' else os.killpg(proc.pid,signal.SIGTERM)
            except ProcessLookupError:pass
            try:proc.wait(timeout=20)
            except subprocess.TimeoutExpired:proc.kill() if os.name=='nt' else os.killpg(proc.pid,signal.SIGKILL);proc.wait(timeout=10)
            out.close()
if __name__=='__main__':main()
