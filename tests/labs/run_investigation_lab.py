"""Native approved managed run lifecycle, preflight, persistent metadata and failure/health evidence."""
import argparse,concurrent.futures,hashlib,http.server,json,pathlib,queue,subprocess,sys,tempfile,threading,time,xml.etree.ElementTree as E
BASE=pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0,str(BASE));sys.path.insert(0,str(BASE/'scripts'))
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from fixtures.advanced_lab import node,st,bo,tx,http as sampler,assertcode
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
class Handler(http.server.BaseHTTPRequestHandler):
    hits=0
    def log_message(self,*_):pass
    def do_GET(self):
        Handler.hits+=1
        b=b'{"ok":true}';self.send_response(200);self.send_header('Content-Length',str(len(b)));self.end_headers();self.wfile.write(b)
def plan(root,port,name,expected):
    xml=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3');p,tree=node(E.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Synthetic run')
    tg,g=node(tree,'ThreadGroup','ThreadGroupGui','Users');st(tg,'ThreadGroup.num_threads','1');st(tg,'ThreadGroup.ramp_time','1');st(tg,'ThreadGroup.on_sample_error','continue');bo(tg,'ThreadGroup.scheduler',False)
    loop=E.SubElement(tg,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true');bo(loop,'LoopController.continue_forever',False);st(loop,'LoopController.loops','1')
    txn=tx(g,'TXN_Health');g[0].find("boolProp[@name='TransactionController.parent']").text='true'
    request=sampler(txn,port,'HTTP_Health','GET','/health',auth=False);assertcode(request,expected)
    file=root/name;E.ElementTree(xml).write(file,encoding='utf-8',xml_declaration=True);return file
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='run-investigation-fixture-') as t:
        root=pathlib.Path(t);private=root/'private';private.mkdir(mode=0o700);(root/'runs').mkdir()
        server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start();origin='http://127.0.0.1:'+str(server.server_port)
        good=plan(root,server.server_port,'good.jmx','200');bad=plan(root,server.server_port,'bad.jmx','404');unsafe=plan(root,server.server_port+1,'unsafe.jmx','200')
        tokenfile=private/'token'
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(good),'--token-file',str(tokenfile),'--workspace',str(root),'--run-allowed-origin',origin,'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def reader():
            for l in proc.stdout:
                try:d=json.loads(l)
                except ValueError:continue
                if d.get('ready'):q.put(d)
            q.put(None)
        threading.Thread(target=reader,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;url=h['mcpUrl'];token=tokenfile.read_text().strip();info=check(url,token,'standalone');assert len(info['tools'])>=76
            def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=80)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],(name,r);return json.loads(r['content'][0]['text'])
            assert call('preflight_run',{'plan_file':'good.jmx','plan_sha256':sha(good)})['readyForBoundedManagedPreview']
            assert not call('preflight_run',{'plan_file':'unsafe.jmx','plan_sha256':sha(unsafe)})['readyForBoundedManagedPreview']
            assert raw('preflight_run',{'plan_file':'good.jmx','plan_sha256':'0'*64})['isError']
            assert call('get_run_history',{'history_root':'runs'})['recordedRuns']==0 and Handler.hits==0
            def execute(file,label):
                args={'plan_file':file.name,'plan_sha256':sha(file),'output_dir':'runs/'+label,'timeout_seconds':15}
                session={'mcpUrl':url,'token':token};conn,response=sse(session)
                with concurrent.futures.ThreadPoolExecutor(max_workers=1) as ex:
                    pending=ex.submit(raw,'start_managed_run',args)
                    try:
                        e=next_prompt(response);match=e['toolName']=='start_managed_run' and e['arguments']==args;assert decide(session,e['confirmId'],match)==(200,{'ok':True}) and match
                        r=pending.result(timeout=25);assert not r['isError'],r;s=json.loads(r['content'][0]['text'])
                    finally:response.close();conn.close()
                deadline=time.monotonic()+45
                while s['active'] and time.monotonic()<deadline:
                    time.sleep(.3);s=call('get_managed_run_status',{'run_id':s['runId']})
                assert not s['active'] and s['state']=='completed',s
                return s
            first=execute(good,'good');assert first['metrics']['businessPassed']
            second=execute(bad,'bad');assert not second['metrics']['businessPassed']
            failure=call('get_failed_samples',{'jtl_file':second['nativeJtl'],'exclude_labels':['TXN_Health']});assert failure['failedRowsObserved']==1 and failure['failedRows'][0]['responseCode']=='200' and 'http_success' in failure['failedRows'][0]['category'],failure
            history=call('get_run_history',{'history_root':'runs'});assert history['recordedRuns']==2 and {x['runId'] for x in history['runs']}=={first['runId'],second['runId']}
            assert {x['businessPassed'] for x in history['runs']}=={True,False}
            health=call('analyze_generator_health',{'status_file':'runs/bad/status.json'});assert health['scope']=='recorded_managed_child_snapshot' and health['metrics']['heapMaxBytes']>0
            assert call('analyze_generator_health',{})['scope']=='current_owner_jvm'
            assert Handler.hits==2
            print("Run Investigation:",len(info["tools"]),'tools; blocked unauthorized plan/stale digest; two actually approved managed runs, one pass one HTTP-200 failed assertion; both run manifests retained; child JVM metrics and redacted failed samples available; no additional traffic.',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=15)
            server.shutdown()
if __name__=='__main__':main()
