"""Bounded local qualification of the expanded packaged MCP toolkit."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,csv,json,os,pathlib,queue,subprocess,sys,tempfile,threading,time,concurrent.futures,urllib.request,urllib.parse,xml.etree.ElementTree as ET
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import State,Handler,make_plan,ThreadingHTTPServer
BASE=pathlib.Path(__file__).resolve().parents[2]
class SlowHandler(Handler):
    def do_GET(self):
        time.sleep(0.5)
        super().do_GET()
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',default='java');a=p.parse_args()
    jm=a.jmeter_home.resolve();jar=a.plugin_jar.resolve()
    with tempfile.TemporaryDirectory(prefix='mcp-engineering-lab-') as tmp:
        folder=pathlib.Path(tmp);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),SlowHandler);server.state=State();threading.Thread(target=server.serve_forever,daemon=True).start();plan=make_plan(folder,server.server_port)
        base=f'http://127.0.0.1:{server.server_port}'
        # Two real independent sessions, with actual dynamic responses and consumer reuse.
        opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
        def capture(name):
            entries=[]
            def request(path,query):
                qs=urllib.parse.urlencode(query);url=f'{base}{path}?{qs}'
                with opener.open(url,timeout=4) as response:
                    body=response.read().decode()
                    entries.append({'startedDateTime':'2026-12-27T00:00:00.000Z','time':1,'request':{'method':'GET','url':url,'httpVersion':'HTTP/1.1','headers':[],'queryString':[{'name':k,'value':v} for k,v in query.items()],'cookies':[],'headersSize':-1,'bodySize':0},'response':{'status':response.status,'statusText':'OK','httpVersion':'HTTP/1.1','headers':[],'cookies':[],'content':{'size':len(body),'mimeType':'application/json','text':body},'redirectURL':'','headersSize':-1,'bodySize':len(body)},'cache':{},'timings':{'send':0,'wait':1,'receive':0}})
                    return json.loads(body)
            session=request('/start',{'username':'alice-demo'})['sessionId'];assert request('/check',{'sessionId':session})['ok']
            (folder/name).write_text(json.dumps({'log':{'version':'1.2','creator':{'name':'local test','version':'1'},'entries':entries}}))
        capture('one.har');capture('two.har')
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(jm),'--plugin-jar',str(jar),'--plan',str(plan),'--token-file',str(tokenfile),'--workspace',str(folder),'--run-allowed-origin',base,'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;url=h['mcpUrl'];token=tokenfile.read_text().strip()
            info=check(url,token,'standalone');assert info['bridgeVersion']=='0.15.0';print('Expanded actual MCP tool count:',len(info['tools']),flush=True)
            def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=110)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],(name,r['content'][0]['text']);return json.loads(r['content'][0]['text'])
            diff=call('analyze_multi_session_correlation',{'har_files':['one.har','two.har']});assert diff['sessions']==2 and len(diff['candidates'])==1 and diff['candidates'][0]['producerField']=='response.body/sessionId' and diff['candidates'][0]['consumerField']=='query/sessionId',diff
            assert 'session-' not in json.dumps(diff);print('Differential: two real fresh-session captures; required propagated session ID identified, unused nonce not flagged, no values returned',flush=True)
            assert raw('analyze_multi_session_correlation',{'har_files':['one.har','one.har']})['isError']
            draft=call('convert_har_to_jmx',{'har_file':'one.har','har_files':['one.har','two.har'],'output_jmx':'correlated.jmx','transaction_name':'TXN_01_Login_Session','business_assertions':[{'request_index':2,'json_path':'$.ok','expected':'true'}]})
            assert draft['requests']==2 and draft['parentTransaction'] and draft['correlationsApplied']==1 and draft['businessAssertions']==1,draft
            root=ET.parse(folder/'correlated.jmx').getroot();tree=root.find('hashTree');assert tree[0].tag=='TestPlan';assert tree[1][0].tag=='ThreadGroup';txn=tree[1][1][0];assert txn.tag=='TransactionController' and txn.find("boolProp[@name='TransactionController.parent']").text=='true'
            reqtree=tree[1][1][1];assert reqtree[0].tag=='HTTPSamplerProxy' and reqtree[2].tag=='HTTPSamplerProxy';assert any('ResponseAssertion' in x.tag for x in reqtree[1]) and any('JSONPostProcessor' in x.tag for x in reqtree[1]);assert any('JSONPathAssertion' in x.tag for x in reqtree[3])
            print('Native JMX: Test Plan → Thread Group → named parent Transaction Controller → 2 HTTP requests with sibling response assertion, JSON extractor and explicit business assertion',flush=True)
            managed=call('preview_managed_run',{'plan_file':'correlated.jmx'});assert managed['maximumHttpRequests']==2 and managed['maximumTransactions']==1,managed
            print('Generated HAR-native JMX accepted by managed execution profile',flush=True)
            def managed_start(filename,digest,out):
                args={'plan_file':filename,'plan_sha256':digest,'output_dir':out,'timeout_seconds':30}
                approval={'mcpUrl':url,'token':token};conn,resp=sse(approval)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        future=pool.submit(raw,'start_managed_run',args);event=next_prompt(resp)
                        assert event['toolName']=='start_managed_run' and event['arguments']==args
                        assert decide(approval,event['confirmId'],True)==(200,{'ok':True})
                        r=future.result(timeout=20);assert not r['isError'],r;rid=json.loads(r['content'][0]['text'])['runId']
                finally:resp.close();conn.close()
                end=time.monotonic()+45
                while time.monotonic()<end:
                    status=call('get_managed_run_status',{'run_id':rid})
                    if not status['active']:
                        if status['state']=='failed':
                            log=folder/out/'native.log';print(log.read_text()[-3000:] if log.exists() else status)
                        return status
                    time.sleep(.25)
                raise AssertionError('Managed HAR replay did not terminate')
            before=len(server.state.events)
            managed_result=managed_start('correlated.jmx',managed['planSha256'],'har-managed')
            assert managed_result['state']=='completed' and managed_result['metrics']['businessPassed'] and managed_result['metrics']['http']['count']==2 and managed_result['metrics']['transactions']['count']==1,managed_result
            events=server.state.events[before:];assert len(events)==2 and events[0]['token']==events[1]['token'] and events[1]['ok']
            print('Actual managed HAR replay: fresh correlation, 2 HTTP samples + 1 parent transaction passed',flush=True)
            assert raw('convert_har_to_jmx',{'har_file':'one.har','output_jmx':'correlated.jmx'})['isError']
            before=len(server.state.events);run=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(folder/'correlated.jmx'),'-l',str(folder/'run.jtl'),'-j',str(folder/'native.log')],cwd=folder,env=os.environ,capture_output=True,text=True,timeout=60)
            assert run.returncode==0,run.stdout[-2000:];events=server.state.events[before:];assert len(events)==2 and events[0]['action']=='start' and events[1]['action']=='check' and events[1]['ok'] and events[0]['token']==events[1]['token'],events
            rows=list(csv.DictReader((folder/'run.jtl').open()));assert rows and all(r['success']=='true' for r in rows),rows
            print('Fresh native CLI replay: parent transaction passed and a new session token was consumed successfully',flush=True)
            stats=call('analyze_jtl',{'jtl_file':'run.jtl'});assert stats['samples']==len(rows) and stats['errors']==0
            assert raw('analyze_jtl',{'jtl_file':'../outside.jtl'})['isError']
            # Deliberately adversarial and deterministic baseline/candidate, independent of native run timings.
            for name,elapsed,ok in [('base.jtl',[100,200,300],['true','true','true']),('candidate.jtl',[100,300,900],['true','false','true'])]:
                with (folder/name).open('w',newline='') as f:
                    w=csv.writer(f);w.writerow(['timeStamp','elapsed','label','responseCode','success'])
                    for i,v in enumerate(elapsed):w.writerow([1700000000000+1000*i,v,'API',200,ok[i]])
            cmp=call('compare_baseline',{'baseline_jtl':'base.jtl','candidate_jtl':'candidate.jtl'});assert cmp['delta']['p95Ms']==600 and cmp['delta']['errorPct']>33
            sla=call('validate_sla',{'jtl_file':'candidate.jtl','min_samples':3,'max_p95_ms':500,'max_error_pct':0});assert sla['status']=='fail',sla
            assert call('validate_sla',{'jtl_file':'base.jtl','min_samples':4,'max_p95_ms':500})['status']=='insufficient_samples'
            errors=call('investigate_errors',{'jtl_file':'candidate.jtl'});assert errors['failureGroups'][0]['count']==1 and errors['failureGroups'][0]['labelAndCode']=='API | 200'
            report=call('generate_html_dashboard',{'jtl_file':'run.jtl','output_dir':'native-dashboard'});assert report['status']=='generated' and (folder/'native-dashboard/index.html').is_file()
            workload=call('calculate_workload',{'iteration_seconds':61.45,'think_seconds':0,'pacing_seconds':12.5,'pacing_mode':'minimum_cycle','target_per_second':500/3600,'transactions_per_iteration':1,'duration_seconds':3600});assert workload['estimatedUsers']==9
            print('JTL, SLA negative, baseline delta +600ms, HTTP 200 business failure, native HTML dashboard and minimum-cycle pacing: verified',flush=True)
            live=call('get_execution_metrics',{'jtl_file':'run.jtl'});assert live['observedJtl']['samples']==len(rows) and live['activeThreads']==0
            with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                future=pool.submit(raw,'get_test_results',{'timeout_seconds':25})
                deadline=time.monotonic()+25; observed=False
                while not future.done() and time.monotonic()<deadline:
                    counts=call('get_execution_metrics',{})
                    if counts['running'] and counts['activeThreads']>0: observed=True;break
                    time.sleep(0.1)
                result=future.result(timeout=30);assert not result['isError'],result
                assert observed, 'No running native thread observed'
                assert call('get_execution_metrics',{})['activeThreads']==0
            print('Live native metrics: observed active thread during concurrent MCP execution and zero after completion',flush=True)
            fp=info['pluginInventorySha256'];m={'pluginInventorySha256':fp,'workers':[{'workerId':'a','threads':60,'jmeterVersion':'5.6.3','javaFeature':21,'pluginInventorySha256':fp,'dataSha256':'1'*64},{'workerId':'b','threads':40,'jmeterVersion':'5.6.3','javaFeature':21,'pluginInventorySha256':fp,'dataSha256':'2'*64}]}
            (folder/'workers.json').write_text(json.dumps(m));assert call('validate_distributed_manifest',{'manifest_file':'workers.json','expected_total_threads':100})['manifestConsistent']
            assert not call('validate_distributed_manifest',{'manifest_file':'workers.json','expected_total_threads':120})['manifestConsistent']
            (folder/'traces.json').write_text(json.dumps([{'traceId':'demo-a','service':'api','durationMs':200,'error':False},{'traceId':'demo-a','service':'db','durationMs':150,'error':True}]))
            evidence=call('analyze_dynatrace_evidence',{'trace_file':'traces.json'});assert evidence['distinctTraceIds']==1 and len(evidence['services'])==2
            print('Distributed manifest consistency/negative and offline trace evidence: verified; not live RMI or Dynatrace tenant tests',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
