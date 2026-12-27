"""Authenticate to the native GUI launched from the packaged app image.
Uses isolated temp data and terminates only the owned launcher/child tree.
"""
import argparse,os,pathlib,platform,signal,subprocess,sys,tempfile,time,json
ROOT=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))
from compatibility import check,CompatibilityError
def main():
 p=argparse.ArgumentParser();p.add_argument('--image',type=pathlib.Path,required=True);a=p.parse_args()
 windows=platform.system()=='Windows'
 executable=a.image/('JMeter MCP.exe' if windows else 'Contents/MacOS/JMeter MCP')
 assert executable.is_file()
 with tempfile.TemporaryDirectory(prefix='jmeter-mcp app smoke ') as td:
  data=pathlib.Path(td)/'private data'
  proc=subprocess.Popen([str(executable.resolve()),'--smoke-data-dir',str(data)],start_new_session=not windows,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
  try:
   for i in range(90):
    if proc.poll() is not None:raise RuntimeError('Native launcher exited prematurely')
    try:
     text=(data/'connection.txt').read_text()
     url=next(x.split(': ',1)[1] for x in text.splitlines() if x.startswith('Endpoint: '))
     tokenfile=data/'private-home/.jmeter-ai/mcp-token'
     info=check(url,tokenfile.read_text().strip(),'embedded-gui')
     expected={x['name'] for x in json.loads((ROOT/'docs/tools-v0.14.json').read_text(encoding='utf-8'))}
     assert info['bridgeVersion']=='0.14.0' and len(expected)==60
     assert set(info['tools'])==expected, 'Packaged tools differ from documented manifest'
     print(json.dumps({'platform':platform.system(),'arch':platform.machine(),'JMeter':info['jmeterVersion'],'javaFeature':info['javaFeature'],'bridge':info['bridgeVersion'],'tools':len(info['tools']),'authenticatedGui':True,'spaceInPath':True},indent=2))
     break
    except (OSError,ValueError,KeyError,StopIteration,CompatibilityError):time.sleep(1)
   else:raise RuntimeError('Packaged GUI endpoint did not become ready')
  finally:
   if windows:subprocess.run(['taskkill','/PID',str(proc.pid),'/T','/F'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
   else:
    try:os.killpg(proc.pid,signal.SIGTERM)
    except ProcessLookupError:pass
   try:proc.wait(timeout=20)
   except subprocess.TimeoutExpired:proc.kill();proc.wait(timeout=10)
if __name__=='__main__':main()
