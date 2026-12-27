"""Packaged MCP managed execution acceptance on a bounded local HTTP fixture."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,copy,json,pathlib,queue,subprocess,sys,tempfile,threading,time,xml.etree.ElementTree as ET,hashlib
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from distributed_lab import plan as base_plan
from correlation_lab import make_plan
BASE=pathlib.Path(__file__).resolve().parents[2]
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def do_GET(self):
        time.sleep(.3)
        self.server.observed.append(self.path)
        self.send_response(500 if self.path=='/fail' else 200);self.send_header('Content-Length','0');self.end_headers()

def make(folder,port):
    plan=base_plan(folder,port);r=ET.parse(plan);root=r.getroot()
    root.find(".//stringProp[@name='LoopController.loops']").text='8'
    root.find(".//stringProp[@name='ThreadGroup.on_sample_error']").text='continue'
    req=root.find('.//HTTPSamplerProxy');req.set('testname','HTTP_01_Start');req.find("stringProp[@name='HTTPSampler.path']").text='/start'
    for parent in root.iter('hashTree'):
        if req in list(parent):
            req2=copy.deepcopy(req);req2.set('testname','HTTP_02_Check');req2.find("stringProp[@name='HTTPSampler.path']").text='/check'
            parent.append(req2);parent.append(copy.deepcopy(list(parent)[1]));break
    r.write(plan,encoding='utf-8',xml_declaration=True);return plan

def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='managed-mcp-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.observed=[];threading.Thread(target=server.serve_forever,daemon=True).start()
        plan=make(folder,server.server_port);initial=make_plan(folder,1)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(initial),'--token-file',str(tokenfile),'--workspace',str(folder),'--java',a.java,'--run-allowed-origin',f'http://127.0.0.1:{server.server_port}','--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];info=check(url,token,'standalone');identity=info['instanceId'];approved={'mcpUrl':url,'token':token}
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=30)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r;return json.loads(r['content'][0]['text'])
            def start(args,allow=True,expect_error=False):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'start_managed_run',args);e=next_prompt(resp);assert e['toolName']=='start_managed_run' and e['arguments']==args;assert decide(approved,e['confirmId'],allow)==(200,{'ok':True})
                        r=f.result(timeout=20)
                        if not allow or expect_error:assert r['isError'],r;return None
                        assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            def wait_run(rid,out,observe=False):
                live=False;end=time.monotonic()+60
                while time.monotonic()<end:
                    st=call('get_managed_run_status',{'run_id':rid});m=st.get('metrics',{})
                    if st['active'] and m.get('activeThreads',0)>0 and m.get('http',{}).get('count',0)>0:live=True
                    if not st['active']:
                        if st['state']=='failed':
                            log=folder/out/'native.log';print(log.read_text()[-4000:] if log.exists() else st,flush=True)
                        if observe:assert live,'No live completed sample observed'
                        return st
                    time.sleep(.2)
                raise AssertionError('Managed execution timeout')
            preview=call('preview_managed_run',{'plan_file':plan.name});assert preview['maximumHttpRequests']==16 and preview['maximumTransactions']==8,preview
            args={'plan_file':plan.name,'plan_sha256':preview['planSha256'],'output_dir':'denied','timeout_seconds':30}
            start(args,False);assert not (folder/'denied').exists() and not server.observed
            start({**args,'plan_sha256':'0'*64,'output_dir':'stale'},expect_error=True);assert not (folder/'stale').exists()
            bad=folder/'bad.jmx';bad.write_text(plan.read_text().replace('127.0.0.1','example.invalid'));assert raw('preview_managed_run',{'plan_file':bad.name})['isError']
            bad.write_text(plan.read_text().replace('/start','/${__groovy(1)}'));assert raw('preview_managed_run',{'plan_file':bad.name})['isError']
            args['output_dir']='good';r=start(args);rid=r['runId'];assert check(url,token,'standalone',identity)['instanceId']==identity
            assert raw('stop_managed_run',{'run_id':'wrong'})['isError']
            result=wait_run(rid,'good',True);assert result['state']=='completed',result;m=result['metrics'];assert m['transactions']['count']==8 and m['http']['count']==16 and m['businessPassed'],result
            assert len(server.observed)==16 and m['http']['errors']==0 and m['transactions']['errors']==0 and m['http']['p95Ms']>=250
            assert (folder/'good/native.jtl').is_file()
            print('Managed run: active threads and live completions observed; 8 parent transactions, 16 HTTP samples, no double counting; p95 and separate rates confirmed',flush=True)
            assert hashlib.sha256(plan.read_bytes()).hexdigest()==preview['planSha256']
            bad.write_text(plan.read_text().replace('/check','/fail'))
            bad_preview=call('preview_managed_run',{'plan_file':bad.name})
            r=start({**args,'plan_file':bad.name,'plan_sha256':bad_preview['planSha256'],'output_dir':'failing'});result=wait_run(r['runId'],'failing')
            assert result['state']=='completed' and not result['metrics']['businessPassed'] and result['metrics']['http']['errors']==8 and result['metrics']['transactions']['errors']==8,result
            print('Failure run: 8/16 HTTP errors and 8/8 business transaction failures; completion not mistaken for success',flush=True)
            r=start({**args,'output_dir':'cancelled'});rid=r['runId'];time.sleep(1);call('stop_managed_run',{'run_id':rid});result=wait_run(rid,'cancelled');assert result['state']=='cancelled',result
            print('Exact-run graceful stop, stale digest, denial, malformed target/function rejection and original JMX preservation verified',flush=True)
            longplan=folder/'long.jmx';rt=ET.parse(plan);rt.getroot().find(".//stringProp[@name='LoopController.loops']").text='50';rt.write(longplan,encoding='utf-8',xml_declaration=True)
            maxplan=call('preview_managed_run',{'plan_file':longplan.name});r=start({**args,'plan_file':longplan.name,'plan_sha256':maxplan['planSha256'],'output_dir':'timeout','timeout_seconds':5})
            result=wait_run(r['runId'],'timeout');assert result['state']=='timed_out' and result['metrics']['http']['count']<100,result
            print('Native hard duration bound: 50-loop plan stopped after 5-second budget and reported timed_out',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
