import csv,json,pathlib,subprocess,threading,time,uuid
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
import xml.etree.ElementTree as E
P=pathlib.Path(__file__).resolve().parent
HOME=P/'apache-jmeter-5.6.3'
J=HOME/'bin/jmeter'
sessions={}; events=[]; lock=threading.Lock()
def token():return uuid.uuid4().hex
class Handler(BaseHTTPRequestHandler):
 def log_message(self,*_):pass
 def reply(self,code,data,trace=None):
  body=json.dumps(data,separators=(',',':')).encode()
  self.send_response(code);self.send_header('Content-Type','application/json');self.send_header('Content-Length',len(body))
  if trace:self.send_header('X-Trace-Id',trace)
  self.end_headers();self.wfile.write(body)
 def do_GET(self):self.handle_api({})
 def do_POST(self):self.handle_api(json.loads(self.rfile.read(int(self.headers.get('Content-Length',0))) or b'{}'))
 def do_PATCH(self):self.do_POST()
 def handle_api(self,b):
  with lock:
   auth=self.headers.get('Authorization','').removeprefix('Bearer ');s=sessions.get(auth)
   events.append({'method':self.command,'path':self.path,'body':b,'username':s['username'] if s else b.get('username')})
   if self.path=='/login':
    t,a,tr=token(),token(),token()
    sessions[t]={'username':b['username'],'account':a,'trace':tr,'offers':[token(),token()]}
    return self.reply(200,{'session':{'accessToken':t,'account':{'id':a}},'timestamp':time.time()},tr)
   if not s or self.headers.get('X-Trace-Id')!=s['trace']:return self.reply(403,{'error':'token or trace invalid'})
   if self.path=='/accounts/'+s['account']+'/offers':
    return self.reply(200,{'offers':[{'id':i} for i in s['offers']]})
   if self.path=='/orders' and self.command=='POST':
    valid=b.get('offerId')==s['offers'][1] and b.get('accountId')==s['account'] and b.get('qty',0)>0 and isinstance(b.get('qty'),int) and b.get('sku') in ('TOY-A','TOY-B') and b.get('note') in ('red, small','blue, large','bad, zero') and b.get('attemptId')
    if not valid:return self.reply(200,{'accepted':False,'reason':'invalid quantity or correlation'})
    s.update({'orderId':token(),'attemptId':b['attemptId'],'note':b['note'],'qty':b['qty'],'status':'NEW'})
    return self.reply(201,{'accepted':True,'order':{'id':s['orderId'],'attemptId':s['attemptId']}})
   if self.path=='/orders/'+s.get('orderId','') and self.command=='PATCH':
    if b.get('status')!='CONFIRMED':return self.reply(409,{'error':'bad status'})
    s['status']='CONFIRMED';return self.reply(200,{'updated':True})
   if self.path=='/orders/'+s.get('orderId','') and self.command=='GET':
    return self.reply(200,{'order':{'id':s['orderId'],'attemptId':s['attemptId'],'status':s['status'],'qty':s['qty'],'note':s['note']}})
   return self.reply(404,{'error':'not found'})
def st(p,n,v):E.SubElement(p,'stringProp',name=n).text=str(v)
def bo(p,n,v):E.SubElement(p,'boolProp',name=n).text=str(v).lower()
def ip(p,n,v):E.SubElement(p,'intProp',name=n).text=str(v)
def node(p,tag,gui,name):
 e=E.SubElement(p,tag,guiclass=gui,testclass=tag,testname=name,enabled='true')
 return e,E.SubElement(p,'hashTree')
def jsr(p,tag,name,script):
 e,h=node(p,tag,'TestBeanGUI',name)
 for n,v in {'scriptLanguage':'groovy','parameters':'','filename':'','cacheKey':'true','script':script}.items():st(e,n,v)
 return e
def extract(p,refs,paths,matches,defaults):
 e,h=node(p,'JSONPostProcessor','JSONPostProcessorGui','Extract '+refs)
 for n,v in {'referenceNames':refs,'jsonPathExprs':paths,'match_numbers':matches,'defaultValues':defaults}.items():st(e,'JSONPostProcessor.'+n,v)
def regex(p):
 e,h=node(p,'RegexExtractor','RegexExtractorGui','Extract response header trace ID')
 for n,v in {'useHeaders':'true','refname':'traceId','regex':'(?im)^X-Trace-Id:\\s*([a-f0-9]+)','template':'$1$','default':'MISSING','match_number':'1'}.items():st(e,'RegexExtractor.'+n,v)
