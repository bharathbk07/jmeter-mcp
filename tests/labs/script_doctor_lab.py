"""Actual standalone MCP and native JMeter CLI replay for saved-plan Script Doctor."""
import argparse,csv,hashlib,http.server,json,os,pathlib,queue,subprocess,sys,tempfile,threading,xml.etree.ElementTree as E
BASE=pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0,str(BASE));sys.path.insert(0,str(BASE/'scripts'))
from compatibility import check,rpc
from fixtures.advanced_lab import node,st,bo,tx,http as http_sampler,assertcode
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
class Handler(http.server.BaseHTTPRequestHandler):
    hits=0
    def log_message(self,*_):pass
    def do_GET(self):
        Handler.hits+=1;body=b'{"ok":true}'
        self.send_response(200);self.send_header("Content-Length",str(len(body)));self.end_headers();self.wfile.write(body)
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    jm=a.jmeter_home.resolve();jar=a.plugin_jar.resolve()
    with tempfile.TemporaryDirectory(prefix='script-doctor-fixture-') as t:
        root=pathlib.Path(t);private=root/'private';private.mkdir(mode=0o700)
        server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
        source=root/'original.jmx'
        xml=E.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3')
        plan,tree=node(E.SubElement(xml,'hashTree'),'TestPlan','TestPlanGui','Synthetic test')
        tg,g=node(tree,'ThreadGroup','ThreadGroupGui','Users')
        st(tg,'ThreadGroup.num_threads','1');st(tg,'ThreadGroup.ramp_time','1');st(tg,'ThreadGroup.on_sample_error','continue');bo(tg,'ThreadGroup.scheduler',False)
        loop=E.SubElement(tg,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true');bo(loop,'LoopController.continue_forever',False);st(loop,'LoopController.loops','1')
        txn=tx(g,'Journey')
        request=http_sampler(txn,server.server_port,'Lookup','GET','/health',auth=False);assertcode(request,'200')
        broken_tree=E.ElementTree(E.fromstring(E.tostring(xml)))
        bad=broken_tree.getroot().find('.//HTTPSamplerProxy/stringProp[@name="HTTPSampler.path"]');bad.text='/'+'$'+'{missingCustomer}'
        broken=root/'broken.jmx';broken_tree.write(broken,encoding='utf-8',xml_declaration=True)
        E.ElementTree(xml).write(source,encoding='utf-8',xml_declaration=True);orig=sha(source)
        tokenfile=private/'token'
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(jm),'--plugin-jar',str(jar),'--plan',str(source),'--token-file',str(tokenfile),'--workspace',str(root),'--java',a.java,'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        q=queue.Queue()
        def reader():
            for l in proc.stdout:
                try:d=json.loads(l)
                except ValueError:continue
                if d.get('ready'):q.put(d)
            q.put(None)
        threading.Thread(target=reader,daemon=True).start()
        try:
            h=q.get(timeout=75);assert h;url=h['mcpUrl'];token=tokenfile.read_text().strip();info=check(url,token,'standalone')
            assert info['bridgeVersion']=='0.16.0' and len(info['tools'])>=66 and {'validate_plan','diff_test_plans','preview_plan_patch','apply_plan_patch','checkpoint_plan','rollback_plan'}<=set(info['tools']),info['tools']
            def raw(name,args):return rpc(url,token,'tools/call',{'name':name,'arguments':args},timeout=45)
            def call(name,args):
                r=raw(name,args);assert not r['isError'],(name,r);return json.loads(r['content'][0]['text'])
            validation=call('validate_plan',{'plan_file':'broken.jmx'})
            codes={f['code'] for f in validation['findings']};assert {'unresolved_variable_candidate','parent_sample_disabled'}<=codes
            assert 'missingCustomer' not in json.dumps(validation)
            original=call('validate_plan',{'plan_file':'original.jmx'});assert original['planSha256']==orig
            txnid=next(x['nodeId'] for x in original['nodeIndex'] if x['type']=='TransactionController')
            tgid=next(x['nodeId'] for x in original['nodeIndex'] if x['type']=='ThreadGroup')
            httpid=next(x['nodeId'] for x in original['nodeIndex'] if x['type']=='HTTPSamplerProxy')
            operations=[{'node_id':txnid,'operation':'parent_sample','value':True},{'node_id':tgid,'operation':'threads','value':2},{'node_id':httpid,'operation':'rename','value':'TXN_Request_Health'}]
            args={'plan_file':'original.jmx','plan_sha256':orig,'operations':operations}
            preview=call('preview_plan_patch',args);assert preview['operations']==3 and not (root/'patched.jmx').exists() and sha(source)==orig
            assert raw('apply_plan_patch',{**args,'preview_sha256':'0'*64,'output_jmx':'patched.jmx'})['isError'] and not (root/'patched.jmx').exists()
            assert raw('apply_plan_patch',{**args,'plan_sha256':'f'*64,'preview_sha256':preview['previewSha256'],'output_jmx':'patched.jmx'})['isError']
            invalid={**args,'operations':operations+[{'node_id':httpid,'operation':'script','value':'unsafe'}]}
            assert raw('preview_plan_patch',invalid)['isError']
            saved=call('apply_plan_patch',{**args,'preview_sha256':preview['previewSha256'],'output_jmx':'patched.jmx'});patched=root/'patched.jmx';assert sha(patched)==preview['previewSha256'] and sha(source)==orig and saved['draftCreated']
            assert raw('apply_plan_patch',{**args,'preview_sha256':preview['previewSha256'],'output_jmx':'patched.jmx'})['isError']
            diff=call('diff_test_plans',{'baseline_jmx':'original.jmx','candidate_jmx':'patched.jmx'});assert diff['changedNodes']==3
            checkpoint=call('checkpoint_plan',{'plan_file':'original.jmx','plan_sha256':orig,'checkpoint_jmx':'checkpoint.jmx'})
            rollback=call('rollback_plan',{'checkpoint_jmx':'checkpoint.jmx','checkpoint_sha256':checkpoint['sha256'],'output_jmx':'restore.jmx'});assert sha(root/'restore.jmx')==orig and sha(source)==orig and rollback['guiChanged']==False
            assert raw('rollback_plan',{'checkpoint_jmx':'checkpoint.jmx','checkpoint_sha256':'f'*64,'output_jmx':'wrong.jmx'})['isError']
            (root/'evil.jmx').write_text('<!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><jmeterTestPlan>&e;</jmeterTestPlan>')
            assert raw('validate_plan',{'plan_file':'evil.jmx'})['isError']
            assert raw('validate_plan',{'plan_file':'../original.jmx'})['isError']
            assert Handler.hits==0,'Inspection unexpectedly executed a sampler'
            env={**os.environ,'JAVA_HOME':str(pathlib.Path(a.java).parent.parent),'FEATHER_WAND_TELEMETRY':'0'}
            result=root/'replay.jtl'
            cmd=[str(jm/'bin/jmeter'),'-n','-t',str(patched),'-l',str(result),'-j',str(root/'replay.log')]
            subprocess.run(cmd,env=env,cwd=root,check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
            rows=list(csv.DictReader(result.open()));assert all(r['success']=='true' for r in rows) and len(rows)>=2
            assert Handler.hits==2,(Handler.hits,rows)
            print("Script Doctor:",len(info["tools"]),'tools; unresolved variable and missing parent detected; exact three-op preview/apply; stale, unsupported, overwrite, traversal and DTD refused; checkpoint/rollback byte identical; 2 actual patched HTTP requests passed.',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=15)
            server.shutdown()
if __name__=='__main__':main()
