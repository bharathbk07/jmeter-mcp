"""Native two-group population and CSV preflight verification, localhost only."""
import argparse,csv,hashlib,http.server,json,os,pathlib,queue,subprocess,sys,tempfile,threading,xml.etree.ElementTree as E
BASE=pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0,str(BASE));sys.path.insert(0,str(BASE/'scripts'))
from compatibility import check,rpc
from fixtures.advanced_lab import node,st,bo,tx,http as sampler,assertcode
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
class Handler(http.server.BaseHTTPRequestHandler):
    counts={'/a':0,'/b':0};lock=threading.Lock()
    def log_message(self,*_):pass
    def do_GET(self):
        with self.lock:Handler.counts[self.path]+=1
        body=b'{"ok":true}';self.send_response(200);self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='population-fixture-') as t:
        root=pathlib.Path(t);private=root/'private';private.mkdir(mode=0o700)
        server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
        xml=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3');plan,tree=node(E.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Two journeys')
        for suffix in ['A','B']:
            tg,g=node(tree,'ThreadGroup','ThreadGroupGui','Journey '+suffix);st(tg,'ThreadGroup.num_threads','1');st(tg,'ThreadGroup.ramp_time','1');st(tg,'ThreadGroup.on_sample_error','continue');bo(tg,'ThreadGroup.scheduler',False)
            loop=E.SubElement(tg,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true');bo(loop,'LoopController.continue_forever',False);st(loop,'LoopController.loops','1')
            txn=tx(g,'TXN_'+suffix);g[0].find("boolProp[@name='TransactionController.parent']").text='true'
            req=sampler(txn,server.server_port,'HTTP_'+suffix,'GET','/'+suffix.lower(),auth=False);assertcode(req,'200')
            timer,_=node(req,'ConstantTimer','ConstantTimerGui','Bounded pacing');st(timer,'ConstantTimer.delay','300')
        source=root/'source.jmx';E.ElementTree(xml).write(source,encoding='utf-8',xml_declaration=True);original=sha(source)
        (root/'good.csv').write_text('id,user\n1,"தமிழ்"\n2,"name, two"\n3,third\n4,"line\nbreak"\n',encoding='utf-8')
        (root/'bad.csv').write_text('id,user\n1,one\n1,two\n2,\n',encoding='utf-8')
        tokenfile=private/'token'
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(source),'--token-file',str(tokenfile),'--workspace',str(root),'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def reader():
            for l in proc.stdout:
                try:d=json.loads(l)
                except ValueError:continue
                if d.get('ready'):q.put(d)
            q.put(None)
        threading.Thread(target=reader,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;url=h['mcpUrl'];token=tokenfile.read_text().strip();info=check(url,token,'standalone');assert len(info['tools'])>=72
            def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=45)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],(name,r);return json.loads(r['content'][0]['text'])
            dataargs={'required_variables':['id','user'],'unique_key_columns':['id'],'required_records':4}
            valid=call('validate_test_data',{'csv_file':'good.csv',**dataargs});assert valid['passed'] and valid['usableRecords']==4 and 'தமிழ்' not in json.dumps(valid)
            bad=call('validate_test_data',{'csv_file':'bad.csv',**dataargs});assert not bad['passed'] and bad['duplicateIdentityRows']==1 and bad['blankRequiredRows']==1 and bad['insufficientRecords']
            assert not call('validate_test_data',{'csv_file':'good.csv',**dataargs,'required_variables':['unknown']})['passed']
            validated=call('validate_plan',{'plan_file':'source.jmx'});groups=[n['nodeId'] for n in validated['nodeIndex'] if n['type']=='ThreadGroup'];assert len(groups)==2
            pop=[dict(node_id=id,weight_pct=w,iteration_seconds=1,think_seconds=0,pacing_seconds=0,pacing_mode='post_delay',transactions_per_iteration=1) for id,w in zip(groups,[70,30])]
            args={'plan_file':'source.jmx','plan_sha256':original,'weight_basis':'users','total_users':10,'populations':pop,'ramp_seconds':1,'duration_seconds':3}
            preview=call('preview_population_plan',args);assert [g['users'] for g in preview['populations']]==[7,3] and preview['aggregateUsers']==10
            tps=call('preview_population_plan',{**{k:v for k,v in args.items() if k!='total_users'},'weight_basis':'tps','target_tps':20});assert [g['users'] for g in tps['populations']]==[14,6]
            assert raw('preview_population_plan',{**args,'populations':pop[:1]})['isError']
            assert raw('apply_population_plan',{**args,'preview_sha256':'0'*64,'output_jmx':'bad.jmx'})['isError']
            assert not (root/'bad.jmx').exists() and Handler.counts=={'/a':0,'/b':0}
            applied=call('apply_population_plan',{**args,'preview_sha256':preview['previewSha256'],'output_jmx':'population.jmx'})
            draft=root/'population.jmx';assert sha(draft)==preview['previewSha256'] and sha(source)==original
            tg=E.parse(draft).findall('.//ThreadGroup');assert [g.find("stringProp[@name='ThreadGroup.num_threads']").text for g in tg]==['7','3']
            assert all(g.find("boolProp[@name='ThreadGroup.scheduler']").text=='true' for g in tg)
            result=root/'population.jtl';env={**os.environ,'JAVA_HOME':str(pathlib.Path(a.java).parent.parent),'FEATHER_WAND_TELEMETRY':'0'}
            subprocess.run([str(a.jmeter_home.resolve()/'bin/jmeter'),'-n','-t',str(draft),'-l',str(result),'-j',str(root/'population.log')],env=env,cwd=root,check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
            rows=list(csv.DictReader(result.open()));assert rows and all(r['success']=='true' for r in rows)
            names=[{r['threadName'] for r in rows if r['threadName'].startswith('Journey '+x)} for x in ['A','B']]
            assert [len(n) for n in names]==[7,3],names;assert all(v>0 for v in Handler.counts.values()) and sum(Handler.counts.values())<1000
            print('Population: validated 4 quoted Unicode/multiline rows; rejected duplicate/blank/exhausted data; 70/30 native 7/3 active VUs verified, 20 target TPS estimate 14/6, actual synthetic HTTP counts',Handler.counts,flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=15)
            server.shutdown()
if __name__=='__main__':main()