def assertcode(p,code,name='HTTP status'):
 e,h=node(p,'ResponseAssertion','AssertionGui',name)
 c=E.SubElement(e,'collectionProp',name='Asserion.test_strings');st(c,'1',code)
 st(e,'Assertion.test_field','Assertion.response_code');bo(e,'Assertion.assume_success',False);ip(e,'Assertion.test_type',8)
def tx(p,name):
 e,h=node(p,'TransactionController','TransactionControllerGui',name)
 bo(e,'TransactionController.parent',False);bo(e,'TransactionController.includeTimers',False)
 return h
def http(p,port,name,method,path,body=None,auth=True):
 e,h=node(p,'HTTPSamplerProxy','HttpTestSampleGui',name)
 a=E.SubElement(e,'elementProp',name='HTTPsampler.Arguments',elementType='Arguments',guiclass='HTTPArgumentsPanel',testclass='Arguments',testname='Arguments',enabled='true')
 c=E.SubElement(a,'collectionProp',name='Arguments.arguments')
 if body is not None:
  bo(e,'HTTPSampler.postBodyRaw',True)
  arg=E.SubElement(c,'elementProp',name='',elementType='HTTPArgument');bo(arg,'HTTPArgument.always_encode',False);st(arg,'Argument.value',body);st(arg,'Argument.metadata','=')
 for n,v in {'domain':'127.0.0.1','port':port,'protocol':'http','path':path,'method':method,'connect_timeout':'3000','response_timeout':'3000','implementation':'HttpClient4'}.items():st(e,'HTTPSampler.'+n,v)
 bo(e,'HTTPSampler.follow_redirects',False);bo(e,'HTTPSampler.use_keepalive',True)
 m,mh=node(h,'HeaderManager','HeaderPanel','Request headers')
 coll=E.SubElement(m,'collectionProp',name='HeaderManager.headers')
 headers={'Content-Type':'application/json'}
 if auth:headers.update({'Authorization':'Bearer ${accessToken}','X-Trace-Id':'${traceId}'})
 for k,v in headers.items():
  x=E.SubElement(coll,'elementProp',name=k,elementType='Header');st(x,'Header.name',k);st(x,'Header.value',v)
 return h
