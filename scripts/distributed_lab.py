#!/usr/bin/env python3
"""Bounded native TLS RMI worker harness. Generated smoke plan or MCP-reviewed local JMX.

No external worker, global settings or reusable credentials.
"""

# In checkout fixtures live at repo root; in the installed app they sit beside this helper.
import sys as _sys, pathlib as _pathlib
_sys.path.insert(0, str(_pathlib.Path(__file__).resolve().parents[1]))
import argparse,csv,hashlib,io,json,math,os,pathlib,secrets,signal,socket,subprocess,tempfile,threading,time,xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from fixtures import advanced_lab as jmx
from package_plugin import jmeter_version

def free_ports(n):
    sockets=[]
    try:
        for _ in range(n):
            s=socket.socket();s.bind(('127.0.0.1',0));sockets.append(s)
        return [s.getsockname()[1] for s in sockets]
    finally:
        for s in sockets:s.close()

def stop(p):
    if p.poll() is None:
        try:os.killpg(p.pid,signal.SIGTERM)
        except ProcessLookupError:pass
        try:p.wait(timeout=8)
        except subprocess.TimeoutExpired:
            os.killpg(p.pid,signal.SIGKILL);p.wait(timeout=5)

def plan(folder,port):
    r=ET.Element('jmeterTestPlan',version='1.2',properties='5.0',jmeter='5.6.3')
    _,p=jmx.node(ET.SubElement(r,'hashTree'),'TestPlan','TestPlanGui','Distributed local qualification')
    t,h=jmx.node(p,'ThreadGroup','ThreadGroupGui','One user per worker')
    jmx.st(t,'ThreadGroup.on_sample_error','stopthread')
    c=ET.SubElement(t,'elementProp',name='ThreadGroup.main_controller',elementType='LoopController',guiclass='LoopControlPanel',testclass='LoopController',testname='Loop Controller',enabled='true')
    jmx.bo(c,'LoopController.continue_forever',False);jmx.st(c,'LoopController.loops','1');jmx.st(t,'ThreadGroup.num_threads','1');jmx.st(t,'ThreadGroup.ramp_time','1');jmx.bo(t,'ThreadGroup.scheduler',False)
    txn,sub=jmx.node(h,'TransactionController','TransactionControllerGui','TXN_01_Worker_Check')
    jmx.bo(txn,'TransactionController.parent',True);jmx.bo(txn,'TransactionController.includeTimers',False)
    e,children=jmx.node(sub,'HTTPSamplerProxy','HttpTestSampleGui','Worker check')
    arg=ET.SubElement(e,'elementProp',name='HTTPsampler.Arguments',elementType='Arguments',guiclass='HTTPArgumentsPanel',testclass='Arguments',testname='Arguments',enabled='true')
    ET.SubElement(arg,'collectionProp',name='Arguments.arguments')
    for k,v in {'domain':'127.0.0.1','port':port,'protocol':'http','path':'/worker/${__P(mcp.worker.id,unknown)}','method':'GET','connect_timeout':'2000','response_timeout':'2000','implementation':'HttpClient4'}.items():jmx.st(e,'HTTPSampler.'+k,v)
    jmx.bo(e,'HTTPSampler.follow_redirects',False)
    a,_=jmx.node(children,'ResponseAssertion','AssertionGui','Assert worker response')
    jmx.st(a,'Assertion.test_field','Assertion.response_code');jmx.st(a,'Assertion.test_type','8')
    c=ET.SubElement(a,'collectionProp',name='Asserion.test_strings');jmx.st(c,'0','200')
    path=folder/'worker-check.jmx';ET.indent(r);ET.ElementTree(r).write(path,encoding='utf-8',xml_declaration=True);return path

def atomic_status(output,status):
    tmp=output/'status.tmp';tmp.write_text(json.dumps(status),encoding='utf8');tmp.replace(output/'status.json')

def inventory(jm):
    h=hashlib.sha256()
    files=sorted((jm/'lib/ext').glob('*.jar'))+sorted((jm/'lib').glob('*.jar'))
    for item in files:
        if item.is_symlink() or not item.is_file():raise ValueError('Expected regular JMeter inventory JAR')
        h.update(str(item.relative_to(jm)).encode());h.update(b'\0')
        with item.open('rb') as f:h.update(hashlib.file_digest(f,'sha256').digest())
    return h.hexdigest()

