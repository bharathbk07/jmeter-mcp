"""Actual packaged MCP exercise: native local TLS workers, reconnect and denial/stop."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,json,pathlib,queue,subprocess,sys,tempfile,threading,time
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import make_plan
BASE=pathlib.Path(__file__).resolve().parents[2]

def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='distributed-mcp-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token';plan=make_plan(folder,1)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(plan),'--token-file',str(tokenfile),'--workspace',str(folder),'--java',a.java,'--distributed-python',sys.executable,'--distributed-script',str(BASE/'scripts/distributed_lab.py'),'--distributed-jmeter-home',str(a.jmeter_home.resolve()),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try: x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];info=check(url,token,'standalone');identity=info['instanceId'];approved={'mcpUrl':url,'token':token}
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=40)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r;return json.loads(r['content'][0]['text'])
            def start(args,allow):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'start_local_distributed_check',args);e=next_prompt(resp)
                        assert e['toolName']=='start_local_distributed_check' and e['arguments']==args
                        assert decide(approved,e['confirmId'],allow)==(200,{'ok':True})
                        r=f.result(timeout=20)
                        if not allow:assert r['isError'];return None
                        assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            preview=call('preview_dynatrace_trace_query',{'trace_ids':['86b11c85e1bc1dc039252a95fd009d16'],'start_time':'2026-12-26T00:00:00Z','end_time':'2026-12-26T00:15:00Z'});assert preview['networkAccess'] is False and preview['defaultScanLimitGbytes']==1
            assert raw('preview_dynatrace_trace_query',{'trace_ids':['not-an-id'],'start_time':'2026-12-26T00:00:00Z','end_time':'2026-12-26T00:15:00Z'})['isError']
            print('Dynatrace preview available through actual MCP; no external tenant contacted',flush=True)
            start({'worker_count':2,'output_dir':'denied'},False);assert not (folder/'denied').exists()
            r=start({'worker_count':2,'output_dir':'proof'},True);rid=r['runId']
            assert check(url,token,'standalone',identity)['instanceId']==identity
            assert raw('stop_local_distributed_check',{'run_id':'wrong'})['isError']
            assert call('get_distributed_check_status',{'run_id':rid})['state']=='running'
            deadline=time.monotonic()+180
            while time.monotonic()<deadline:
                status=call('get_distributed_check_status',{'run_id':rid})
                if status['state']=='completed':break
                assert status['state']=='running',status
                time.sleep(.5)
            else:raise AssertionError('Distributed run not completed')
            result=status['result'];assert result['tls'] and result['missingWorkerRejected'] and result['parentRows']==2 and result['httpRows']==2 and result['observedWorkers']==['worker-1','worker-2'],result
            assert (folder/'proof/distributed.jtl').is_file()
            print('Actual MCP distributed check: 2 native TLS workers, 2 parent + 2 HTTP samples, missing worker fail-closed; approval and reconnect verified',flush=True)
            r=start({'worker_count':2,'output_dir':'cancelled'},True);rid=r['runId']
            call('stop_local_distributed_check',{'run_id':rid})
            end=time.monotonic()+40
            while time.monotonic()<end:
                status=call('get_distributed_check_status',{'run_id':rid})
                if status['state']=='cancelled':break
                time.sleep(.25)
            else:raise AssertionError('Cancellation failed')
            print('Exact-run cancellation verified; no uncontrolled execution',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=45)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
if __name__=='__main__':main()
