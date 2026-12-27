"""Three actual fresh HAR sessions, native boundary/header/JSON/cookie correlation,
multiple transaction controllers, and fresh positive/negative native replay."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,csv,http.client,json,os,pathlib,queue,subprocess,sys,tempfile,threading,time,urllib.parse,uuid,xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import make_plan
BASE=pathlib.Path(__file__).resolve().parents[2]
def new(prefix):return prefix+'-'+uuid.uuid4().hex+'+a/='
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def send(self,status,body,mime='application/json',extra=()):
        data=body.encode() if isinstance(body,str) else json.dumps(body,separators=(',',':')).encode()
        self.send_response(status);self.send_header('Content-Type',mime);self.send_header('Content-Length',str(len(data)))
        for k,v in extra:self.send_header(k,v)
        self.end_headers();self.wfile.write(data)
    def data(self):
        cookie=self.headers.get('Cookie','');session=next((v.split('=',1)[1] for v in cookie.split('; ') if v.startswith('sid=')),None)
        return session,self.server.sessions.get(session,{})
    def do_GET(self):
        with self.server.lock:
            if self.path=='/bootstrap':
                sid=new('session');state={'id':sid,'requestToken':new('request'),'flow':new('flow'),'csrf':new('csrf'),'formId':new('form')};self.server.sessions[sid]=state
                self.server.events.append(('bootstrap',True,sid))
                self.send(200,{'requestToken':state['requestToken'],'unusedNonce':new('unused')},extra=[('X-Flow-ID',state['flow']),('Set-Cookie',f'sid={sid}; Path=/; HttpOnly')]);return
            sid,state=self.data()
            if self.path=='/form':
                ok=bool(state) and self.headers.get('X-Flow-ID')==state.get('flow');self.server.events.append(('form',ok,sid))
                self.send(200 if ok else 400,'<html><form><input type="hidden" name="csrf" value="'+state.get('csrf','invalid')+'"></form></html>','text/html');return
            self.send(404,{'ok':False})
    def do_POST(self):
        body=self.rfile.read(int(self.headers.get('Content-Length','0')))
        with self.server.lock:
            sid,state=self.data()
            if self.path=='/submit-form':
                data=urllib.parse.parse_qs(body.decode());ok=bool(state) and data.get('csrf')==[state.get('csrf')] and data.get('requestToken')==[state.get('requestToken')]
                self.server.events.append(('submit-form',ok,sid));self.send(200,{'ok':ok,'formId':state.get('formId','invalid')});return
            if self.path=='/submit-json':
                try:data=json.loads(body)
                except ValueError:data={}
                ok=bool(state) and self.headers.get('X-Flow-ID')==state.get('flow') and data.get('formId')==state.get('formId') and data.get('nested',{}).get('requestToken')==state.get('requestToken')
                self.server.events.append(('submit-json',ok,sid));self.send(200,{'ok':ok});return
            self.send(404,{'ok':False})

def capture(folder,port,name):
    entries=[];base=f'http://127.0.0.1:{port}'
    def request(method,path,headers=None,body=None,params=None,explicit_cookies=False):
        headers=headers or {};conn=http.client.HTTPConnection('127.0.0.1',port,timeout=5);conn.request(method,path,body=body,headers=headers);resp=conn.getresponse();data=resp.read().decode();rh=resp.getheaders();conn.close()
        def fields(pairs):return [{'name':k,'value':v} for k,v in pairs]
        req={'method':method,'url':base+path,'httpVersion':'HTTP/1.1','headers':fields(headers.items()),'queryString':[],'cookies':[],'headersSize':-1,'bodySize':len(body or '')}
        if explicit_cookies and headers.get('Cookie'):req['cookies']=[{'name':'sid','value':headers['Cookie'].split('=',1)[1]}]
        if body is not None:req['postData']={'mimeType':headers['Content-Type'],'text':body};req['postData'].update({'params':fields(params.items())} if params else {})
        response={'status':resp.status,'statusText':resp.reason,'headers':fields(rh),'cookies':[],'content':{'size':len(data),'mimeType':dict(rh)['Content-Type'],'text':data},'redirectURL':'','headersSize':-1,'bodySize':len(data)}
        if explicit_cookies and dict(rh).get('Set-Cookie'):response['cookies']=[{'name':'sid','value':dict(rh)['Set-Cookie'].split(';')[0].split('=',1)[1]}]
        entries.append({'startedDateTime':'2026-12-27T00:00:00Z','time':2,'request':req,'response':response,'cache':{},'timings':{'send':0,'wait':2,'receive':0}})
        assert resp.status==200,(path,resp.status)
        return dict(rh),data
    explicit=name=='one.har'
    headers,text=request('GET','/bootstrap',explicit_cookies=explicit);token=json.loads(text)['requestToken'];flow=headers['X-Flow-ID'];cookie=headers['Set-Cookie'].split(';')[0]
    _,html=request('GET','/form',{'Cookie':cookie,'X-Flow-ID':flow},explicit_cookies=explicit);csrf=html.split('name="csrf" value="')[1].split('"')[0]
    params={'csrf':csrf,'requestToken':token}
    _,text=request('POST','/submit-form',{'Content-Type':'application/x-www-form-urlencoded','Cookie':cookie},urllib.parse.urlencode(params),params,explicit_cookies=explicit)
    data=json.loads(text);assert data['ok'];form=data['formId']
    _,text=request('POST','/submit-json',{'Content-Type':'application/json','Cookie':cookie,'X-Flow-ID':flow},json.dumps({'formId':form,'nested':{'requestToken':token}}),explicit_cookies=explicit);assert json.loads(text)['ok']
    (folder/name).write_text(json.dumps({'log':{'version':'1.2','creator':{'name':'synthetic local','version':'1'},'entries':entries}}))

def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='advanced-har-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.sessions={};server.events=[];server.lock=threading.Lock();threading.Thread(target=server.serve_forever,daemon=True).start()
        for name in ('one.har','two.har','three.har'):capture(folder,server.server_port,name)
        initial=make_plan(folder,1)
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
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];info=check(url,token,'standalone')
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=50)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r['content'][0]['text'];return json.loads(r['content'][0]['text'])
            files=['one.har','two.har','three.har']
            diff=call('analyze_multi_session_correlation',{'har_files':files})
            assert diff['sessions']==3 and diff['alignedRequests']==4,diff
            modes={x['mechanism'] for x in diff['candidates']};assert modes=={'native_cookie_manager','response_header_regex','html_boundary','json_extractor'},diff
            assert not any('unusedNonce' in x['producerField'] for x in diff['candidates'])
            assert len(diff['candidates'])==9,diff
            assert 'session-' not in json.dumps(diff) and 'request-' not in json.dumps(diff)
            print('Three actual independent sessions: 9 exact links, four mechanisms, no unused nonce/raw token exposed',flush=True)
            tx=[{'name':'TXN_01_Bootstrap','start_request':1,'end_request':2},{'name':'TXN_02_Submit','start_request':3,'end_request':4}]
            args={'har_file':'one.har','har_files':files,'output_jmx':'advanced.jmx','include_payloads':True,'transaction_ranges':tx,'business_assertions':[{'request_index':3,'json_path':'$.ok','expected':'true'},{'request_index':4,'json_path':'$.ok','expected':'true'}]}
            r=call('convert_har_to_jmx',args);assert r['requests']==4 and r['transactionCount']==2 and r['correlationsApplied']==9 and r['extractorCount']==4 and r['cookieCorrelations']==3,r
            root=ET.parse(folder/'advanced.jmx').getroot()
            assert len(root.findall('.//TransactionController'))==2 and len(root.findall('.//HTTPSamplerProxy'))==4
            assert len(root.findall('.//CookieManager'))==1 and len(root.findall('.//BoundaryExtractor'))==1 and len(root.findall('.//RegexExtractor'))==1 and len(root.findall('.//JSONPostProcessor'))==2
            xml=(folder/'advanced.jmx').read_text()
            for st in server.sessions.values():
                assert all(v not in xml for v in st.values()),'Recorded token copied into JMX'
            assert raw('convert_har_to_jmx',{**args,'output_jmx':'gap.jmx','transaction_ranges':[{'name':'one','start_request':1,'end_request':1}]})['isError']
            assert not (folder/'gap.jmx').exists()
            assert raw('convert_har_to_jmx',{**args,'output_jmx':'overlap.jmx','transaction_ranges':[{'name':'one','start_request':1,'end_request':3},{'name':'two','start_request':3,'end_request':4}]})['isError']
            assert not (folder/'overlap.jmx').exists()
            duplicate=json.loads((folder/'one.har').read_text())
            duplicate['log']['entries'][0]['response']['headers'].append({'name':'X-Flow-ID','value':'duplicate-ambiguous'})
            (folder/'duplicate.har').write_text(json.dumps(duplicate))
            dup=call('analyze_multi_session_correlation',{'har_files':['duplicate.har','two.har','three.har']})
            assert not any(c['producerField']=='response.header/x-flow-id' for c in dup['candidates'])
            for filename,source in [('cross-one.har','one.har'),('cross-two.har','two.har'),('cross-three.har','three.har')]:
                doc=json.loads((folder/source).read_text());req=doc['log']['entries'][1]['request'];req['url']=req['url'].replace('127.0.0.1','example.invalid');(folder/filename).write_text(json.dumps(doc))
            cross=call('analyze_multi_session_correlation',{'har_files':['cross-one.har','cross-two.har','cross-three.har']})
            assert not any(c['producerRequest']==1 and c['consumerRequest']==2 for c in cross['candidates'])
            print('Overlap/gap, duplicate-header ambiguity and cross-origin propagation negative controls passed',flush=True)
            print('Native JMX hierarchy: two named parent controllers, four samplers, sibling assertions and extractors; empty native Cookie Manager; no captured dynamic values copied',flush=True)
            def native(filename,output):
                before=len(server.events)
                run=subprocess.run(['bash',str(a.jmeter_home/'bin/jmeter'),'-n','-t',str(folder/filename),'-l',str(folder/output),'-j',str(folder/(output+'.log'))],cwd=folder,env=os.environ,capture_output=True,text=True,timeout=65)
                assert run.returncode==0,run.stdout[-2000:];rows=list(csv.DictReader((folder/output).open()));return rows,server.events[before:]
            rows,events=native('advanced.jmx','positive.jtl');assert len(events)==4 and all(e[1] for e in events) and len({e[2] for e in events})==1,(rows,events)
            assert rows and all(r['success']=='true' for r in rows) and {r['label'] for r in rows if r['label'].startswith('TXN_')}=={'TXN_01_Bootstrap','TXN_02_Submit'},rows
            print('Fresh native holdout replay passed both named business transactions and all four endpoint checks',flush=True)
            reviewed=call('preview_managed_run',{'plan_file':'advanced.jmx'});assert reviewed['maximumHttpRequests']==4 and reviewed['maximumTransactions']==2,reviewed
            ma={'plan_file':'advanced.jmx','plan_sha256':reviewed['planSha256'],'output_dir':'managed','timeout_seconds':30}
            approval={'mcpUrl':url,'token':token};conn,resp=sse(approval);before=len(server.events)
            try:
                with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                    f=pool.submit(raw,'start_managed_run',ma);e=next_prompt(resp);assert e['toolName']=='start_managed_run' and e['arguments']==ma;assert decide(approval,e['confirmId'],True)==(200,{'ok':True})
                    result=f.result(timeout=20);assert not result['isError'],result;rid=json.loads(result['content'][0]['text'])['runId']
            finally:resp.close();conn.close()
            deadline=time.monotonic()+45
            while time.monotonic()<deadline:
                managed=call('get_managed_run_status',{'run_id':rid})
                if not managed['active']:break
                time.sleep(.25)
            else:raise AssertionError('Managed advanced replay timeout')
            assert managed['state']=='completed' and managed['metrics']['businessPassed'] and managed['metrics']['http']['count']==4 and managed['metrics']['transactions']['count']==2,managed
            assert len(server.events[before:])==4 and all(x[1] for x in server.events[before:])
            print('Managed native replay also passed two parent transactions and four HTTP results across fresh session',flush=True)
            negative=dict(args);negative.pop('har_files');negative['output_jmx']='negative.jmx'
            call('convert_har_to_jmx',negative);rows,events=native('negative.jmx','negative.jtl')
            assert len(events)==4 and events[-1][0]=='submit-json' and not events[-1][1] and any(r['success']=='false' for r in rows),(rows,events)
            print('Uncorrelated negative control failed native parent/business assertion despite final HTTP 200',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
