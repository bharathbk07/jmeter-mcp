"""Actual native CSV dataset replay, single and two TLS RMI workers with verified isolated shards."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,collections,concurrent.futures,csv,hashlib,json,pathlib,queue,subprocess,sys,tempfile,threading,time,urllib.parse,xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from managed_run_lab import make
from correlation_lab import make_plan
from fixtures.advanced_lab import st,bo
BASE=pathlib.Path(__file__).resolve().parents[2]
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def do_GET(self):
        url=urllib.parse.urlsplit(self.path);query=urllib.parse.parse_qs(url.query,keep_blank_values=True)
        user=query.get('user_id',[''])[0];payload=query.get('payload',[''])[0]
        good=self.server.records.get(user)==payload and url.path in ('/start','/check')
        with self.server.lock:self.server.observed.append((url.path,user,payload,good))
        time.sleep(.08);self.send_response(200 if good else 400);self.send_header('Content-Length','0');self.end_headers()

def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='csv-managed-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        records=[('user-'+str(i),v) for i,v in enumerate(['comma,field','quote "value"','line1\nline2','தமிழ்','+ / =','empty-safe','plain','last'],1)]
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.records=dict(records);server.observed=[];server.lock=threading.Lock();threading.Thread(target=server.serve_forever,daemon=True).start()
        data=folder/'source.csv'
        with data.open('w',encoding='utf8',newline='') as f:w=csv.writer(f);w.writerow(['user_id','payload']);w.writerows(records)
        plan=make(folder,server.server_port);tree=ET.parse(plan);root=tree.getroot()
        root.find(".//stringProp[@name='ThreadGroup.num_threads']").text='2'
        root.find(".//stringProp[@name='LoopController.loops']").text='2'
        for req in root.findall('.//HTTPSamplerProxy'):
            coll=req.find("elementProp[@name='HTTPsampler.Arguments']/collectionProp")
            for name in ['user_id','payload']:
                arg=ET.SubElement(coll,'elementProp',name=name,elementType='HTTPArgument');bo(arg,'HTTPArgument.always_encode',True);st(arg,'Argument.name',name);st(arg,'Argument.value','${'+name+'}');st(arg,'Argument.metadata','=')
        tree.write(plan,encoding='utf8',xml_declaration=True)
        initial=make_plan(folder,1)
        proc=subprocess.Popen([sys.executable,str(BASE/'scripts/run_standalone.py'),'--jmeter-home',str(a.jmeter_home.resolve()),'--plugin-jar',str(a.plugin_jar.resolve()),'--plan',str(initial),'--token-file',str(tokenfile),'--workspace',str(folder),'--java',a.java,'--run-allowed-origin',f'http://127.0.0.1:{server.server_port}','--distributed-python',sys.executable,'--distributed-script',str(BASE/'scripts/distributed_lab.py'),'--distributed-jmeter-home',str(a.jmeter_home.resolve()),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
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
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=45)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r['content'][0]['text'];return json.loads(r['content'][0]['text'])
            def confirm(name,args,allow=True,error=False):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,name,args);e=next_prompt(resp);assert e['toolName']==name and e['arguments']==args;assert decide(approved,e['confirmId'],allow)==(200,{'ok':True})
                        r=f.result(timeout=22)
                        if error or not allow:assert r['isError'],r;return None
                        assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            def wait(name,rid,output):
                deadline=time.monotonic()+100
                while time.monotonic()<deadline:
                    result=call(name,{'run_id':rid})
                    if (name=='get_managed_run_status' and not result['active']) or (name!='get_managed_run_status' and result['state'] not in ('running','stopping')):
                        if result['state']=='failed' and (folder/output/'native.log').is_file():print((folder/output/'native.log').read_text()[-2000:])
                        return result
                    time.sleep(.3)
                raise AssertionError('Run did not terminate')
            src_hash=hashlib.sha256(plan.read_bytes()).hexdigest()
            draft=call('prepare_managed_csv_plan',{'plan_file':plan.name,'output_jmx':'csv-plan.jmx','variable_names':['user_id','payload']})
            assert draft['csvRequired'] and draft['requiredDataRowsPerWorker']==4 and draft['maximumHttpRequests']==8 and hashlib.sha256(plan.read_bytes()).hexdigest()==src_hash,draft
            csvnode=ET.parse(folder/'csv-plan.jmx').find('.//CSVDataSet');assert csvnode is not None and csvnode.find("stringProp[@name='filename']").text=='${__P(mcp.data.file)}'
            assert raw('preview_managed_run',{'plan_file':'csv-plan.jmx'})['isError']
            single=call('preview_managed_run',{'plan_file':'csv-plan.jmx','data_file':'source.csv','unique_key_column':'user_id'})
            assert single['dataRows']==8 and single['requiredDataRowsPerWorker']==4,single
            args={'plan_file':'csv-plan.jmx','plan_sha256':single['planSha256'],'data_file':'source.csv','data_sha256':single['dataSha256'],'unique_key_column':'user_id','output_dir':'single','timeout_seconds':30}
            confirm('start_managed_run',{**args,'data_sha256':'0'*64,'output_dir':'stale'},error=True);assert not (folder/'stale').exists() and not server.observed
            r=confirm('start_managed_run',args);res=wait('get_managed_run_status',r['runId'],'single');assert res['state']=='completed' and res['metrics']['businessPassed'] and res['metrics']['http']['count']==8,res
            with server.lock:one=list(server.observed);server.observed.clear()
            assert len(one)==8 and all(v[3] for v in one) and set(v[1] for v in one)=={r[0] for r in records[:4]} and all(n==2 for n in collections.Counter(v[1] for v in one).values()),one
            print('Native single CSV: two users x two iterations, exactly four unique source records and 8 HTTP requests, quoted/multiline/Unicode values replayed, stale data refused',flush=True)
            partargs={'csv_file':'source.csv','worker_count':2,'has_header':True};d=call('preview_worker_csv_partition',partargs)
            part=confirm('partition_worker_csv',{**partargs,'source_sha256':d['sourceSha256'],'output_dir':'shards'})
            dp={'plan_file':'csv-plan.jmx','worker_count':2,'data_manifest_file':part['manifestFile'],'unique_key_column':'user_id'}
            distributed=call('preview_managed_distributed_run',dp);assert distributed['aggregateUsers']==4 and distributed['maximumHttpRequests']==16 and all(s['records']==4 for s in distributed['dataShards']),distributed
            da={**dp,'plan_sha256':distributed['planSha256'],'data_manifest_sha256':distributed['dataManifestSha256'],'expected_total_threads':4,'output_dir':'distributed','timeout_seconds':40}
            confirm('start_managed_distributed_run',{**da,'data_manifest_sha256':'0'*64,'output_dir':'stale-manifest'},error=True);assert not (folder/'stale-manifest').exists()
            changed=folder/'shards/worker-001.csv';old=changed.read_bytes();changed.write_bytes(old+b'changed,changed\n')
            assert raw('preview_managed_distributed_run',dp)['isError']
            confirm('start_managed_distributed_run',{**da,'output_dir':'tampered'},error=True);assert not (folder/'tampered').exists();changed.write_bytes(old)
            r=confirm('start_managed_distributed_run',da);assert check(url,token,'standalone',identity)['instanceId']==identity
            res=wait('get_managed_distributed_status',r['runId'],'distributed');assert res['state']=='completed' and res['result']['businessPassed'],res
            m=res['result']['metrics'];assert m['reconciled'] and m['http']['count']==16 and m['transactions']['count']==8,m
            assert all(w['stagedDataRows']==4 and w['requiredDataRows']==4 and w['http']['count']==8 for w in m['workers']),m
            with server.lock:actual=list(server.observed);server.observed.clear()
            assert len(actual)==16 and all(x[3] for x in actual) and set(x[1] for x in actual)==set(server.records) and all(x==2 for x in collections.Counter(v[1] for v in actual).values()),actual
            jtl=folder/res['nativeJtl'];by_worker=collections.defaultdict(set)
            for row in csv.DictReader(jtl.open()):
                if row['label'].startswith('HTTP_'):
                    prefix=row['threadName'].split('-',1)[0];uid=urllib.parse.parse_qs(urllib.parse.urlsplit(row['URL']).query).get('user_id',[''])[0];by_worker[prefix].add(uid)
            assert len(by_worker)==2 and {frozenset(v) for v in by_worker.values()}=={frozenset(r[0] for r in records[::2]),frozenset(r[0] for r in records[1::2])},by_worker
            print('Actual two TLS worker JVMs: 4 aggregate users x 2 iterations, 8 distinct data rows consumed, 8 parent and 16 HTTP samples; native worker JTL proves each worker used its own disjoint shard',flush=True)
            insufficient=folder/'short.csv';insufficient.write_text('user_id,payload\nonly,one\n');assert raw('preview_managed_run',{'plan_file':'csv-plan.jmx','data_file':'short.csv','unique_key_column':'user_id'})['isError']
            dup=folder/'dup.csv';dup.write_text('user_id,payload\na,1\na,2\nb,3\nc,4\n');assert raw('preview_managed_run',{'plan_file':'csv-plan.jmx','data_file':'dup.csv','unique_key_column':'user_id'})['isError']
            wrong=folder/'wrong-header.csv';wrong.write_text('payload,user_id\n1,a\n2,b\n3,c\n4,d\n');assert raw('preview_managed_run',{'plan_file':'csv-plan.jmx','data_file':'wrong-header.csv'})['isError']
            expr=folder/'function-data.csv';expr.write_text('user_id,payload\na,${__groovy(1)}\nb,2\nc,3\nd,4\n');assert raw('preview_managed_run',{'plan_file':'csv-plan.jmx','data_file':'function-data.csv'})['isError']
            duplicates=folder/'duplicate-shards.csv'
            with duplicates.open('w',newline='') as f:w=csv.writer(f);w.writerow(['user_id','payload']);w.writerows([('repeat','one'),('repeat','two')]+records[2:])
            da2={'csv_file':duplicates.name,'worker_count':2,'has_header':True};pre=call('preview_worker_csv_partition',da2);duplicate_parts=confirm('partition_worker_csv',{**da2,'source_sha256':pre['sourceSha256'],'output_dir':'duplicate-shards'})
            assert raw('preview_managed_distributed_run',{**dp,'data_manifest_file':duplicate_parts['manifestFile']})['isError']
            bad=folder/'badplan.jmx';bad.write_text((folder/'csv-plan.jmx').read_text().replace('${__P(mcp.data.file)}','/etc/passwd'));assert raw('preview_managed_run',{'plan_file':'badplan.jmx','data_file':'source.csv'})['isError']
            assert hashlib.sha256(plan.read_bytes()).hexdigest()==src_hash
            print('Insufficient rows, duplicate unique key, unapproved CSV path, changed shard and manifest digest rejected before execution',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=45)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