def read_review(output,review_file,workers):
    if review_file!=output/'review.json' or review_file.is_symlink() or not review_file.is_file() or review_file.stat().st_size>65536:raise ValueError('Expected MCP-owned review file')
    if output.is_symlink() or not output.is_dir() or output.stat().st_mode&0o077:raise ValueError('Expected private review directory')
    review=json.loads(review_file.read_text());snapshot=output/'approved.jmx'
    expected={'approved.jmx','review.json'}|({'worker-data'} if review.get('csvRequired') else set())
    if set(x.name for x in output.iterdir())!=expected:raise ValueError('Review directory must be new and isolated')
    if snapshot.is_symlink() or not snapshot.is_file() or snapshot.stat().st_size>1024*1024:raise ValueError('Invalid reviewed plan')
    if hashlib.sha256(snapshot.read_bytes()).hexdigest()!=review['planSha256']:raise ValueError('Snapshot digest mismatch')
    if review['workerCount']!=workers or not (5<=review['timeoutSeconds']<=120) or review['aggregateUsers']!=workers*review['usersPerWorker'] or not (1<=review['aggregateUsers']<=20):raise ValueError('Invalid approved worker allocation')
    if not (1<=workers*review['maximumHttpRequestsPerWorker']<=2000 and 1<=workers*review['maximumTransactionsPerWorker']<=2000):raise ValueError('Aggregate sample limits exceeded')
    if review.get('csvRequired'):
        directory=output/'worker-data';shards=review.get('dataShards',[])
        if directory.is_symlink() or not directory.is_dir() or directory.stat().st_mode&0o077 or len(shards)!=workers:raise ValueError('Invalid private worker shard directory')
        if set(x.name for x in directory.iterdir())!={f'worker-{i+1:03d}.csv' for i in range(workers)}:raise ValueError('Unexpected worker shard files')
        for i,shard in enumerate(shards):
            name=f'worker-{i+1:03d}.csv';path=directory/name
            if shard['csvFile']!=name or shard['workerId']!=f'worker-{i+1:03d}' or path.is_symlink() or not path.is_file() or path.stat().st_size>8*1024*1024 or path.stat().st_mode&0o077:raise ValueError('Invalid staged shard')
            if hashlib.sha256(path.read_bytes()).hexdigest()!=shard['dataSha256'] or shard['records']<review['requiredDataRowsPerWorker']:raise ValueError('Worker dataset changed or insufficient')
    return review,snapshot

def populations(jtl,registries,review,started,final=False):
    # CSV is native controller output. Treat a trailing partial record as not-yet-observed.
    rows=[]
    if jtl.is_file():
        if jtl.stat().st_size>8*1024*1024:raise RuntimeError('Native JTL size exceeds bounded run limit')
        data=jtl.read_bytes()
        if data and not data.endswith(b'\n'):
            if final:raise RuntimeError('Final native JTL incomplete')
            data=data[:data.rfind(b'\n')+1]
        if data:
            reader=csv.DictReader(io.StringIO(data.decode('utf8'),newline=''))
            if not {'label','threadName','success','timeStamp','elapsed'}<=set(reader.fieldnames or []):raise RuntimeError('Native JTL lacks required fields')
            rows=list(reader)
    if len(rows)>4000:raise RuntimeError('Native sample count exceeds bounded run limit')
    expected_req=set(review['requestLabels']);expected_txn=set(review['transactionLabels']);worker_rows={f'worker-{i+1}':{'http':[],'transactions':[]} for i in range(len(registries))}
    unexplained=0
    for row in rows:
        thread=row.get('threadName') or '';label=row.get('label')
        matches=[f'worker-{i+1}' for i,port in enumerate(registries) if thread.startswith(f'127.0.0.1:{port}-')]
        kind='http' if label in expected_req else 'transactions' if label in expected_txn else None
        if len(matches)!=1 or kind is None or row.get('success') not in ('true','false'):unexplained+=1;continue
        try:elapsed=int(row['elapsed']);ts=int(row['timeStamp'])
        except (ValueError,TypeError):unexplained+=1;continue
        if elapsed<0 or elapsed>86400000 or ts<0:unexplained+=1;continue
        worker_rows[matches[0]][kind].append((elapsed,row['success']=='false',ts+elapsed))
    seconds=max(.001,time.monotonic()-started);wall_ms=int(time.time()*1000)
    def metrics(values):
        sorted_ms=sorted(v[0] for v in values);errors=sum(v[1] for v in values)
        return {'count':len(values),'errors':errors,'errorPct':100*errors/len(values) if values else None,'p95Ms':sorted_ms[math.ceil(.95*len(values))-1] if values else None,'averageMs':sum(sorted_ms)/len(values) if values else None,'ratePerSecond':len(values)/seconds,'rolling5sPerSecond':sum(0<=wall_ms-v[2]<=5000 for v in values)/min(seconds,5)}
    expected_h=review['maximumHttpRequestsPerWorker'];expected_t=review['maximumTransactionsPerWorker']
    per_worker=[]
    for label,v in worker_rows.items():
        h=metrics(v['http']);t=metrics(v['transactions'])
        item={'workerId':label,'configuredUsers':review['usersPerWorker'],'expectedHttp':expected_h,'expectedTransactions':expected_t,'http':h,'transactions':t,'reconciled':h['count']==expected_h and t['count']==expected_t}
        if review.get('csvRequired'):
            shard=review['dataShards'][int(label.split('-')[-1])-1];item.update({'dataShardId':shard['workerId'],'stagedDataSha256':shard['dataSha256'],'stagedDataRows':shard['records'],'requiredDataRows':review['requiredDataRowsPerWorker']})
        per_worker.append(item)
    return {'elapsedSeconds':seconds,'configuredAggregateUsers':review['aggregateUsers'],'http':metrics([v for g in worker_rows.values() for v in g['http']]),'transactions':metrics([v for g in worker_rows.values() for v in g['transactions']]),'workers':per_worker,'unattributedRows':unexplained,'observedJtlRows':len(rows),'reconciled':unexplained==0 and all(w['reconciled'] for w in per_worker),'note':'Observed native controller JTL rows only; worker result flush and network delivery can lag. Parent TPS and HTTP RPS are separate populations.'}

