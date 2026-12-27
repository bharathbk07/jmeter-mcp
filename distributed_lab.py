#!/usr/bin/env python3
"""Native two-worker JMeter TLS RMI smoke test; only generated localhost traffic.

No user JMX, no external worker, no global settings, no reusable credentials.
A temporary controller and two stock workers are started and always cleaned up.
"""
import argparse,csv,json,os,pathlib,secrets,signal,socket,subprocess,tempfile,threading,time,xml.etree.ElementTree as ET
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

def run(jm,java,output,workers):
    if jmeter_version(jm)!='5.6.3':raise ValueError('Pinned JMeter 5.6.3 required')
    ver=subprocess.run([str(java/'bin/java'),'-version'],capture_output=True,text=True,check=True)
    if 'version "21.' not in ver.stderr+ver.stdout:raise ValueError('JDK 21 required')
    output.mkdir(mode=0o700,parents=False,exist_ok=False)
    seen=[];lock=threading.Lock();ids=[f'worker-{i+1}' for i in range(workers)]
    class Handler(BaseHTTPRequestHandler):
        def log_message(self,*_):pass
        def do_GET(self):
            ident=self.path.removeprefix('/worker/')
            with lock:seen.append(ident)
            self.send_response(200 if ident in ids else 400);self.send_header('Content-Length','0');self.end_headers()
    http=ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=http.serve_forever,daemon=True).start()
    processes=[]
    try:
        with tempfile.TemporaryDirectory(prefix='jmeter-rmi-private-') as td:
            folder=pathlib.Path(td);os.chmod(folder,0o700)
            key=folder/'rmi.jks';password=secrets.token_urlsafe(24)
            env={**os.environ,'JAVA_HOME':str(java),'PATH':str(java/'bin')+os.pathsep+os.environ['PATH'],'HOME':str(folder),'FEATHER_WAND_TELEMETRY':'0','JVM_ARGS':f'-Djava.rmi.server.hostname=127.0.0.1 -Duser.home={folder}','HEAP':'-Xms128m -Xmx384m -XX:MaxMetaspaceSize=192m','MCP_RMI_KEY_PASSWORD':password}
            subprocess.run([str(java/'bin/keytool'),'-genkeypair','-alias','rmi','-keyalg','RSA','-keysize','2048','-validity','1','-dname','CN=Local JMeter qualification','-storetype','JKS','-keystore',str(key),'-storepass:env','MCP_RMI_KEY_PASSWORD','-keypass:env','MCP_RMI_KEY_PASSWORD','-noprompt'],env=env,capture_output=True,check=True,timeout=25)
            os.chmod(key,0o600)
            env.pop('MCP_RMI_KEY_PASSWORD')
            props=folder/'tls.properties';props.write_text(f'server.rmi.ssl.disable=false\nserver.rmi.ssl.keystore.type=JKS\nserver.rmi.ssl.keystore.file={key}\nserver.rmi.ssl.keystore.password={password}\nserver.rmi.ssl.keystore.alias=rmi\nserver.rmi.ssl.truststore.type=JKS\nserver.rmi.ssl.truststore.file={key}\nserver.rmi.ssl.truststore.password={password}\nclient.continue_on_fail=false\nclient.tries=1\njmeter.save.saveservice.output_format=csv\njmeter.save.saveservice.print_field_names=true\n',encoding='utf8');os.chmod(props,0o600)
            ports=free_ports(workers*2);registries=ports[:workers]; engines=ports[workers:];native_plan=plan(output,http.server_port)
            for i,ident in enumerate(ids):
                work=folder/ident;work.mkdir(mode=0o700)
                with (work/'stdout').open('w') as out:
                    p=subprocess.Popen(['bash',str(jm/'bin/jmeter'),'-s','-q',str(props),'-Jserver_port='+str(registries[i]),'-Jserver.rmi.localport='+str(engines[i]),'-Jmcp.worker.id='+ident,'-j',str(work/'native.log')],cwd=work,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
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
            def controller(filename):
                jtl=output/filename
                with (folder/'controller.stdout').open('w') as out:
                    p=subprocess.Popen(['bash',str(jm/'bin/jmeter'),'-n','-t',str(native_plan),'-R',targets,'-q',str(props),'-l',str(jtl),'-j',str(folder/'controller.log')],cwd=folder,env=env,stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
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
        http.shutdown();http.server_close()

def main():
    def interrupted(*_): raise KeyboardInterrupt()
    signal.signal(signal.SIGTERM,interrupted)
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--java-home',type=pathlib.Path,required=True);p.add_argument('--output',type=pathlib.Path,required=True);p.add_argument('--workers',type=int,choices=[1,2],default=2);a=p.parse_args()
    print(json.dumps(run(a.jmeter_home.resolve(),a.java_home.resolve(),a.output.resolve(),a.workers)),flush=True)
if __name__=='__main__':main()
