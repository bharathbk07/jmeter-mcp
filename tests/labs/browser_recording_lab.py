"""Actual isolated Chrome/Playwright user journey, two fresh sessions, MCP reconnect/stop."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,json,pathlib,queue,subprocess,sys,tempfile,threading,time
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import Handler,State,ThreadingHTTPServer,make_plan
BASE=pathlib.Path(__file__).resolve().parents[2]
class BrowserHandler(Handler):
    def do_GET(self):
        if self.path=='/':
            body=b'''<!doctype html><html><head><link rel="icon" href="data:,"></head><body><button id="checkout">Checkout</button><p id="result"></p><script>document.querySelector('#checkout').onclick=async()=>{let s=await (await fetch('/start?username=alice-demo')).json();let r=await(await fetch('/check?sessionId='+encodeURIComponent(s.sessionId))).json();document.querySelector('#result').textContent=r.ok?'Verified':'Failed';}</script></body></html>'''
            self.send_response(200);self.send_header('Content-Type','text/html');self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
        else:super().do_GET()
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',required=True,type=pathlib.Path);p.add_argument('--plugin-jar',required=True,type=pathlib.Path);p.add_argument('--java',default='java');p.add_argument('--node',required=True);p.add_argument('--playwright',required=True,type=pathlib.Path);p.add_argument('--chrome',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='mcp-browser-lab-') as t:
        folder=pathlib.Path(t);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        s=ThreadingHTTPServer(('127.0.0.1',0),BrowserHandler);s.state=State();threading.Thread(target=s.serve_forever,daemon=True).start();plan=make_plan(folder,s.server_port)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(plan),'--token-file',str(tokenfile),'--workspace',str(folder),'--java',a.java,'--browser-node',a.node,'--browser-playwright',str(a.playwright.resolve()),'--browser-script',str(BASE/'browser/record-har.cjs'),'--browser-executable',a.chrome,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];identity=check(url,token,'standalone')['instanceId'];approved={'mcpUrl':url,'token':token}
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=25)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r['content'][0]['text'];return json.loads(r['content'][0]['text'])
            def start(args):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'start_browser_recording',args);e=next_prompt(resp);match=e['toolName']=='start_browser_recording' and e['arguments']==args;assert decide(approved,e['confirmId'],match)==(200,{'ok':True}) and match
                        r=f.result(timeout=15);assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            for n in range(2):
                args={'start_url':f'http://127.0.0.1:{s.server_port}/','har_file':f'browser-{n}.har','experience_file':f'experience-{n}.json','duration_seconds':30,'headless':True,'steps':[{'action':'click','selector':'#checkout'},{'action':'wait_text','value':'Verified'}]}
                recorded=start(args);rid=recorded['recordingId'];deadline=time.monotonic()+25
                while time.monotonic()<deadline:
                    status=call('get_recording_status',{});assert status['recordingId']==rid
                    if status['state']=='recording':break
                    assert status['state']!='failed',status;time.sleep(.3)
                else:raise AssertionError('Chrome never reached recording ready')
                assert check(url,token,'standalone',identity)['instanceId']==identity
                assert raw('stop_browser_recording',{'recording_id':'wrong'})['isError'];call('stop_browser_recording',{'recording_id':rid})
                deadline=time.monotonic()+20
                while time.monotonic()<deadline:
                    status=call('get_recording_status',{})
                    if status['state']=='completed':break
                    assert status['state']!='failed',status;time.sleep(.25)
                else:raise AssertionError('HAR not flushed')
                har=json.loads((folder/args['har_file']).read_text());entries=har['log']['entries'];assert any('/start?' in x['request']['url'] for x in entries) and any('/check?' in x['request']['url'] for x in entries)
                assert (folder/args['har_file']).stat().st_mode & 0o077==0
                timing=call('analyze_browser_experience',{'experience_file':args['experience_file']});assert timing['available'] and timing['ttfbMs'] is not None and timing['domContentLoadedMs'] is not None,timing
                assert timing['cls'] is None or timing['cls']>=0
                assert 'alice-demo' not in json.dumps(timing)
                print('Actual browser experience timing', {k:timing[k] for k in ('lcpMs','cls','interactionLatencyMaxMs','ttfbMs')},flush=True)
                print('Actual isolated browser session',n+1,'recorded; MCP reconnected and exact recording ID stopped cleanly',flush=True)
            diff=call('analyze_multi_session_correlation',{'har_files':['browser-0.har','browser-1.har']});assert len(diff['candidates'])==1 and diff['candidates'][0]['producerField']=='response.body/sessionId',diff
            print('Actual two-browser HAR recordings → differential session propagation found; unused nonce ignored',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            s.shutdown()
if __name__=='__main__':main()