def run(jm,java,output,workers,review_file=None):
    if jmeter_version(jm)!='5.6.3':raise ValueError('Pinned JMeter 5.6.3 required')
    ver=subprocess.run([str(java/'bin/java'),'-version'],capture_output=True,text=True,check=True)
    if 'version "21.' not in ver.stderr+ver.stdout:raise ValueError('JDK 21 required')
    review=None;native_plan=None
    if review_file is not None:
        review,native_plan=read_review(output,review_file,workers)
        atomic_status(output,{'stage':'preflight','configuredAggregateUsers':review['aggregateUsers']})
    else:output.mkdir(mode=0o700,parents=False,exist_ok=False)
    seen=[];lock=threading.Lock();ids=[f'worker-{i+1}' for i in range(workers)]
    class Handler(BaseHTTPRequestHandler):
        def log_message(self,*_):pass
        def do_GET(self):
            ident=self.path.removeprefix('/worker/')
            with lock:seen.append(ident)
            self.send_response(200 if ident in ids else 400);self.send_header('Content-Length','0');self.end_headers()
    http=None
    if review is None:
        http=ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=http.serve_forever,daemon=True).start()
    stock_inventory=inventory(jm) if review is not None else None
    processes=[]
    try:
        with tempfile.TemporaryDirectory(prefix='jmeter-rmi-private-') as td:
            folder=pathlib.Path(td);os.chmod(folder,0o700)
            key=folder/'rmi.jks';password=secrets.token_urlsafe(24)
            env={**os.environ,'JAVA_HOME':str(java),'PATH':str(java/'bin')+os.pathsep+os.environ['PATH'],'HOME':str(folder),'FEATHER_WAND_TELEMETRY':'0','JVM_ARGS':f'-Djava.rmi.server.hostname=127.0.0.1 -Duser.home={folder}','HEAP':'-Xms128m -Xmx384m -XX:MaxMetaspaceSize=192m','MCP_RMI_KEY_PASSWORD':password}
            subprocess.run([str(java/'bin/keytool'),'-genkeypair','-alias','rmi','-keyalg','RSA','-keysize','2048','-validity','1','-dname','CN=Local JMeter qualification','-storetype','JKS','-keystore',str(key),'-storepass:env','MCP_RMI_KEY_PASSWORD','-keypass:env','MCP_RMI_KEY_PASSWORD','-noprompt'],env=env,capture_output=True,check=True,timeout=25)
            os.chmod(key,0o600)
            env.pop('MCP_RMI_KEY_PASSWORD')
            # Own the actual JVM PID rather than a shell wrapper: wait() then means
            # the JMeter engine really exited, not just its launching shell.
            native=[str(java/'bin/java'),'-Djava.rmi.server.hostname=127.0.0.1',f'-Duser.home={folder}','-Djava.awt.headless=true','-Xms128m','-Xmx384m','-XX:MaxMetaspaceSize=192m','-jar',str(jm/'bin/ApacheJMeter.jar')]
            props=folder/'tls.properties';props.write_text(f'server.rmi.ssl.disable=false\nserver.rmi.ssl.keystore.type=JKS\nserver.rmi.ssl.keystore.file={key}\nserver.rmi.ssl.keystore.password={password}\nserver.rmi.ssl.keystore.alias=rmi\nserver.rmi.ssl.truststore.type=JKS\nserver.rmi.ssl.truststore.file={key}\nserver.rmi.ssl.truststore.password={password}\nclient.continue_on_fail=false\nclient.tries=1\njmeter.save.saveservice.output_format=csv\njmeter.save.saveservice.print_field_names=true\njmeter.save.saveservice.autoflush=true\nmode=Standard\n',encoding='utf8');os.chmod(props,0o600)
            ports=free_ports(workers*2);registries=ports[:workers]; engines=ports[workers:]
            if review is None:native_plan=plan(output,http.server_port)
            for i,ident in enumerate(ids):
                work=folder/ident;work.mkdir(mode=0o700)
                data_args=[]
                if review is not None and review.get('csvRequired'):
                    shard=review['dataShards'][i];source=output/'worker-data'/shard['csvFile'];target=work/'worker-data.csv'
                    payload=source.read_bytes()
                    if hashlib.sha256(payload).hexdigest()!=shard['dataSha256']:raise RuntimeError('Source shard changed before worker staging')
                    fd=os.open(target,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
                    with os.fdopen(fd,'wb') as handle:handle.write(payload)
                    if hashlib.sha256(target.read_bytes()).hexdigest()!=shard['dataSha256']:raise RuntimeError('Worker staged bytes differ')
                    # RMI sets FileServer base to the controller script location. Native __P resolves
                    # the worker-local absolute file instead, even when worker JVMs share a machine.
                    data_args=['-Jmcp.data.file='+str(target)]
                with (work/'stdout').open('w') as out:
                    p=subprocess.Popen([*native,'-s','-q',str(props),'-Jserver_port='+str(registries[i]),'-Jserver.rmi.localport='+str(engines[i]),'-Jmcp.worker.id='+ident,*data_args,'-j',str(work/'native.log')],cwd=work,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
                processes.append(p)
            for i,p in enumerate(processes):
                end=time.monotonic()+30
                while time.monotonic()<end:
                    if p.poll() is not None:raise RuntimeError(f'Worker {i+1} exited')
                    try:
                        with socket.create_connection(('127.0.0.1',registries[i]),timeout=.5):break
                    except OSError:time.sleep(.25)
                else:raise RuntimeError(f'Worker {i+1} startup timeout')
            # Prove native worker listeners are bound only to loopback before the controller runs.
            # RmiUtils uses java.rmi.server.hostname as the actual SSLServerSocket bind address.
            if pathlib.Path('/usr/sbin/lsof').exists():
                for i,p in enumerate(processes):
                    children=subprocess.run(['/usr/bin/pgrep','-P',str(p.pid)],capture_output=True,text=True).stdout.split()
                    pids=','.join([str(p.pid)]+children)
                    listed=subprocess.run(['/usr/sbin/lsof','-nP','-a','-p',pids,'-iTCP','-sTCP:LISTEN'],capture_output=True,text=True).stdout
                    listeners=[line for line in listed.splitlines() if 'LISTEN' in line]
                    if not all(any(f'127.0.0.1:{port} (LISTEN)' in line for line in listeners) for port in (registries[i],engines[i])) or any('127.0.0.1:' not in line for line in listeners):raise RuntimeError('Cannot verify exact loopback worker listeners')
            targets=','.join(f'127.0.0.1:{p}' for p in registries)
            if review is not None:
                if inventory(jm)!=stock_inventory:raise RuntimeError('Stock inventory changed before execution')
                if hashlib.sha256(native_plan.read_bytes()).hexdigest()!=review['planSha256']:raise RuntimeError('Plan changed before execution')
                if review.get('csvRequired'):
                    for i,ident in enumerate(ids):
                        data=folder/ident/'worker-data.csv'
                        if hashlib.sha256(data.read_bytes()).hexdigest()!=review['dataShards'][i]['dataSha256']:raise RuntimeError('Worker dataset changed before execution')
                atomic_status(output,{'stage':'workers_ready','configuredAggregateUsers':review['aggregateUsers'],'readyWorkers':workers})
                jtl=output/'distributed.jtl';started=time.monotonic()
                with (folder/'controller.stdout').open('w') as out:
                    p=subprocess.Popen([*native,'-n','-t',str(native_plan),'-R',targets,'-q',str(props),'-l',str(jtl),'-j',str(folder/'controller.log')],cwd=folder,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
                deadline=started+review['timeoutSeconds'];timed_out=False;worker_lost=False
                try:
                    while p.poll() is None:
                        if any(w.poll() is not None for w in processes):worker_lost=True;break
                        if time.monotonic()>=deadline:timed_out=True;break
                        metrics=populations(jtl,registries,review,started)
                        atomic_status(output,{'stage':'running','readyWorkers':workers,'metrics':metrics})
                        time.sleep(.25)
                    code=p.poll()
                finally:stop(p)
                # A stopped controller could leave workers running independently. Stop owned workers before reconciling.
                for w in processes:stop(w)
                metrics=populations(jtl,registries,review,started,final=not timed_out and not worker_lost)
                state='worker_lost' if worker_lost else 'timed_out' if timed_out else 'completed' if code==0 and metrics['reconciled'] else 'incomplete'
                result={'status':state,'nativeJmeter':'5.6.3','tls':True,'scope':'local_loopback_only','workerCount':workers,'stockInventorySha256':stock_inventory,'planSha256':review['planSha256'],'businessPassed':state=='completed' and metrics['http']['errors']==0 and metrics['transactions']['errors']==0,'metrics':metrics}
                atomic_status(output,{'stage':state,'metrics':metrics});return result
            def controller(filename):
                jtl=output/filename
                with (folder/'controller.stdout').open('w') as out:
                    p=subprocess.Popen([*native,'-n','-t',str(native_plan),'-R',targets,'-q',str(props),'-l',str(jtl),'-j',str(folder/'controller.log')],cwd=folder,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
                try:code=p.wait(timeout=60)
                finally:stop(p)
                rows=list(csv.DictReader(jtl.open())) if jtl.exists() else []
                return code,rows
            code,rows=controller('distributed.jtl')
            parents=[r for r in rows if r.get('label')=='TXN_01_Worker_Check'];http_rows=[r for r in rows if r.get('label')=='Worker check']
            if code or len(parents)!=workers or len(http_rows)!=workers or len(rows)!=2*workers or any(x.get('success')!='true' for x in rows) or sorted(seen)!=sorted(ids):
                raise RuntimeError(f'Native distributed result mismatch: code={code}, samples={len(rows)}, requests={len(seen)}')
            stop(processes[-1]);before=len(seen)
            neg_code,neg_rows=controller('missing-worker.jtl')
            if len(seen)!=before or any(x.get('success')=='true' for x in neg_rows):
                raise RuntimeError('Missing worker did not fail closed')
            return {'status':'passed','nativeJmeter':'5.6.3','tls':True,'scope':'local_loopback_only','workerCount':workers,'expectedTotalThreads':workers,'observedWorkers':sorted(seen),'parentRows':len(parents),'httpRows':len(http_rows),'errors':0,'missingWorkerRejected':True,'note':'Ephemeral native TLS RMI workers executed a generated local smoke plan. No remote machine, arbitrary user JMX, or production target was contacted.'}
    finally:
        for p in processes:stop(p)
        if http is not None:http.shutdown();http.server_close()

def main():
    def interrupted(*_): raise KeyboardInterrupt()
    signal.signal(signal.SIGTERM,interrupted)
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--java-home',type=pathlib.Path,required=True);p.add_argument('--output',type=pathlib.Path,required=True);p.add_argument('--workers',type=int,choices=[1,2],default=2);p.add_argument('--review-file',type=pathlib.Path);a=p.parse_args()
    print(json.dumps(run(a.jmeter_home.resolve(),a.java_home.resolve(),a.output.resolve(),a.workers,a.review_file.absolute() if a.review_file else None)),flush=True)
if __name__=='__main__':main()
