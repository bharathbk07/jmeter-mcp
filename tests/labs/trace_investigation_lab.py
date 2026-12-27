"""Real native W3C trace context -> timed local parallel dependency fixture -> exact RCA evidence."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,concurrent.futures,csv,json,pathlib,queue,re,subprocess,sys,tempfile,threading,time,uuid,xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from compatibility import check,rpc
from approval_lab import sse,next_prompt,decide
from correlation_lab import make_plan
from managed_run_lab import make
from fixtures import advanced_lab as jmx
BASE=pathlib.Path(__file__).resolve().parents[2]
def now():return time.time_ns()//1_000_000
def spanid():return uuid.uuid4().hex[:16]
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def do_GET(self):
        rootstart=now();header=self.headers.get('traceparent','');m=re.fullmatch(r'00-([0-9a-f]{32})-([0-9a-f]{16})-01',header)
        if not m:
            # A normal opt-out request must not be traced.
            self.server.untraced+=1
            data=b'{"ok":true}';self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data);return
        trace,client=m.groups()
        with self.server.lock:
            self.server.headers.append((trace,client,self.path));self.server.checks+=int(self.path=='/check');bad=self.path=='/check' and self.server.checks%2==0
        root=spanid()
        def dependency(service,delay,error):
            st=now();time.sleep(delay);return {'traceId':trace,'spanId':spanid(),'parentSpanId':root,'service':service,'startMs':st,'durationMs':now()-st,'error':error}
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            db=pool.submit(dependency,'database',.32 if bad else .025,bad)
            cache=pool.submit(dependency,'cache',.18 if bad else .018,False)
            rows=[db.result(),cache.result()]
        rows.append({'traceId':trace,'spanId':root,'parentSpanId':client,'service':'gateway','startMs':rootstart,'durationMs':now()-rootstart,'error':False})
        with self.server.lock:
            self.server.spans.extend(rows)
            if bad:
                self.server.logs.append({'traceId':trace,'service':'database','timeMs':rows[0]['startMs']+1,'severity':'ERROR'})
                self.server.resources.append({'service':'database','metric':'pool_wait','startMs':rows[0]['startMs'],'endMs':rows[0]['startMs']+rows[0]['durationMs'],'breached':True})
        data=json.dumps({'ok':not bad}).encode()
        self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)

def main():
    p=argparse.ArgumentParser();p.add_argument('--jmeter-home',type=pathlib.Path,required=True);p.add_argument('--plugin-jar',type=pathlib.Path,required=True);p.add_argument('--java',required=True);a=p.parse_args()
    with tempfile.TemporaryDirectory(prefix='trace-rca-lab-') as td:
        folder=pathlib.Path(td);private=folder/'private';private.mkdir(mode=0o700);tokenfile=private/'token'
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.lock=threading.Lock();server.spans=[];server.logs=[];server.resources=[];server.headers=[];server.checks=0;server.untraced=0;server.observed=[];threading.Thread(target=server.serve_forever,daemon=True).start()
        plan=make(folder,server.server_port);tree=ET.parse(plan);root=tree.getroot()
        for ht in root.iter('hashTree'):
            elems=list(ht)
            for i,elem in enumerate(elems[:-1]):
                if elem.tag=='HTTPSamplerProxy' and elem.get('testname')=='HTTP_02_Check':
                    assertion,_=jmx.node(elems[i+1],'JSONPathAssertion','JSONPathAssertionGui','Business ok is true')
                    jmx.st(assertion,'JSON_PATH','$.ok');jmx.st(assertion,'EXPECTED_VALUE','true');jmx.bo(assertion,'JSONVALIDATION',True);jmx.bo(assertion,'ISREGEX',False)
        tree.write(plan,encoding='utf-8',xml_declaration=True)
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
            h=q.get(timeout=75);assert h;token=tokenfile.read_text().strip();url=h['mcpUrl'];identity=check(url,token,'standalone')['instanceId'];approved={'mcpUrl':url,'token':token}
            def raw(n,a):return rpc(url,token,'tools/call',{'name':n,'arguments':a},timeout=50)
            def call(n,a):
                r=raw(n,a);assert not r['isError'],r;return json.loads(r['content'][0]['text'])
            preview=call('preview_managed_run',{'plan_file':plan.name})
            def run(trace,out):
                args={'plan_file':plan.name,'plan_sha256':preview['planSha256'],'output_dir':out,'timeout_seconds':30,'trace_context':trace}
                conn,resp=sse(approved)
                try:
                    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                        f=pool.submit(raw,'start_managed_run',args);e=next_prompt(resp);assert e['toolName']=='start_managed_run' and e['arguments']==args;assert decide(approved,e['confirmId'],True)==(200,{'ok':True});r=f.result(timeout=20);assert not r['isError'],r;rid=json.loads(r['content'][0]['text'])['runId']
                finally:resp.close();conn.close()
                assert check(url,token,'standalone',identity)['instanceId']==identity
                for _ in range(160):
                    st=call('get_managed_run_status',{'run_id':rid})
                    if not st['active']:
                        if st['state']=='failed' and (folder/out/'native.log').exists():print((folder/out/'native.log').read_text()[-4000:])
                        return st
                    time.sleep(.25)
                raise AssertionError('Run did not complete')
            off=run(False,'off');assert off['state']=='completed' and server.untraced==16 and not server.headers and 'traceLinksFile' not in off,off
            on=run(True,'on');assert on['state']=='completed' and on['metrics']['http']['count']==16 and on['metrics']['http']['errors']==4,on
            assert on['metrics']['traceLinkedHttp']==16 and on['metrics']['transactions']['errors']==4,on
            links=json.loads((folder/on['traceLinksFile']).read_text());assert links['linkedHttpCount']==16 and links['missingTraceHeaders']==0 and len(server.headers)==16,links
            assert {(x['traceId'],x['clientSpanId']) for x in links['links']}=={(t,c) for t,c,_ in server.headers}
            assert all(x['transactionLabel']=='TXN_01_Worker_Check' for x in links['links']),links
            print('Native W3C opt-in: all 16 exact sent trace IDs linked to HTTP results and parent transaction; no propagation in opt-out run',flush=True)
            # Four actual HTTP-200 business failures. One trace deliberately missing; an extra time-mismatched span and unrelated trace should not be attributed.
            failed=[x for x in links['links'] if not x['success']];lost=failed[0]['traceId']
            rows=[x for x in server.spans if x['traceId']!=lost]
            mismatch=dict(rows[-1],spanId=spanid(),startMs=rows[-1]['startMs']+60000,service='unrelated-late')
            unrelated=dict(rows[-1],traceId=uuid.uuid4().hex,spanId=spanid(),parentSpanId=None,service='unrelated')
            for name,v in [('spans.json',rows+[mismatch,unrelated]),('logs.json',server.logs),('metrics.json',server.resources)]: (folder/name).write_text(json.dumps(v))
            args={'trace_links_file':on['traceLinksFile'],'span_file':'spans.json','slow_ms':200,'clock_tolerance_ms':100,'log_file':'logs.json','resource_file':'metrics.json'}
            report=call('investigate_trace_linked_results',args)
            assert report['impactedSamples']==4 and report['healthySamples']==12 and report['impactedMatched']==3 and report['missingImpacted']==1 and report['http200BusinessFailures']==4,report
            assert report['outOfWindowSpans']==1 and report['unrelatedTraceCount']==1 and report['entryParentsVerified']==15,report
            db=next(x for x in report['serviceEvidence'] if x['label']=='HTTP_02_Check' and x['service']=='database')
            assert db['impactedTraces']==3 and db['healthySameLabelTraces']==4 and db['impactedTracesWithErrorSpan']==3 and db['deltaObservedExclusiveMs']>200 and db['impactedTracesWithExactErrorLog']==3,db
            gateway=next(x for x in report['serviceEvidence'] if x['label']=='HTTP_02_Check' and x['service']=='gateway')
            assert gateway['medianImpactedObservedExclusiveMs']<80,gateway
            assert not any(x['service'].startswith('unrelated') for x in report['serviceEvidence']),report
            print('RCA: 4 HTTP-200 business failures; 3 exact traces joined, 1 missing; database evidence vs healthy same-label, overlapping dependency timing not double-counted; unrelated/late spans excluded',flush=True)
            query=report['suggestedDynatraceQuery'];dq=call('preview_dynatrace_rca_query',query)
            assert not dq['networkAccess'] and 'unixMillisFromTimestamp(start_time)' in dq['query'] and 'span.parent_id' in dq['query']
            export_args={**query,'output_file':'unconfigured-export.json'}
            conn,resp=sse(approved)
            try:
                with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                    f=pool.submit(raw,'export_dynatrace_rca_spans',export_args);ev=next_prompt(resp);assert ev['toolName']=='export_dynatrace_rca_spans' and ev['arguments']==export_args;assert decide(approved,ev['confirmId'],True)==(200,{'ok':True})
                    refusal=f.result(timeout=20);assert refusal['isError'] and 'configure exact Dynatrace' in refusal['content'][0]['text'],refusal
            finally:resp.close();conn.close()
            assert not (folder/'unconfigured-export.json').exists()
            print('Actual MCP RCA query preview constructed from impacted trace IDs; approved export fails closed without configured tenant, no network or file write',flush=True)
            (folder/'sampled.json').write_text(json.dumps({'possiblyIncomplete':True,'spans':rows}))
            sampled=call('investigate_trace_linked_results',{**args,'span_file':'sampled.json'});assert sampled['spanExportPossiblyIncomplete'] and sampled['partiallyObservedGraphs']==15,sampled
            external=folder/'external.jtl'
            with external.open('w',newline='') as f:
                w=csv.DictWriter(f,fieldnames=['timeStamp','elapsed','label','responseCode','success','trace_id']);w.writeheader()
                for row in links['links']:w.writerow({'timeStamp':row['startMs'],'elapsed':row['durationMs'],'label':row['label'],'responseCode':row['responseCode'],'success':str(row['success']).lower(),'trace_id':row['traceId']})
            result=call('investigate_trace_linked_results',{'jtl_file':'external.jtl','span_file':'spans.json','slow_ms':200})
            assert result['impactedMatched']==3 and result['entryParentsVerified']==0,result
            with external.open('a') as f:f.write(f"{links['links'][0]['startMs']},20,duplicate,200,true,{links['links'][0]['traceId']}\n")
            assert raw('investigate_trace_linked_results',{'jtl_file':'external.jtl','span_file':'spans.json','slow_ms':200})['isError']
            print('External trace-ID JTL accepted; duplicated trace IDs rejected rather than guessing request attribution',flush=True)
        finally:
            proc.stdin.close()
            try:proc.wait(timeout=25)
            except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            server.shutdown()
if __name__=='__main__':main()
