"""Actual MCP correlation + parameterization acceptance on a synthetic loopback API."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse, json, csv, os, pathlib, queue, shutil, subprocess, threading, tempfile, uuid, concurrent.futures, xml.etree.ElementTree as ET, urllib.parse
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from fixtures import advanced_lab as jmx
BASE=pathlib.Path(__file__).resolve().parents[2]

class State:
    def __init__(self):self.sessions={};self.events=[];self.lock=threading.Lock()
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def do_GET(self):
        url=urllib.parse.urlsplit(self.path);q=urllib.parse.parse_qs(url.query);state=self.server.state
        with state.lock:
            if url.path=='/start':
                user=q.get('username',[''])[0];token='session-'+uuid.uuid4().hex;nonce='nonce-'+uuid.uuid4().hex
                state.sessions[token]=user;state.events.append({'action':'start','username':user,'token':token,'nonce':nonce});body={'sessionId':token,'nonce':nonce}
            elif url.path=='/check':
                token=q.get('sessionId',[''])[0];user=state.sessions.pop(token,None);ok=user in ('alice-demo','bob-demo');state.events.append({'action':'check','username':user,'token':token,'ok':ok});body={'ok':ok}
            else:body={'ok':False}
        data=json.dumps(body,separators=(',',':')).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)

def make_plan(folder,port):
    r=ET.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3')
    _,p=jmx.node(ET.SubElement(r,'hashTree'),'TestPlan','TestPlanGui','Correlation fixture')
    t,h=jmx.node(p,'ThreadGroup','ThreadGroupGui','Users')
    jmx.st(t,'ThreadGroup.on_sample_error','continue');c=ET.SubElement(t,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true')
    jmx.bo(c,'LoopController.continue_forever',False);jmx.st(c,'LoopController.loops','1');jmx.st(t,'ThreadGroup.num_threads','1');jmx.st(t,'ThreadGroup.ramp_time','1');jmx.bo(t,'ThreadGroup.scheduler',False)
    for name,path,key,value in [('Start session','/start','username','alice-demo'),('Validate session','/check','sessionId','stale-recorded-literal')]:
        e,s=jmx.node(h,'HTTPSamplerProxy','HttpTestSampleGui',name)
        a=ET.SubElement(e,'elementProp',name='HTTPsampler.Arguments',elementType='Arguments',guiclass='HTTPArgumentsPanel',testclass='Arguments',testname='Arguments',enabled='true');coll=ET.SubElement(a,'collectionProp',name='Arguments.arguments');arg=ET.SubElement(coll,'elementProp',name=key,elementType='HTTPArgument');jmx.bo(arg,'HTTPArgument.always_encode',True);jmx.st(arg,'Argument.name',key);jmx.st(arg,'Argument.value',value);jmx.st(arg,'Argument.metadata','=')
        for n,v in {'domain':'127.0.0.1','port':port,'protocol':'http','path':path,'method':'GET','connect_timeout':'3000','response_timeout':'3000','implementation':'HttpClient4'}.items():jmx.st(e,'HTTPSampler.'+n,v)
        jmx.bo(e,'HTTPSampler.follow_redirects',False)
        if key=='sessionId':jmx.jsr(s,'JSR223Assertion','Business session valid','if (new groovy.json.JsonSlurper().parseText(prev.getResponseDataAsString()).ok != true) { AssertionResult.setFailure(true); AssertionResult.setFailureMessage("STALE_OR_INVALID_SESSION") }')
    ET.indent(r);f=folder/'correlation-fixture.jmx';ET.ElementTree(r).write(f,encoding='utf-8',xml_declaration=True);return f

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',required=True,type=pathlib.Path);p.add_argument('--feather-wand-jar',required=True,type=pathlib.Path);p.add_argument('--portable-native',action='store_true',help='Verify relocated relative CSV fixture in native JMeter CLI');a=p.parse_args();jm=a.jmeter_home.resolve();jar=a.feather_wand_jar.resolve()
    cp=os.pathsep.join([str(BASE/'classes'),str(jar),str(jm/'lib/*'),str(jm/'lib/ext/*')])
    with tempfile.TemporaryDirectory(prefix='mcp-correlation-fixture-') as t:
        folder=pathlib.Path(t);server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.state=State();threading.Thread(target=server.serve_forever,daemon=True).start();plan=make_plan(folder,server.server_port)
        home=folder/'home';home.mkdir();props=folder/'local.properties';props.write_text('jmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\n');err=(folder/'daemon.log').open('w');env={'PATH':os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','LANG':'C.UTF-8'}
        proc=subprocess.Popen(['java',f'-Duser.home={home}','-Djava.awt.headless=true','-Djmeter.mcp.approval.timeout.seconds=8','-cp',cp,'org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain','--jmeter-home',str(jm),'--user-properties',str(props),'--plan',str(plan),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=err,text=True,cwd=folder,env=env)
        q=queue.Queue()
        def read():
            for line in proc.stdout:
                try:x=json.loads(line)
                except ValueError:continue
                if x.get('ready'):q.put(x)
            q.put(None)
        threading.Thread(target=read,daemon=True).start()
        try:
            h=q.get(timeout=50);assert h
            info=check(h['mcpUrl'],h['token'],'standalone');instance=info['instanceId'];group='Correlation fixture/Users'
            def state():return check(h['mcpUrl'],h['token'],'standalone',instance)
            def guard(s):return {'expected_instance_id':instance,'expected_revision':s['planRevision']}
            def raw(name,args):return rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args},timeout=45)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],r;return r['content'][0]['text']
            def approved(name,args,allow=True):
                assert name in ('apply_correlation','parameterize_values')
                conn,response=sse(h)
                with concurrent.futures.ThreadPoolExecutor(max_workers=1) as ex:
                    f=ex.submit(raw,name,args)
                    try:
                        e=next_prompt(response);match=e['toolName']==name and e['arguments']==args
                        assert decide(h,e['confirmId'],bool(match and allow))==(200,{'ok':True});assert match
                        return f.result(timeout=15)
                    finally:response.close();conn.close()
            r=call('get_test_results',{'timeout_seconds':25});assert 'Total samples: 2, passed: 1, failed: 1' in r,r
            print('baseline stale recorded literal: 1/2 passed, business assertion failed despite HTTP 200',flush=True)
            first=json.loads(call('find_correlation_candidates',{}));print('first scan',first,flush=True)
            def pick(scan):
                candidates=[c for c in scan['candidates'] if c['sourceSampler']=='Start session' and c['parameter'].lower()=='sessionid' and 'Validate session' in c['targetSamplers']]
                assert len(candidates)==1,scan;assert not any(c['parameter'].lower()=='nonce' for c in scan['candidates']),scan
                return candidates[0]['id']
            first_id=pick(first);second=json.loads(call('find_correlation_candidates',{}));second_id=pick(second);assert first['scanId']!=second['scanId'] and first['planRevision']==second['planRevision']
            outdated=approved('apply_correlation',{'scan_id':first['scanId'],'candidate_ids':[first_id],**guard(state())});assert outdated['isError'] and 'stale_scan' in outdated['content'][0]['text'],outdated
            old_revision=state();call('update_element_property',{'element_id':group,'property':'ThreadGroup.ramp_time','value':'2',**guard(old_revision)})
            stale=approved('apply_correlation',{'scan_id':second['scanId'],'candidate_ids':[second_id],**guard(state())});assert stale['isError'] and 'stale_scan' in stale['content'][0]['text'],stale
            scan=json.loads(call('find_correlation_candidates',{}));cid=pick(scan);r=approved('apply_correlation',{'scan_id':scan['scanId'],'candidate_ids':[cid],**guard(state())});assert not r['isError'],r
            applied=json.loads(r['content'][0]['text']);assert applied['applied']==1 and not applied['partial'],applied
            assert 'Total samples: 2, passed: 2, failed: 0' in call('get_test_results',{'timeout_seconds':25})
            print('correlation: newer scan ID and edited revision reject old selections; native extractor applied; fresh session 2/2 passes',flush=True)
            before=state();preview=json.loads(call('parameterize_values',{'element_id':group}));assert preview['dryRun'] and any(c['value']=='alice-demo' for c in preview['candidates']),preview;assert state()['planRevision']==before['planRevision']
            call('update_element_property',{'element_id':group,'property':'ThreadGroup.num_threads','value':'2',**guard(before)})
            csvpath=folder/'synthetic-users.csv';params={'element_id':group,'values':[{'value':'alice-demo','variableName':'username_csv'}],'filename':str(csvpath),'recycle':False,'stopThread':True}
            stale=approved('parameterize_values',{**params,**guard(before)});assert stale['isError'] and 'stale_revision' in stale['content'][0]['text'] and not csvpath.exists(),stale
            preview=json.loads(call('parameterize_values',{'element_id':group}));assert preview['dryRun']
            r=approved('parameterize_values',{**params,**guard(state())});assert not r['isError'],r;result=json.loads(r['content'][0]['text']);assert result['replacedCount']>0,result
            with csvpath.open(newline='') as f:assert list(csv.reader(f))==[['username_csv'],['alice-demo']]
            with csvpath.open('a',newline='') as f:csv.writer(f).writerow(['bob-demo'])
            saved=folder/'correlated-param.jmx';call('save_plan',{'file_path':str(saved),**guard(state())});xml=ET.parse(saved).getroot();assert xml.find('.//RegexExtractor') is not None and xml.find('.//CSVDataSet') is not None
            # Two fresh users, one business assertion per consumer; each token is unique and consumed once.
            for n in range(2):
                with server.state.lock:offset=len(server.state.events)
                r=call('get_test_results',{'timeout_seconds':25});assert 'Total samples: 4, passed: 4, failed: 0' in r,r
                with server.state.lock:events=server.state.events[offset:]
                starts=[e for e in events if e['action']=='start'];checks=[e for e in events if e['action']=='check'];assert len(starts)==len(checks)==2 and {e['username'] for e in starts}=={'alice-demo','bob-demo'} and {e['token'] for e in starts}=={e['token'] for e in checks} and all(e['ok'] for e in checks),events
                print('fresh multi-user playback',n+1,': 4/4 passed, distinct CSV users, each token propagated and consumed',flush=True)
            print('parameterization: preview read-only, stale apply wrote no CSV, approved apply generated native CSV config and data; saved XML verified',flush=True)
            if a.portable_native:
                # The MCP generator emits an absolute path. Make the portable test fixture
                # explicitly relative before relocating; don't claim the tool does this automatically.
                bundle=folder/'relocated fixture';bundle.mkdir();other=folder/'unrelated cwd';other.mkdir()
                csv_element=xml.find('.//CSVDataSet/stringProp[@name="filename"]');assert csv_element is not None
                csv_element.text=csvpath.name
                relocated=bundle/'portable.jmx';ET.ElementTree(xml).write(relocated,encoding='utf-8',xml_declaration=True)
                shutil.copyfile(csvpath,bundle/csvpath.name)
                def native(label):
                    jtl=other/(label+'.jtl')
                    with server.state.lock:offset=len(server.state.events)
                    outcome=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(relocated),'-l',str(jtl),'-j',str(other/(label+'.log'))],cwd=other,capture_output=True,text=True,timeout=60)
                    rows=list(csv.DictReader(jtl.open())) if jtl.is_file() else []
                    with server.state.lock:events=server.state.events[offset:]
                    return outcome.returncode,rows,events
                status,rows,events=native('portable-positive')
                assert status==0 and len(rows)==4 and all(r['success']=='true' for r in rows),rows
                starts=[e for e in events if e['action']=='start'];checks=[e for e in events if e['action']=='check']
                assert len(starts)==len(checks)==2 and {e['username'] for e in starts}=={'alice-demo','bob-demo'} and {e['token'] for e in starts}=={e['token'] for e in checks} and all(e['ok'] for e in checks)
                print('relocated native CLI: 4/4; two expected synthetic users from relative CSV with unrelated working directory',flush=True)
                (bundle/csvpath.name).rename(bundle/'withheld.csv')
                status,rows,events=native('portable-negative')
                assert not any(e['action']=='check' and e['ok'] for e in events), 'Missing CSV unexpectedly passed business check'
                assert status!=0 or len(rows)!=4 or any(r['success']!='true' for r in rows), 'Missing CSV incorrectly passed the positive acceptance predicate'
                print('missing CSV negative: never passed business check or positive 4-sample acceptance',flush=True)

        finally:
            proc.stdin.close()
            try:proc.wait(timeout=15)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            err.close();server.shutdown()
if __name__=='__main__':main()
