"""Run a real, synthetic localhost JMeter MCP demo; write only a local result bundle.

The demo never uses production hosts, API keys, credentials, or uploaded test plans.
Build the pinned bridge first with build.sh. The native dashboard is produced by JMeter.
"""

import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[1]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import argparse,csv,json,os,pathlib,queue,shutil,subprocess,tempfile,threading,time
from compatibility import check,rpc,CompatibilityError
from fixtures import advanced_lab as lab

BASE=pathlib.Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jmeter-home',type=pathlib.Path,required=True)
    parser.add_argument('--feather-wand-jar',type=pathlib.Path,required=True)
    parser.add_argument('--output',type=pathlib.Path,required=True)
    args=parser.parse_args();out=args.output.resolve();out.mkdir(parents=True,exist_ok=False)
    jm=args.jmeter_home.resolve();jar=args.feather_wand_jar.resolve();started=time.monotonic();events=[]
    def stage(title,*lines):
        event={'elapsed_seconds':round(time.monotonic()-started,2),'title':title,'lines':list(lines)}
        events.append(event);(out/'demo-events.json').write_text(json.dumps(events,indent=2))
        print(title,*lines,sep='\n',flush=True)
    stage('JMeter MCP • real standalone demo','Synthetic localhost checkout API','No AI provider, telemetry or production requests')
    with tempfile.TemporaryDirectory(prefix='jmeter-mcp-demo-') as t:
        folder=pathlib.Path(t);lab.P=folder;shutil.copyfile(BASE/'fixtures/good.csv',folder/'good.csv')
        server=lab.ThreadingHTTPServer(('127.0.0.1',0),lab.Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
        proc=None;err=None
        try:
            plan=lab.make_plan(server.server_port,'good')
            props=folder/'local.properties';props.write_text('jmeter.ai.telemetry.enabled=false\njmeter.ai.embeddings.local.download=false\n')
            home=folder/'home';home.mkdir()
            env={'PATH':os.environ['PATH'],'HOME':str(home),'FEATHER_WAND_TELEMETRY':'0','LANG':'C.UTF-8'}
            cp=os.pathsep.join([str(BASE/'classes'),str(jar),str(jm/'lib/*'),str(jm/'lib/ext/*')])
            err=(folder/'daemon.log').open('w');proc=subprocess.Popen(['java',f'-Duser.home={home}','-Djava.awt.headless=true','-cp',cp,'org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain','--jmeter-home',str(jm),'--user-properties',str(props),'--plan',str(plan),'--watch-stdin'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=err,text=True,cwd=folder,env=env)
            q=queue.Queue()
            def read():
                for line in proc.stdout:
                    try:item=json.loads(line)
                    except ValueError:continue
                    if item.get('ready'):q.put(item)
                q.put(None)
            threading.Thread(target=read,daemon=True).start();h=q.get(timeout=45)
            if not h:raise RuntimeError('Daemon stopped before startup')
            def call(name,params,expected_error=None):
                result=rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':params},timeout=40)
                msg=result['content'][0]['text']
                if expected_error:
                    assert result['isError'] and expected_error in msg,msg
                elif result['isError']:raise RuntimeError(name+': '+msg)
                return msg
            info=check(h['mcpUrl'],h['token'],'standalone');instance=info['instanceId']
            stage('01 / Authenticate and discover',f"JMeter {info['jmeterVersion']}  |  Java {info['javaFeature']}  |  Bridge {info['bridgeVersion']}",f"Mode: {info['ownerMode']}  |  MCP tools: {len(info['tools'])}  |  Guarded: {len(info['revisionGuardedTools'])}",f"Installed extension JARs: {len(info['installedExtensions'])}",f"Plan revision: {info['planRevision']}  |  Dirty: {str(info['planDirty']).lower()}", 'Bearer token verified (not displayed)')
            tree=call('get_tree_state',{'depth':3});lines=[line for line in tree.splitlines() if '[TestPlan]' in line or '[ThreadGroup]' in line or '[TransactionController]' in line or '[CSVDataSet]' in line]
            # Retain native names, not verbose full internal tree paths.
            lines=[line.split(' (id=')[0] for line in lines]
            assert len(lines)>=5,tree
            stage('02 / Inspect native JMeter structure',*lines[:7])
            smoke=call('get_test_results',{'timeout_seconds':25});assert 'Total samples: 16, passed: 16, failed: 0' in smoke,smoke
            stage('03 / Execute the actual plan',smoke.splitlines()[0],'Two users • five HTTP requests each • three transaction samples each','Business assertions, dynamic extraction and quoted CSV data')
            original=info['planRevision'];guard={'expected_instance_id':instance,'expected_revision':original};group='Advanced API order lifecycle/API users'
            params={'element_id':group,'property':'ThreadGroup.num_threads','value':'1',**guard}
            changed=call('update_element_property',params)
            current=check(h['mcpUrl'],h['token'],'standalone',instance);assert current['planRevision']>original and current['planDirty']
            stage('04 / Update thread-group safely',changed,f"Revision {original} → {current['planRevision']}  |  Dirty: true")
            stale=call('update_element_property',{**params,'value':'9'},'stale_revision')
            stage('05 / Reject a stale edit',stale,'The obsolete client could not overwrite the newer plan.')
            saved=folder/'demo-saved.jmx';call('save_plan',{'file_path':str(saved),'expected_instance_id':instance,'expected_revision':current['planRevision']})
            clean=check(h['mcpUrl'],h['token'],'standalone',instance);assert not clean['planDirty']
            stage('06 / Save native JMX',f"Revision {clean['planRevision']}  |  Dirty: false",'Native .jmx saved in isolated test directory')
            jtl=folder/'demo.jtl';report=out/'report';result=subprocess.run(['bash',str(jm/'bin/jmeter'),'-n','-t',str(saved),'-l',str(jtl),'-e','-o',str(report),'-j',str(folder/'native.log')],capture_output=True,text=True,timeout=90,cwd=folder)
            assert result.returncode==0,result.stdout+result.stderr
            rows=list(csv.DictReader(jtl.open()));assert len(rows)==8 and all(r['success']=='true' for r in rows),rows
            stats=json.loads((report/'statistics.json').read_text())['Total'];assert stats['sampleCount']==5 and stats['errorCount']==0,stats
            stage('07 / Fresh CLI round-trip and report',f"JTL samples: {len(rows)} passed / {len(rows)} total",f"Native HTML report: {stats['sampleCount']} HTTP requests, {stats['errorCount']} errors",'Generated by Apache JMeter CLI from the saved plan','Demo complete • embedded GUI qualification pending')
        finally:
            if proc:
                proc.stdin.close()
                try:proc.wait(timeout=15)
                except subprocess.TimeoutExpired:proc.terminate();proc.wait(timeout=10)
            if err:err.close()
            server.shutdown()
if __name__=='__main__':main()
