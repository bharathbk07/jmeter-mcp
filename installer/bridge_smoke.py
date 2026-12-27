"""Exercise the packaged stdio companion against the real isolated native GUI.
Never opens, edits or stops the user's default JMeter session.
"""
import argparse,json,os,pathlib,platform,queue,signal,socket,subprocess,threading,tempfile,time,uuid
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
ROOT=pathlib.Path(__file__).resolve().parents[1]
WINDOWS=platform.system()=="Windows"
class Client:
    def __init__(self,cmd):
        self.proc=subprocess.Popen([str(x) for x in cmd],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,
                                   text=True,bufsize=1,start_new_session=not WINDOWS)
        self.q=queue.Queue();self.errors=[]
        def read():
            for line in self.proc.stdout:
                try:self.q.put(json.loads(line))
                except ValueError:self.q.put({"_unexpected_stdout":line[:80]})
            self.q.put(None)
        def logs():
            for line in self.proc.stderr:self.errors.append(line.strip())
        threading.Thread(target=read,daemon=True).start();threading.Thread(target=logs,daemon=True).start()
    def send(self,msg):
        self.proc.stdin.write(json.dumps(msg)+"\n");self.proc.stdin.flush()
    def call(self,method,params=None,timeout=85):
        req={"jsonrpc":"2.0","id":str(uuid.uuid4()),"method":method}
        if params is not None:req["params"]=params
        self.send(req)
        response=self.q.get(timeout=timeout)
        assert response is not None and response.get("id")==req["id"],(method,response,self.errors[-3:])
        assert "error" not in response,(method,response)
        return response["result"]
    def init(self):
        r=self.call("initialize",{"protocolVersion":"2025-03-26","clientInfo":{"name":"packaged-bridge-smoke","version":"1"},"capabilities":{}})
        assert r["serverInfo"]["name"]=="feather-wand"
        self.send({"jsonrpc":"2.0","method":"notifications/initialized"})
    def tool(self,name,args=None,allow_error=False):
        r=self.call("tools/call",{"name":name,"arguments":args or {}})
        if not allow_error:assert not r["isError"],(name,r["content"][0]["text"])
        return r
    def info(self):return json.loads(self.tool("get_runtime_info")["content"][0]["text"])
    def snapshot(self):return json.loads(self.tool("get_tree_state",{"depth":-1,"include_revision":True})["content"][0]["text"])
    def close(self):
        if self.proc.poll() is None:
            self.proc.stdin.close()
            try:self.proc.wait(timeout=10)
            except subprocess.TimeoutExpired:self.proc.terminate();self.proc.wait(timeout=10)

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--image",type=pathlib.Path,required=True);a=p.parse_args()
    bridge=a.image.resolve()/("JMeter MCP Bridge.exe" if WINDOWS else "Contents/MacOS/JMeter MCP Bridge")
    launcher=a.image.resolve()/("JMeter MCP.exe" if WINDOWS else "Contents/MacOS/JMeter MCP")
    assert bridge.is_file() and launcher.is_file()
    config=json.loads(subprocess.check_output([str(bridge),"--print-mcp-config"],text=True,timeout=20))
    assert config["mcpServers"]["jmeter"]=={"command":str(bridge)}
    print("One-command config: no URL, bearer, interpreter or arguments.",flush=True)
    expected={x["name"] for x in json.loads((ROOT/"docs/tools-v0.14.json").read_text())}
    with tempfile.TemporaryDirectory(prefix="jmeter-bridge-test-") as td:
        data=pathlib.Path(td)/"isolated data";data.mkdir()
        stale_calls=[]
        class StaleServer(BaseHTTPRequestHandler):
            def log_message(self,*_):pass
            def do_POST(self):
                stale_calls.append("unexpected request");self.send_response(403);self.end_headers()
        stale_http=ThreadingHTTPServer(("127.0.0.1",0),StaleServer)
        threading.Thread(target=stale_http.serve_forever,daemon=True).start()
        stale_id=str(uuid.uuid4());(data/"launch.identity").write_text(stale_id+"\n")
        (data/"connection.txt").write_text(f"Endpoint: http://127.0.0.1:{stale_http.server_port}/mcp\nLaunch ID: {stale_id}\n")
        tf=data/"private-home/.jmeter-ai/mcp-token";tf.parent.mkdir(parents=True)
        tf.write_text("a"*64+"\n");os.chmod(tf,0o600)
        clients=[]
        try:
            cmd=[bridge,"--mcp-smoke-data-dir",data]
            primary=Client(cmd);clients.append(primary)
            secondary=Client(cmd);clients.append(secondary)
            primary.init();secondary.init()
            info=primary.info();same=secondary.info()
            assert info["ownerMode"]==same["ownerMode"]=="embedded-gui"
            assert info["instanceId"]==same["instanceId"]
            assert {x["name"] for x in primary.call("tools/list")["tools"]}==expected
            assert not stale_calls and (data/"launch.identity").read_text().strip()!=stale_id
            print("Cold start: stale endpoint never contacted; 2 simultaneous clients, 1 native GUI, 60 tools.",flush=True)
            before=primary.snapshot();guard={"expected_instance_id":before["instanceId"],"expected_revision":before["planRevision"]}
            # Non-destructive authoring of an empty synthetic thread group. No network/test run.
            primary.tool("add_element",{"element_type":"ThreadGroup","parent_id":"Test Plan","name":"Bridge fixture group",**guard})
            after=secondary.snapshot()
            assert "Bridge fixture group" in after["tree"] and after["planRevision"]>before["planRevision"]
            stale=secondary.tool("add_element",{"element_type":"ThreadGroup","parent_id":"Test Plan","name":"Stale group",**guard},allow_error=True)
            assert stale["isError"] and "stale_revision" in stale["content"][0]["text"]
            assert "Stale group" not in primary.snapshot()["tree"]
            print("Live GUI edit shared across clients; stale write rejected.",flush=True)
            primary.close()
            assert secondary.info()["instanceId"]==info["instanceId"] and "Bridge fixture group" in secondary.snapshot()["tree"]
            secondary.close()
            # Fresh client attaches to still-running GUI, not a new standalone or empty plan.
            reopened=Client(cmd);clients.append(reopened);reopened.init()
            assert reopened.info()["instanceId"]==info["instanceId"] and "Bridge fixture group" in reopened.snapshot()["tree"]
            print("EOF and reconnect: same native GUI and unsaved fixture remain.",flush=True)
            endpoint=next(l.split(": ",1)[1] for l in (data/"connection.txt").read_text().splitlines() if l.startswith("Endpoint: "))
            oldport=int(endpoint.split(":")[2].split("/")[0])
            def stop_owned():
                pid=int((data/"bridge-smoke-gui.pid").read_text().strip())
                if WINDOWS:
                    subprocess.run(["taskkill","/PID",str(pid),"/T","/F"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                else:
                    try:os.kill(pid,signal.SIGTERM)
                    except ProcessLookupError:pass
                until=time.monotonic()+15
                while time.monotonic()<until:
                    try:
                        with socket.create_connection(("127.0.0.1",oldport),timeout=.2):pass
                    except OSError:return
                    time.sleep(.2)
                raise AssertionError("Fixture GUI port did not close")
            stop_owned()
            try:reopened.info()
            except AssertionError:pass
            else:raise AssertionError("Closed GUI was silently reattached")
            reopened.close()
            new=Client(cmd);clients.append(new);new.init()
            assert new.info()["instanceId"]!=info["instanceId"]
            assert "Bridge fixture group" not in new.snapshot()["tree"]
            print("Closed GUI: stale client fails closed; new MCP client starts a new native instance.",flush=True)

        finally:
            for c in clients:c.close()
            stale_http.shutdown();stale_http.server_close()
            pidfile=data/"bridge-smoke-gui.pid"
            if pidfile.exists():
                pid=int(pidfile.read_text().strip())
                if WINDOWS:
                    subprocess.run(["taskkill","/PID",str(pid),"/T","/F"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                else:
                    try:os.kill(pid,signal.SIGTERM)
                    except ProcessLookupError:pass
                # Wait briefly for packaged launcher to terminate its own native child before deleting temp data.
                for _ in range(30):
                    if WINDOWS:time.sleep(.3);break
                    try:os.kill(pid,0)
                    except ProcessLookupError:break
                    time.sleep(.3)
if __name__=="__main__":main()
