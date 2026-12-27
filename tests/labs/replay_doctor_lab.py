"""Actual native fresh-session baseline and repaired correlation replay; inspect through MCP."""
import argparse,csv,hashlib,http.server,json,os,pathlib,queue,subprocess,sys,tempfile,threading,urllib.parse,uuid,xml.etree.ElementTree as E
BASE=pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0,str(BASE));sys.path.insert(0,str(BASE/'scripts'))
from compatibility import check,rpc
from fixtures.advanced_lab import node,st,bo,ip,tx,http as http_sampler,assertcode,extract
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
class Handler(http.server.BaseHTTPRequestHandler):
    current=None;issued=[];checks=[]
    def log_message(self,*_):pass
    def do_GET(self):
        path=urllib.parse.urlsplit(self.path)
        if path.path=='/start':
            Handler.current=uuid.uuid4().hex;Handler.issued.append(Handler.current);data={'sessionId':Handler.current}
        else:
            supplied=urllib.parse.parse_qs(path.query).get('sid',[''])[0];ok=supplied==Handler.current;Handler.checks.append(ok);data={'ok':ok}
        content=json.dumps(data,separators=(',',':')).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(content)));self.end_headers();self.wfile.write(content)
def plan_file(root,port,name,patched):
    xml=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3');p,tree=node(E.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Flow')
    tg,g=node(tree,'ThreadGroup','ThreadGroupGui','Users');st(tg,'ThreadGroup.num_threads','1');st(tg,'ThreadGroup.ramp_time','1');st(tg,'ThreadGroup.on_sample_error','continue');bo(tg,'ThreadGroup.scheduler',False)
    loop=E.SubElement(tg,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true');bo(loop,'LoopController.continue_forever',False);st(loop,'LoopController.loops','1')
    txn=tx(g,'TXN_01_Session');g[0].find("boolProp[@name='TransactionController.parent']").text='true'
    a=http_sampler(txn,port,'HTTP_Start','GET','/start',auth=False);assertcode(a,'200')
    if patched:extract(a,'sessionId','$.sessionId','1','MISSING')
    b=http_sampler(txn,port,'HTTP_Check','GET','/check?sid='+('$'+'{sessionId}' if patched else 'stale-literal'),auth=False)
    ac,_=node(b,'ResponseAssertion','AssertionGui','Business accepted')
    values=E.SubElement(ac,'collectionProp',name='Asserion.test_strings');st(values,'1','{"ok":true}');st(ac,'Assertion.test_field','Assertion.response_data');bo(ac,'Assertion.assume_success',False);ip(ac,'Assertion.test_type',8)
    path=root/name;E.ElementTree(xml).write(path,encoding='utf-8',xml_declaration=True);return path
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='replay-doctor-fixture-') as t:
        root=pathlib.Path(t);private=root/'private';private.mkdir(mode=0o700)
        server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
        before=plan_file(root,server.server_port,'baseline.jmx',False);after=plan_file(root,server.server_port,'candidate.jmx',True)
        java_home=str(pathlib.Path(a.java).parent.parent);env={**os.environ,'JAVA_HOME':java_home,'FEATHER_WAND_TELEMETRY':'0'}
        def replay(plan,label):
            out=root/(label+'.jtl')
            subprocess.run([str(a.jmeter_home.resolve()/'bin/jmeter'),'-n','-t',str(plan),'-l',str(out),'-j',str(root/(label+'.log'))],env=env,cwd=root,check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
            return out
        b=replay(before,'baseline');c=replay(after,'candidate');assert Handler.checks==[False,True] and len(Handler.issued)==2 and Handler.issued[0]!=Handler.issued[1]
        tokenfile=private/'token'
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(after),'--token-file',str(tokenfile),'--workspace',str(root),'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def reader():
            for l in proc.stdout:
                try:d=json.loads(l)
                except ValueError:continue
                if d.get('ready'):q.put(d)
            q.put(None)
        threading.Thread(target=reader,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;url=h['mcpUrl'];token=tokenfile.read_text().strip();info=check(url,token,'standalone');assert len(info['tools'])>=69 and {'trace_variable_dependencies','diagnose_replay_failure','validate_correlation_replay'}<=set(info['tools'])
            def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=45)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],(name,r);return json.loads(r['content'][0]['text'])
            graph=call('trace_variable_dependencies',{'plan_file':'candidate.jmx','include_variable_names':True})
            session=next(x for x in graph['dependencies'] if x['variableName']=='sessionId')
            assert session['producers'] and session['consumers'][0]['hasPlausibleProducer']
            assert 'earlier_same_thread_group_candidate' in json.dumps(session)
            assert all(t not in json.dumps(graph) for t in Handler.issued)
            default=call('trace_variable_dependencies',{'plan_file':'candidate.jmx'});assert 'sessionId' not in json.dumps(default)
            failure=call('diagnose_replay_failure',{'jtl_file':'baseline.jtl','exclude_labels':['TXN_01_Session']})
            assert failure['firstFailures'][0]['label']=='HTTP_Check' and failure['firstFailures'][0]['responseCode']=='200' and 'business_assertion' in failure['firstFailures'][0]['failureClass'],failure
            args={'baseline_jtl':'baseline.jtl','baseline_sha256':sha(b),'candidate_jtl':'candidate.jtl','candidate_sha256':sha(c),'required_business_labels':['HTTP_Check'],'min_samples_per_label':1}
            verdict=call('validate_correlation_replay',args)
            assert verdict['observedCandidatePassed'] and verdict['observedImprovement'] and verdict['candidateOverallFailures']==0,verdict
            assert raw('validate_correlation_replay',{**args,'candidate_sha256':'0'*64})['isError']
            wrong=call('validate_correlation_replay',{**args,'required_business_labels':['unknown']});assert not wrong['observedCandidatePassed']
            assert len(Handler.issued)==2 and Handler.checks==[False,True],'Read-only result diagnosis unexpectedly replayed the plan'
            print("Replay Doctor:",len(info["tools"]),'tools; fresh native sessions differed; baseline HTTP 200 business assertion failed, candidate correlation passed; earlier producer identified, identifiers hidden by default; digest/population negatives; no tool reran traffic.',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=15)
            server.shutdown()
if __name__=='__main__':main()
