"""Run the locally packaged artifact through the public standalone launcher."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,json,os,pathlib,queue,shutil,socket,stat,subprocess,sys,tempfile,threading,urllib.parse
from compatibility import check,rpc
from correlation_lab import State,Handler,make_plan,ThreadingHTTPServer
from approval_lab import sse,next_prompt,decide
from package_plugin import sha256
BASE=pathlib.Path(__file__).resolve().parents[2]

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',required=True,type=pathlib.Path);p.add_argument('--plugin-jar',required=True,type=pathlib.Path);p.add_argument('--java',default='java');a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='mcp-package-lab-') as t:
        folder=pathlib.Path(t);private=folder/'secrets';private.mkdir(mode=0o700);token_file=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.state=State();threading.Thread(target=server.serve_forever,daemon=True).start();plan=make_plan(folder,server.server_port)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home),'--plugin-jar',str(a.plugin_jar),'--plan',str(plan),'--token-file',str(token_file),'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:item=json.loads(line)
                except ValueError:continue
                if item.get('ready'):q.put(item)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h and 'token' not in h and h['artifactSha256']==sha256(a.plugin_jar)
            mode=stat.S_IMODE(token_file.stat().st_mode);assert mode==0o600
            token=token_file.read_text().strip();url=h['mcpUrl'];info=check(url,token,'standalone');assert len(info['tools'])>=36 and len(info['revisionGuardedTools'])==15
            print('packaged launcher: authenticated expanded tools, 15 guarded; owner-only token file; redacted handshake',flush=True)
            def call(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=45)
            r=call('get_test_results',{'timeout_seconds':25});assert 'Total samples: 2, passed: 1, failed: 1' in r['content'][0]['text'],r
            scan_result=call('find_correlation_candidates',{});assert not scan_result['isError'];scan=json.loads(scan_result['content'][0]['text']);candidates=[c for c in scan['candidates'] if c['parameter'].lower()=='sessionid'];assert len(candidates)==1
            info=check(url,token,'standalone');args={'scan_id':scan['scanId'],'candidate_ids':[candidates[0]['id']],'expected_instance_id':info['instanceId'],'expected_revision':info['planRevision']}
            ready={'mcpUrl':url,'token':token};conn,response=sse(ready)
            with concurrent.futures.ThreadPoolExecutor(max_workers=1) as ex:
                f=ex.submit(call,'apply_correlation',args)
                try:
                    e=next_prompt(response);match=e['toolName']=='apply_correlation' and e['arguments']==args;assert decide(ready,e['confirmId'],match)==(200,{'ok':True}) and match
                    applied=f.result(timeout=15);assert not applied['isError'] and json.loads(applied['content'][0]['text'])['applied']==1,applied
                finally:response.close();conn.close()
            assert 'Total samples: 2, passed: 2, failed: 0' in call('get_test_results',{'timeout_seconds':25})['content'][0]['text']
            print('packaged runtime: stale literal 1/2 then approved correlation fresh 2/2',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=15)
            server.shutdown()
        assert proc.returncode==0 and not token_file.exists(),(proc.returncode,token_file.exists())
        with socket.socket() as sock:
            sock.settimeout(2); assert sock.connect_ex(('127.0.0.1',urllib.parse.urlsplit(url).port))!=0, 'Endpoint remained listening'
        print('standalone parent EOF stopped daemon, closed loopback endpoint and deleted owned token file',flush=True)
if __name__=='__main__':main()
