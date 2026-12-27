"""Actual approved native JMX execution on two separate local TLS RMI worker JVMs."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,csv,json,pathlib,queue,subprocess,sys,tempfile,threading,time,xml.etree.ElementTree as ET,hashlib
from http.server import ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from managed_run_lab import Handler,make
class ArrivalHandler(Handler):
    def do_GET(self):
        self.server.arrivals.append(self.path)
        super().do_GET()
from correlation_lab import make_plan
from worker_inventory import export
BASE=pathlib.Path(__file__).resolve().parents[2]
def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);p.add_argument('--central-aliases',action='store_true');a=p.parse_args()
    start_tool='start_cluster_run' if a.central_aliases else 'start_managed_distributed_run'
    preview_tool='preview_cluster_run' if a.central_aliases else 'preview_managed_distributed_run'
    status_tool='get_cluster_status' if a.central_aliases else 'get_managed_distributed_status'
    stop_tool='stop_cluster_run' if a.central_aliases else 'stop_managed_distributed_run'
    with tempfile.TemporaryDirectory(prefix='managed-distributed-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),ArrivalHandler);server.observed=[];server.arrivals=[];threading.Thread(target=server.serve_forever,daemon=True).start()
        plan=make(folder,server.server_port);initial=make_plan(folder,1)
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
                r=raw(n,a);assert not r['isError'],r;return json.loads(r['content'][0]['text'])
            def start(args,allow=True,expect_error=False):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,start_tool,args);e=next_prompt(resp);assert e['toolName']==start_tool and e['arguments']==args;assert decide(approved,e['confirmId'],allow)==(200,{'ok':True})
                        r=f.result(timeout=20)
                        if not allow or expect_error:assert r['isError'],r;return None
                        assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            def wait_run(rid,live_check=False,stop_after_live=False):
                live=False;stop_requested=False;end=time.monotonic()+100
                while time.monotonic()<end:
                    st=call(status_tool,{'run_id':rid});obs=st.get('observation',{});m=obs.get('metrics',{})
                    if st['state']=='running' and obs.get('stage')=='running' and m.get('http',{}).get('count',0)>0:
                        live=True
                        if stop_after_live and not stop_requested:
                            call(stop_tool,{'run_id':rid});stop_requested=True
                    if st['state'] not in ('running','stopping'):
                        if live_check:assert live,st
                        return st
                    time.sleep(.25)
                raise AssertionError('Distributed run timeout')
            if a.central_aliases:
                import copy
                two=ET.parse(plan);tree=two.getroot().find('hashTree')[1]
                second=copy.deepcopy(tree[0]);second.set('testname','Second journey')
                tree.append(second);tree.append(copy.deepcopy(tree[1]))
                multi=folder/'two-groups.jmx';two.write(multi,encoding='utf-8',xml_declaration=True)
                meta=call('validate_plan',{'plan_file':multi.name})
                gids=[n['nodeId'] for n in meta['nodeIndex'] if n['type']=='ThreadGroup'];assert len(gids)==2
                workers=[{'worker_id':'worker'+str(i+1),'host':'worker'+str(i+1)+'.test','registry_port':1099,'engine_port':4000,'plugin_sha256':'a'*64,'data_sha256':str(i+1)*64} for i in range(3)]
                pops=[{'node_id':gids[0],'group_id':'JourneyA','aggregate_users':7},{'node_id':gids[1],'group_id':'JourneyB','aggregate_users':3}]
                cfg={'plan_file':multi.name,'plan_sha256':meta['planSha256'],'controller_host':'controller.test','callback_base_port':5000,'workers':workers,'populations':pops}
                prev=call('preview_cluster_configuration',cfg);assert prev['aggregateUsers']==10 and [list(w['populationThreads'].values()) for w in prev['workers']]==[[3,1],[2,1],[2,1]]
                assert not prev['networkVerified'] and not (folder/'cluster').exists()
                assert raw('generate_cluster_configuration',{**cfg,'configuration_sha256':'0'*64,'output_dir':'bad-config'})['isError']
                collision=copy.deepcopy(cfg);collision['workers'][1]['host']=workers[0]['host']
                assert raw('preview_cluster_configuration',collision)['isError']
                result=call('generate_cluster_configuration',{**cfg,'configuration_sha256':prev['configurationSha256'],'output_dir':'cluster'})
                cluster=folder/'cluster';assert result['bundleCreated'] and hashlib.sha256((cluster/'cluster-plan.jmx').read_bytes()).hexdigest()==prev['parameterizedPlanSha256']
                assert 'remote_hosts=worker1.test:1099,worker2.test:1099,worker3.test:1099' in (cluster/'controller.properties').read_text()
                assert 'mcp.population.JourneyA.threads=3' in (cluster/'worker1.properties').read_text() and 'mcp.population.JourneyB.threads=1' in (cluster/'worker3.properties').read_text()
                xml=ET.parse(cluster/'cluster-plan.jmx');assert [e.text for e in xml.findall(".//ThreadGroup/stringProp[@name='ThreadGroup.num_threads']")]==['$'+'{__P(mcp.population.JourneyA.threads,0)}','$'+'{__P(mcp.population.JourneyB.threads,0)}']
                observed={'workers':[{'workerId':w['workerId'],'threads':w['aggregateWorkerUsers'],'jmeterVersion':'5.6.3','javaFeature':21,'pluginInventorySha256':w['expectedPluginInventorySha256'],'dataSha256':w['expectedDataSha256']} for w in prev['workers']]}
                inventory=folder/'observed.json';inventory.write_text(json.dumps(observed))
                ver={'cluster_manifest':'cluster/cluster-manifest.json','observed_inventory':inventory.name,'configuration_sha256':prev['configurationSha256']}
                assert call('verify_cluster_workers',ver)['inventoryConsistent'] and not call('verify_cluster_workers',ver)['networkVerified']
                observed['workers'].pop();inventory.write_text(json.dumps(observed));assert not call('verify_cluster_workers',ver)['inventoryConsistent']
                print('Central configuration: 3 declared offline workers allocated 7/3 as 3/1+2/1+2/1; digest-bound native JMX and TLS templates generated, duplicate ports and missing inventory rejected; no network check claimed.',flush=True)
            records=[['alice-demo','a,comma'],['bob-demo','quoted "value"'],['charlie-demo','line1\nline2'],['delta-demo','தமிழ்'],['alice-demo','a,comma'],['eve-demo',''],['frank-demo','end']]
            data=folder/'data.csv'
            with data.open('w',newline='',encoding='utf8') as f:w=csv.writer(f);w.writerow(['user','value']);w.writerows(records)
            pa={'csv_file':'data.csv','worker_count':2,'has_header':True}
            d=call('preview_worker_csv_partition',pa);assert d['dataRecords']==7 and d['duplicateInputRecords']==1 and [x['records'] for x in d['workers']]==[4,3],d
            assert 'alice-demo' not in json.dumps(d)
            invalid=folder/'invalid.csv';invalid.write_text('user,value\nalice,1\nbob\ncharlie,3\n');assert raw('preview_worker_csv_partition',{**pa,'csv_file':'invalid.csv'})['isError']
            def partition(args,allow=True,expect_error=False):
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'partition_worker_csv',args);e=next_prompt(resp);assert e['toolName']=='partition_worker_csv' and e['arguments']==args;assert decide(approved,e['confirmId'],allow)==(200,{'ok':True})
                        r=f.result(timeout=15)
                        if not allow or expect_error:assert r['isError'],r;return
                        assert not r['isError'],r;return json.loads(r['content'][0]['text'])
                finally:resp.close();conn.close()
            pa.update({'source_sha256':d['sourceSha256'],'output_dir':'refused-data'})
            partition(pa,False);assert not (folder/'refused-data').exists()
            partition({**pa,'source_sha256':'0'*64,'output_dir':'stale-data'},expect_error=True);assert not (folder/'stale-data').exists()
            shards=partition({**pa,'output_dir':'shards'});assert 'alice-demo' not in json.dumps(shards)
            manifests=[]
            for i,w in enumerate(shards['workers']):
                shard=folder/'shards'/w['csvFile']
                with shard.open(newline='',encoding='utf8') as f:rows=list(csv.reader(f))
                assert rows[0]==['user','value'] and rows[1:]==records[i::2],rows
                assert hashlib.sha256(shard.read_bytes()).hexdigest()==w['dataSha256'] and shard.stat().st_mode&0o077==0
                rec=export(a.jmeter_home.resolve(),pathlib.Path(a.java).resolve().parent.parent,w['workerId'],1,folder/'shards',w['csvFile']);rec['expectedDataSha256']=w['dataSha256'];manifests.append(rec)
            manifest={'pluginInventorySha256':manifests[0]['pluginInventorySha256'],'runtimeInventorySha256':manifests[0]['runtimeInventorySha256'],'workers':manifests}
            (folder/'worker-inventory.json').write_text(json.dumps(manifest))
            assert call('validate_distributed_manifest',{'manifest_file':'worker-inventory.json','expected_total_threads':2})['manifestConsistent']
            manifests[1]['dataSha256']='0'*64;(folder/'worker-inventory.json').write_text(json.dumps(manifest))
            assert not call('validate_distributed_manifest',{'manifest_file':'worker-inventory.json','expected_total_threads':2})['manifestConsistent']
            manifests[1]['dataSha256']=manifests[1]['expectedDataSha256'];manifests[1]['runtimeInventorySha256']='0'*64;(folder/'worker-inventory.json').write_text(json.dumps(manifest))
            assert not call('validate_distributed_manifest',{'manifest_file':'worker-inventory.json','expected_total_threads':2})['manifestConsistent']
            print('Worker data: 7 records split 4/3, quoted/multiline/Unicode preserved, private files, duplicate-input warning, denied/stale refused; actual stock inventory + correct shard hashes passed; mismatched data or runtime rejected',flush=True)
            preview=call(preview_tool,{'plan_file':plan.name,'worker_count':2});assert preview['usersPerWorker']==1 and preview['aggregateUsers']==2 and preview['maximumHttpRequests']==32 and preview['maximumTransactions']==16,preview
            args={'plan_file':plan.name,'plan_sha256':preview['planSha256'],'worker_count':2,'expected_total_threads':2,'output_dir':'denied','timeout_seconds':40}
            start(args,False);assert not (folder/'denied').exists()
            start({**args,'expected_total_threads':1,'output_dir':'wrong-total'},expect_error=True);assert not (folder/'wrong-total').exists()
            start({**args,'plan_sha256':'0'*64,'output_dir':'stale'},expect_error=True);assert not (folder/'stale').exists()
            before=len(server.observed);r=start({**args,'output_dir':'good'});rid=r['runId'];assert check(url,token,'standalone',identity)['instanceId']==identity
            assert raw(stop_tool,{'run_id':'wrong'})['isError']
            result=wait_run(rid,True);assert result['state']=='completed',result
            m=result['result']['metrics'];assert m['http']['count']==32 and m['transactions']['count']==16 and m['reconciled'] and m['unattributedRows']==0 and result['result']['businessPassed'],result
            assert len(server.observed)-before==32 and all(w['http']['count']==16 and w['transactions']['count']==8 and w['reconciled'] for w in m['workers']),m
            assert (folder/'good/distributed.jtl').is_file() and hashlib.sha256(plan.read_bytes()).hexdigest()==preview['planSha256']
            print('Managed distributed: 2 workers, 2 aggregate users, 16 parent transactions, 32 HTTP rows, live per-worker observations reconciled; approval, stale digest and wrong allocation rejected',flush=True)
            bad=folder/'bad.jmx';bad.write_text(plan.read_text().replace('/check','/fail'));bad_preview=call(preview_tool,{'plan_file':bad.name,'worker_count':2})
            r=start({**args,'plan_file':bad.name,'plan_sha256':bad_preview['planSha256'],'output_dir':'failed-business'});result=wait_run(r['runId'])
            assert result['state']=='completed' and not result['result']['businessPassed'] and result['result']['metrics']['http']['errors']==16 and result['result']['metrics']['transactions']['errors']==16,result
            print('Managed distributed failure: 16 HTTP and 16 parent failures, complete transport is not business success',flush=True)
            longer=folder/'long.jmx';rt=ET.parse(plan);rt.getroot().find(".//stringProp[@name='LoopController.loops']").text='20';rt.write(longer,encoding='utf-8',xml_declaration=True)
            pp=call(preview_tool,{'plan_file':longer.name,'worker_count':2})
            r=start({**args,'plan_file':longer.name,'plan_sha256':pp['planSha256'],'output_dir':'cancelled'});result=wait_run(r['runId'],True,True);assert result['state']=='cancelled',result
            before=len(server.arrivals);time.sleep(1);assert len(server.arrivals)==before,'New worker request arrived after cancellation'
            print('Active-run distributed cancellation stopped all worker traffic',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=45)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