def make_plan(port,mode):
 r=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3')
 plan,p=node(E.SubElement(r,'hashTree'),'TestPlan','TestPlanGui','Advanced API order lifecycle')
 t,h=node(p,'ThreadGroup','ThreadGroupGui','API users')
 st(t,'ThreadGroup.on_sample_error','stopthread' if mode=='fail' else 'continue')
 c=E.SubElement(t,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true')
 bo(c,'LoopController.continue_forever',False);st(c,'LoopController.loops','2' if mode=='fail' else '1')
 st(t,'ThreadGroup.num_threads','1' if mode=='fail' else '2');st(t,'ThreadGroup.ramp_time','1');bo(t,'ThreadGroup.scheduler',False)
 d,dh=node(h,'CSVDataSet','TestBeanGUI','Quoted CSV test data')
 for n,v in {'filename':str(P/(mode+'.csv')),'fileEncoding':'UTF-8','variableNames':'','delimiter':',','shareMode':'shareMode.all'}.items():st(d,n,v)
 for n,v in {'ignoreFirstLine':False,'quotedData':True,'recycle':False,'stopThread':True}.items():bo(d,n,v)
 a=tx(h,'TXN_01_Authenticate')
 s=http(a,port,'API_01_Login','POST','/login','${loginBody}',False)
 jsr(s,'JSR223PreProcessor','Generate login JSON','vars.put("loginBody",groovy.json.JsonOutput.toJson([username:vars.get("username")]))')
 extract(s,'accessToken;accountId','$.session.accessToken;$.session.account.id','1;1','MISSING;MISSING')
 regex(s);assertcode(s,'200')
 jsr(s,'JSR223Assertion','Check login dependencies','if (["accessToken","accountId","traceId"].any { !vars.get(it) || vars.get(it) == "MISSING" }) { AssertionResult.setFailure(true); AssertionResult.setFailureMessage("missing login dependency") }')
 b=tx(h,'TXN_02_Create_Order')
 s=http(b,port,'API_02_List_Offers','GET','/accounts/${accountId}/offers')
 extract(s,'offer','$.offers[*].id','-1','MISSING');assertcode(s,'200')
 jsr(s,'JSR223Assertion','Check multivalue extraction','if (vars.get("offer_matchNr") != "2" || !vars.get("offer_2")) { AssertionResult.setFailure(true); AssertionResult.setFailureMessage("expected two offers") }')
 s=http(b,port,'API_03_Create_Order','POST','/orders','${orderBody}')
 jsr(s,'JSR223PreProcessor','Build typed payload and attempt ID','''vars.put("attemptId",java.util.UUID.randomUUID().toString())
vars.put("orderBody",groovy.json.JsonOutput.toJson([accountId:vars.get("accountId"), offerId:vars.get("offer_2"),sku:vars.get("sku"),qty:vars.get("qty").toInteger(),note:vars.get("note"),attemptId:vars.get("attemptId")]))''')
 extract(s,'orderId','$.order.id','1','MISSING')
 # Deliberately distinguish HTTP 200 false-business from transport errors
 jsr(s,'JSR223Assertion','Business acceptance matches current attempt','''def obj=new groovy.json.JsonSlurper().parseText(prev.getResponseDataAsString())
if (obj.accepted != true || obj.order?.attemptId != vars.get("attemptId") || vars.get("orderId") == "MISSING") { AssertionResult.setFailure(true); AssertionResult.setFailureMessage("CREATE_ORDER_REJECTED: "+(obj.reason ?: "missing or stale order")) }''')
 # Only assert expected 201 for good mode; negative mode verifies HTTP 200 is flagged by business assertion itself.
 if mode=='good':assertcode(s,'201')
 c=tx(h,'TXN_03_Confirm_Order')
 s=http(c,port,'API_04_Update_Order','PATCH','/orders/${orderId}','{"status":"CONFIRMED"}')
 assertcode(s,'200')
 s=http(c,port,'API_05_Read_Order','GET','/orders/${orderId}')
 assertcode(s,'200')
 jsr(s,'JSR223PostProcessor','Normalize returned status','def obj=new groovy.json.JsonSlurper().parseText(prev.getResponseDataAsString()); vars.put("observedStatus",obj.order?.status ?: "MISSING")')
 jsr(s,'JSR223Assertion','Order matches current data and attempt','''def obj=new groovy.json.JsonSlurper().parseText(prev.getResponseDataAsString()).order
if (obj?.id != vars.get("orderId") || obj?.attemptId != vars.get("attemptId") || vars.get("observedStatus") != "CONFIRMED" || obj?.qty != vars.get("qty").toInteger() || obj?.note != vars.get("note")) { AssertionResult.setFailure(true); AssertionResult.setFailureMessage("order mismatch") }''')
 E.indent(r);f=P/(mode+'.jmx');E.ElementTree(r).write(f,encoding='utf-8',xml_declaration=True);return f
def execute(f,mode):
 result=P/(mode+'.jtl');report=P/(mode+'-report')
 cmd=['bash',str(J),'-n','-t',str(f),'-l',str(result),'-j',str(P/(mode+'.log')),'-e','-o',str(report),'-Jsample_variables=username,sku,qty,attemptId,observedStatus']
 run=subprocess.run(cmd,capture_output=True,text=True,timeout=110)
 print('RUN',mode,'exit',run.returncode,run.stdout,run.stderr,flush=True)
 if not result.exists():return []
 rows=list(csv.DictReader(result.open()))
 print('ROWS',mode,[(x['label'],x['responseCode'],x['success'],x['failureMessage'],x.get('username'),x.get('qty')) for x in rows],flush=True)
 print('SUMMARY',mode,len(rows),sum(x['success']=='true' for x in rows),'HTML',(report/'index.html').exists(),flush=True)
 return rows
def main():
 server=ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
 (P/'good.csv').write_text('username,sku,qty,note\nalice,TOY-A,2,"red, small"\nbob,TOY-B,3,"blue, large"\n')
 (P/'fail.csv').write_text('username,sku,qty,note\nnegative,TOY-A,0,"bad, zero"\nshould-not-run,TOY-B,3,"blue, large"\n')
 try:
  for mode in ('good','fail'):
   rows=execute(make_plan(server.server_port,mode),mode)
   if not rows:break
   http_rows=[x for x in rows if x['label'].startswith('API_')]
   tx_rows=[x for x in rows if x['label'].startswith('TXN_')]
   print('COUNTS',mode,len(http_rows),len(tx_rows),flush=True)
  print('SERVER EVENTS',json.dumps(events),flush=True)
 finally:server.shutdown()
if __name__=='__main__':main()
