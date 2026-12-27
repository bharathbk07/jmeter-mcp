"""Native API authoring acceptance, OpenAPI and Postman with explicit business assertions and CSV."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,csv,json,pathlib,queue,subprocess,sys,tempfile,threading,time,urllib.parse,uuid,xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import make_plan
BASE=pathlib.Path(__file__).resolve().parents[2]
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def send(self,code,result):
        data=json.dumps(result).encode();self.send_response(code);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
    def do_POST(self):
        raw=self.rfile.read(int(self.headers.get('Content-Length',0)))
        if self.path=='/v1/form':
            params=urllib.parse.parse_qs(raw.decode());good=params.get('user')==['alice-demo'] and params.get('payload')==['hello + / =']
            with self.server.lock:self.server.events.append(('form','alice-demo','',good))
            self.send(200,{'ok':good});return
        try:data=json.loads(raw)
        except ValueError:data={}
        username=data.get('username');good=username in ('alice-demo','bob-demo') and data.get('password')=='fixture-password'
        token='session-'+uuid.uuid4().hex if good else 'invalid'
        with self.server.lock:
            if good:self.server.tokens[token]=username
            self.server.events.append(('login',username,token,good))
        self.send(201,{'ok':good,'sessionToken':token})
    def do_GET(self):
        u=urllib.parse.urlsplit(self.path)
        if u.path=='/v1/missing':
            with self.server.lock:self.server.events.append(('missing','','',True))
            self.send(404,{'ok':False});return
        data=urllib.parse.parse_qs(u.query);user=data.get('user',[''])[0];token=data.get('sessionToken',[''])[0]
        with self.server.lock:
            valid=self.server.tokens.pop(token,None)==user and u.path=='/v1/orders/order-42'
            self.server.events.append(('order',user,token,valid))
        self.send(200,{'ok':valid})
def definitions(folder):
    oas={'openapi':'3.0.3','info':{'title':'Fixture','version':'1.0'},'servers':[{'url':'https://example.invalid/v1'}],'paths':{
        '/login':{'post':{'operationId':'login','requestBody':{'content':{'application/json':{'schema':{'type':'object','properties':{'username':{'type':'string'},'password':{'type':'string'}}},'example':{'username':'example','password':'OPENAPI_SECRET_LITERAL'}}}},'responses':{'201':{'description':'Created'}}}},
        '/orders/{id}':{'get':{'operationId':'order','parameters':[{'name':'id','in':'path','required':True,'schema':{'type':'string'}},{'name':'user','in':'query','schema':{'type':'string'}},{'name':'sessionToken','in':'query','schema':{'type':'string'}}],'responses':{'200':{'description':'Ok'}}}}}}
    (folder/'api.json').write_text(json.dumps(oas))
    collection={'info':{'name':'Fixture','schema':'https://schema.getpostman.com/json/collection/v2.1.0/collection.json'},'variable':[{'key':'baseUrl','value':'https://example.invalid'},{'key':'password','value':'POSTMAN_ENV_SECRET'}],'event':[{'listen':'prerequest','script':{'exec':['pm.sendRequest("https://example.invalid")']}}],'item':[{'name':'Business path','item':[
        {'name':'Login','request':{'method':'POST','url':'{{baseUrl}}/v1/login','auth':{'type':'bearer','bearer':[{'key':'token','value':'POSTMAN_BEARER_SECRET'}]},'header':[{'key':'Content-Type','value':'application/json'},{'key':'Authorization','value':'Bearer POSTMAN_HEADER_SECRET'}],'body':{'mode':'raw','options':{'raw':{'language':'json'}},'raw':json.dumps({'username':'{{user_id}}','password':'POSTMAN_BODY_SECRET'})}},'response':[{'code':201}]},
        {'name':'Order','request':{'method':'GET','url':{'raw':'{{baseUrl}}/v1/orders/:id?sessionToken={{api_session}}&user={{user_id}}','query':[{'key':'sessionToken','value':'{{api_session}}'},{'key':'user','value':'{{user_id}}'},{'key':'skip','value':'ignored','disabled':True}]}},'response':[{'code':200}]}]}]}
    (folder/'postman.json').write_text(json.dumps(collection))
    (folder/'api.yaml').write_text('''openapi: 3.0.3
info:
  title: Fixture YAML
  version: "1"
servers:
  - url: https://example.invalid/v1
paths:
  /ping:
    get:
      operationId: ping
      responses:
        "200":
          description: OK
''')
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='api-authoring-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token';definitions(folder)
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.tokens={};server.events=[];server.lock=threading.Lock();threading.Thread(target=server.serve_forever,daemon=True).start()
        origin=f'http://127.0.0.1:{server.server_port}';initial=make_plan(folder,1)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(initial),'--token-file',str(tokenfile),'--workspace',str(folder),'--java',a.java,'--run-allowed-origin',origin,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];info=check(url,token,'standalone');approved={'mcpUrl':url,'token':token}
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=45)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r['content'][0]['text'];return json.loads(r['content'][0]['text'])
            def start(args):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'start_managed_run',args);e=next_prompt(resp);assert e['toolName']=='start_managed_run' and e['arguments']==args;assert decide(approved,e['confirmId'],True)==(200,{'ok':True});r=f.result(timeout=20);assert not r['isError'],r;rid=json.loads(r['content'][0]['text'])['runId']
                finally:resp.close();conn.close()
                for _ in range(140):
                    st=call('get_managed_run_status',{'run_id':rid})
                    if not st['active']:
                        if st['state']=='failed' and (folder/args['output_dir']/'native.log').exists():print((folder/args['output_dir']/'native.log').read_text()[-3000:])
                        return st
                    time.sleep(.3)
                raise AssertionError('API managed replay timeout')
            yaml=call('preview_api_definition',{'source_file':'api.yaml','source_kind':'openapi'});assert yaml['requestCount']==1 and yaml['requests'][0]['operationId']=='ping' and not yaml['networkAccess'],yaml
            print('Upstream OpenAPI YAML preview qualified without network access',flush=True)
            for source,kind,user in [('api.json','openapi','alice-demo'),('postman.json','postman','bob-demo')]:
                event_count=len(server.events);baseargs={'source_file':source,'source_kind':kind};preview=call('preview_api_definition',baseargs);assert preview['requestCount']==2 and not preview['networkAccess'],preview
                if kind=='postman':assert preview['ignoredScriptEvents']==1 and preview['authDefinitionsOmitted']==1,preview
                assert 'SECRET' not in json.dumps(preview) and len(server.events)==event_count
                login=next(i for i in preview['requests'] if i['method']=='POST')['requestIndex'];order=next(i for i in preview['requests'] if i['method']=='GET')['requestIndex']
                steps=[
                    {'request_index':login,'transaction_name':'TXN_01_Authenticate','expected_status':201,'bindings':[{'location':'json','field':'/username','variable':'user_id'},{'location':'json','field':'/password','variable':'test_password'}],'extractors':[{'variable':'api_session','json_path':'$.sessionToken'}],'business_assertions':[{'json_path':'$.ok','expected':'true'}]},
                    {'request_index':order,'transaction_name':'TXN_02_Order','expected_status':200,'path_values':{'id':'order-42'},'bindings':[{'location':'query','field':'sessionToken','variable':'api_session'},{'location':'query','field':'user','variable':'user_id'}],'business_assertions':[{'json_path':'$.ok','expected':'true'}]}]
                args={**baseargs,'source_sha256':preview['sourceSha256'],'target_origin':origin,'steps':steps,'include_payloads':True,'output_jmx':kind+'-draft.jmx'}
                assert raw('convert_api_definition_to_jmx',{**args,'source_sha256':'0'*64,'output_jmx':kind+'-stale.jmx'})['isError']
                bad=[dict(steps[0]),{**steps[1],'path_values':{'id':'../unsafe'}}]
                assert raw('convert_api_definition_to_jmx',{**args,'steps':bad,'output_jmx':kind+'-unsafe.jmx'})['isError']
                bad=[{**steps[0],'expected_status':418},steps[1]]
                assert raw('convert_api_definition_to_jmx',{**args,'steps':bad,'output_jmx':kind+'-wrong-status.jmx'})['isError']
                draft=call('convert_api_definition_to_jmx',args);assert draft['requests']==2 and draft['transactionCount']==2 and draft['businessAssertions']==2 and draft['explicitJsonExtractors']==1 and sorted(draft['requiredInputVariables'])==['test_password','user_id'] and not draft['executed'],draft
                xml=(folder/draft['outputJmx']).read_text();root=ET.fromstring(xml)
                assert len(root.findall('.//TransactionController'))==2 and len(root.findall('.//HTTPSamplerProxy'))==2 and len(root.findall('.//JSONPostProcessor'))==1
                assert all(e.find("boolProp[@name='TransactionController.parent']").text=='true' for e in root.findall('.//TransactionController'))
                assert 'SECRET' not in xml and 'example.invalid' not in xml and 'pm.sendRequest' not in xml
                assert len(server.events)==event_count
                csvplan=call('prepare_managed_csv_plan',{'plan_file':draft['outputJmx'],'output_jmx':kind+'-csv.jmx','variable_names':['user_id','test_password']})
                data=folder/(kind+'.csv')
                with data.open('w',newline='') as f:w=csv.writer(f);w.writerow(['user_id','test_password']);w.writerow([user,'fixture-password'])
                review=call('preview_managed_run',{'plan_file':csvplan['outputJmx'],'data_file':data.name,'unique_key_column':'user_id'})
                before=len(server.events);st=start({'plan_file':csvplan['outputJmx'],'plan_sha256':review['planSha256'],'data_file':data.name,'data_sha256':review['dataSha256'],'unique_key_column':'user_id','output_dir':kind+'-run','timeout_seconds':30})
                assert st['state']=='completed' and st['metrics']['businessPassed'] and st['metrics']['http']['count']==2 and st['metrics']['transactions']['count']==2,st
                events=server.events[before:];assert len(events)==2 and all(e[3] for e in events) and events[0][1]==events[1][1]==user and events[0][2]==events[1][2],events
                print(kind+': two exact named parent transactions, status 201/200 and JSON business assertions, local CSV credentials, fresh runtime session extractor consumed by second request; redacted credentials and ignored scripts',flush=True)
            negative={'openapi':'3.0.3','info':{'title':'Negative fixture','version':'1'},'servers':[{'url':'https://example.invalid/v1'}],'paths':{'/missing':{'get':{'operationId':'missing','responses':{'404':{'description':'Missing'}}}}}}
            (folder/'negative.json').write_text(json.dumps(negative));pa={'source_file':'negative.json','source_kind':'openapi'};pr=call('preview_api_definition',pa)
            neg=call('convert_api_definition_to_jmx',{**pa,'source_sha256':pr['sourceSha256'],'target_origin':origin,'output_jmx':'negative.jmx','steps':[{'request_index':1,'transaction_name':'TXN_Expected_Not_Found','expected_status':404,'business_assertions':[{'json_path':'$.ok','expected':'false'}]}]})
            reviewed=call('preview_managed_run',{'plan_file':neg['outputJmx']});st=start({'plan_file':neg['outputJmx'],'plan_sha256':reviewed['planSha256'],'output_dir':'expected-404','timeout_seconds':30})
            assert st['state']=='completed' and st['metrics']['businessPassed'] and st['metrics']['http']['count']==1 and st['metrics']['http']['errors']==0,st
            print('Explicit expected HTTP 404 plus false business flag passed intentional negative API assertion',flush=True)
            form={'info':{'name':'Form fixture','schema':'https://schema.getpostman.com/json/collection/v2.1.0/collection.json'},'item':[{'name':'Form','request':{'url':'{{baseUrl}}/v1/form','method':'POST','body':{'mode':'urlencoded','urlencoded':[{'key':'user','value':'{{user_id}}'},{'key':'payload','value':'{{payload}}'}]}},'response':[{'code':200}]}]}
            (folder/'form.json').write_text(json.dumps(form));pa={'source_file':'form.json','source_kind':'postman'};pr=call('preview_api_definition',pa)
            draft=call('convert_api_definition_to_jmx',{**pa,'source_sha256':pr['sourceSha256'],'target_origin':origin,'include_payloads':True,'output_jmx':'form-draft.jmx','steps':[{'request_index':1,'transaction_name':'TXN_Form','expected_status':200,'business_assertions':[{'json_path':'$.ok','expected':'true'}]}]})
            formplan=call('prepare_managed_csv_plan',{'plan_file':draft['outputJmx'],'output_jmx':'form-csv.jmx','variable_names':['user_id','payload']})
            with (folder/'form.csv').open('w',newline='') as f:w=csv.writer(f);w.writerow(['user_id','payload']);w.writerow(['alice-demo','hello + / ='])
            reviewed=call('preview_managed_run',{'plan_file':formplan['outputJmx'],'data_file':'form.csv','unique_key_column':'user_id'})
            st=start({'plan_file':formplan['outputJmx'],'plan_sha256':reviewed['planSha256'],'data_file':'form.csv','data_sha256':reviewed['dataSha256'],'unique_key_column':'user_id','output_dir':'form-run','timeout_seconds':30})
            assert st['state']=='completed' and st['metrics']['businessPassed'] and st['metrics']['http']['count']==1 and server.events[-1][0]=='form' and server.events[-1][3],st
            print('Postman native URL-encoded form body passed with CSV value containing plus, slash and equals',flush=True)
            print('Stale definition, unsafe path and unsupported declared status refused without JMX output',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
