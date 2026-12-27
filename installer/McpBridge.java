/*
 * Packaged stdio bridge: attaches to the GUI-owned local MCP or opens the
 * packaged desktop application. Never starts the headless daemon and never
 * approves a tool on the user's behalf.
 */
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.channels.*;
import java.nio.ByteBuffer;
import java.util.concurrent.Flow;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

final class McpBridge {
    static final ObjectMapper JSON = new ObjectMapper();
    static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    static final boolean MAC = System.getProperty("os.name").startsWith("Mac");
    static final int MAX_MESSAGE = 2 * 1024 * 1024;
    static final Pattern ENDPOINT = Pattern.compile("http://127\\.0\\.0\\.1:([0-9]{1,5})/mcp");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new ProxySelector() {
                @Override public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                @Override public void connectFailed(URI uri, SocketAddress address, IOException error) {}
            }).build();

    record Endpoint(URI uri, String token, String instance, String generation) {}
    private McpBridge() {}

    static Path appDirectory() throws Exception {
        return Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
    }
    static Path executable(boolean bridge) throws Exception {
        Path parent = appDirectory().getParent();
        return MAC ? parent.resolve("MacOS").resolve(bridge?"JMeter MCP Bridge":"JMeter MCP")
                : parent.resolve(bridge?"JMeter MCP Bridge.exe":"JMeter MCP.exe");
    }
    static String configJson() throws Exception {
        ObjectNode cfg=JSON.createObjectNode();
        cfg.putObject("mcpServers").putObject("jmeter").put("command",executable(true).toString());
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(cfg);
    }
    static String configToml() throws Exception {
        // JSON string escaping is valid for these absolute path TOML basic strings.
        return "[mcp_servers.jmeter]\ncommand = "+JSON.writeValueAsString(executable(true).toString())
                +"\nstartup_timeout_sec = 90\ntool_timeout_sec = 120\n";
    }

    private static String token(Path data) throws Exception {
        Path file=data.resolve("private-home/.jmeter-ai/mcp-token");
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(file.getParent()) || Files.isSymbolicLink(file.getParent().getParent())
                || Files.size(file)>4096
                || !Files.getOwner(file,LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(data,LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("Native JMeter token is not a private local file.");
        if (!WINDOWS) {
            var allowed=Set.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE);
            if(!allowed.containsAll(Files.getPosixFilePermissions(file,LinkOption.NOFOLLOW_LINKS)))
                throw new IOException("Native JMeter token permissions are not owner-only.");
        }
        String value=Files.readString(file,StandardCharsets.US_ASCII).strip();
        if (value.isEmpty() || value.chars().anyMatch(Character::isWhitespace))
            throw new IOException("Native JMeter token unavailable.");
        return value;
    }

    private static URI address(Path data) throws Exception {
        Path file=data.resolve("connection.txt");
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>8192)
            throw new IOException("Native JMeter connection not ready.");
        String value=Files.readAllLines(file).stream().filter(l->l.startsWith("Endpoint: "))
                .map(l->l.substring("Endpoint: ".length())).findFirst().orElseThrow();
        var m=ENDPOINT.matcher(value);
        if(!m.matches()||Integer.parseInt(m.group(1))<1024||Integer.parseInt(m.group(1))>65535)
            throw new IOException("Refusing nonlocal or invalid JMeter endpoint.");
        return URI.create(value);
    }

    private static boolean guiOwnsLock(Path data) throws Exception {
        Path file=data.resolve("launch.lock");
        if (Files.isSymbolicLink(file))throw new IOException("Refusing symbolic-link GUI lock.");
        try(FileChannel ch=FileChannel.open(file,StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            FileLock lock=ch.tryLock()){
            return lock==null;
        }
    }

    private static String marker(Path data) throws Exception{
        Path file=data.resolve("launch.identity");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return "";
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>128)throw new IOException("Invalid native launch marker.");
        String value=Files.readString(file).strip();
        if(!value.matches("[a-fA-F0-9-]{36}"))throw new IOException("Invalid native launch identity.");
        return value;
    }
    private static String connectionGeneration(Path data)throws Exception{
        String active=marker(data);
        if(active.isEmpty())return ""; // Earlier packaged launcher, verify runtime on each call.
        Path connection=data.resolve("connection.txt");
        if(!Files.isRegularFile(connection,LinkOption.NOFOLLOW_LINKS)||Files.size(connection)>8192)throw new IOException("Native JMeter connection not ready.");
        var lines=Files.readAllLines(connection);
        String published=lines.stream().filter(l->l.startsWith("Launch ID: ")).map(l->l.substring(11)).findFirst().orElse("");
        if(!active.equals(published))throw new IOException("Native GUI startup has not published its own connection.");
        return active;
    }

    /** Bounded HTTP response subscriber, including a full-response deadline. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]>{
        final CompletableFuture<byte[]> result=new CompletableFuture<>();
        final ByteArrayOutputStream out=new ByteArrayOutputStream();
        Flow.Subscription sub;
        public CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(Flow.Subscription s){sub=s;s.request(1);}
        public void onNext(List<ByteBuffer> chunks){
            if(result.isDone())return;
            for(ByteBuffer b:chunks){
                if(b.remaining()>MAX_MESSAGE-out.size()){
                    sub.cancel();result.completeExceptionally(new IOException("MCP response exceeds transport limit."));return;
                }
                byte[] chunk=new byte[b.remaining()];b.get(chunk);out.writeBytes(chunk);
            }
            sub.request(1);
        }
        public void onError(Throwable t){result.completeExceptionally(t);}
        public void onComplete(){result.complete(out.toByteArray());}
    }
    private static JsonNode post(URI uri,String token,JsonNode message,int seconds) throws Exception {
        byte[] request=JSON.writeValueAsBytes(message);
        if(request.length>MAX_MESSAGE)throw new IOException("MCP message exceeds transport limit.");
        HttpRequest req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(seconds))
                .header("Authorization","Bearer "+token).header("Content-Type","application/json")
                .header("Accept","application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(request)).build();
        var future=HTTP.sendAsync(req,info->new LimitedBody());
        try{
            var response=future.get(seconds,TimeUnit.SECONDS);
            if(response.statusCode()==202||response.statusCode()==204)return null;
            if(response.statusCode()!=200)throw new IOException("Native JMeter HTTP status "+response.statusCode());
            byte[] bytes=response.body();
            if(bytes.length==0)return null;
            JsonNode result=JSON.readTree(bytes);
            if(!result.isObject()&&!result.isArray())throw new IOException("Unexpected native MCP response");
            return result;
        }finally{if(!future.isDone())future.cancel(true);}
    }

    private static ObjectNode runtimeRequest() {
        ObjectNode req=JSON.createObjectNode().put("jsonrpc","2.0").put("id",UUID.randomUUID().toString()).put("method","tools/call");
        req.putObject("params").put("name","get_runtime_info").putObject("arguments");
        return req;
    }
    private static String runtimeIdentity(URI uri,String token) throws Exception{
        var req=runtimeRequest();var response=post(uri,token,req,5);
        if(response==null||!response.path("id").equals(req.path("id")))throw new IOException("Native JMeter identity unavailable.");
        var result=response.path("result");
        if(result.path("isError").asBoolean()||!result.path("content").isArray())throw new IOException("Native JMeter discovery unavailable.");
        var info=JSON.readTree(result.path("content").path(0).path("text").asText());
        if(!"embedded-gui".equals(info.path("ownerMode").asText())||!"0.14.0".equals(info.path("bridgeVersion").asText())
                ||!"5.6.3".equals(info.path("jmeterVersion").asText())||info.path("javaFeature").asInt()!=21||!info.path("planRevisionAvailable").asBoolean()
                ||!info.path("instanceId").asText().matches("[a-fA-F0-9-]{36}"))
            throw new IOException("Expected a live native JMeter GUI.");
        return info.path("instanceId").asText();
    }
    private static Endpoint discover(Path data) throws Exception {
        if(!guiOwnsLock(data))throw new IOException("Native JMeter is not running.");
        String generation=connectionGeneration(data);URI uri=address(data);String secret=token(data);
        String identity=runtimeIdentity(uri,secret);
        if(!generation.equals(connectionGeneration(data)))throw new IOException("JMeter changed during discovery.");
        return new Endpoint(uri,secret,identity,generation);
    }
    private static void checkPinned(Path data,Endpoint ep) throws Exception {
        // Refuse silent attachment to a new GUI even if the same port/token is reused.
        if(!guiOwnsLock(data)||!address(data).equals(ep.uri)||!token(data).equals(ep.token)
                ||!connectionGeneration(data).equals(ep.generation)
                ||(ep.generation.isEmpty()&&!runtimeIdentity(ep.uri,ep.token).equals(ep.instance)))
            throw new IOException("JMeter GUI changed or stopped. Reconnect the MCP client.");
    }

    private static void openGui(Path data,boolean smoke) throws Exception {
        Path app=executable(false);
        if(!Files.isRegularFile(app))throw new IOException("Packaged native JMeter launcher missing.");
        ArrayList<String> cmd=new ArrayList<>();
        if(MAC&&!smoke){
            // LaunchServices launches a separate desktop app; closing stdio does not close it.
            cmd.addAll(List.of("/usr/bin/open","-na",appDirectory().getParent().getParent().toString()));
        }else{
            cmd.add(app.toString());
            if(smoke)cmd.addAll(List.of("--smoke-data-dir",data.toString()));
        }
        Launcher.privateDirectory(data.resolve("logs"));
        ProcessBuilder pb=new ProcessBuilder(cmd);
        pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(data.resolve("logs/bridge-launch.log").toFile()));
        pb.redirectInput(ProcessBuilder.Redirect.PIPE);
        for(String k:List.of("JAVA_TOOL_OPTIONS","JDK_JAVA_OPTIONS","_JAVA_OPTIONS","CLASSPATH","JMETER_HOME"))pb.environment().remove(k);
        Process proc=pb.start();proc.getOutputStream().close();
        if(smoke)Launcher.privateText(data.resolve("bridge-smoke-gui.pid"),Long.toString(proc.pid())+"\n");
        if(MAC&&!smoke&&(!proc.waitFor(15,TimeUnit.SECONDS)||proc.exitValue()!=0))throw new IOException("Unable to open the packaged JMeter GUI.");
        // Do not register a shutdown hook that closes the GUI when the bridge/client exits.
    }

    private static Endpoint connect(Path data,boolean smoke) throws Exception{
        Launcher.privateDirectory(data);
        Path lockFile=data.resolve("mcp-connect.lock");
        if(Files.isSymbolicLink(lockFile))throw new IOException("Refusing symbolic-link connection lock.");
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(70);
        try(FileChannel channel=FileChannel.open(lockFile,StandardOpenOption.CREATE,StandardOpenOption.WRITE)){
            FileLock lock=null;
            while(lock==null&&System.nanoTime()<deadline){
                lock=channel.tryLock();
                if(lock==null)Thread.sleep(250);
            }
            if(lock==null)throw new IOException("Another JMeter connection is still starting.");
            try(FileLock held=lock){
                String previous=marker(data);boolean starting=!guiOwnsLock(data);
                if(starting){
                    if(!smoke){
                        Properties p=new Properties();Path settings=data.resolve("settings.properties");
                        if(Files.isSymbolicLink(settings))throw new IOException("Refusing symbolic-link settings.");
                        if(Files.exists(settings))try(Reader r=Files.newBufferedReader(settings)){p.load(r);}
                        Launcher.requireLoopbackPortFree(Integer.parseInt(Launcher.config(p,"port","7414")));
                    }
                    openGui(data,smoke);
                }
                while(System.nanoTime()<deadline) {
                    try{if(starting&&(marker(data).isEmpty()||marker(data).equals(previous)))throw new IOException("Waiting for the new GUI launch identity.");return discover(data);}
                    catch(Exception e){Thread.sleep(300);}
                }
                throw new IOException("Native JMeter GUI did not become ready. Open JMeter MCP and inspect local logs.");
            }
        }
    }

    private static ObjectNode error(JsonNode id,String msg){
        ObjectNode err=JSON.createObjectNode().put("jsonrpc","2.0");err.set("id",id==null?JSON.nullNode():id);
        err.putObject("error").put("code",-32603).put("message",msg);return err;
    }
    private static synchronized void send(JsonNode response)throws Exception{
        if(response!=null){System.out.println(JSON.writeValueAsString(response));System.out.flush();}
    }
    private static String line(Reader reader)throws IOException{
        StringBuilder b=new StringBuilder();int ch;
        while((ch=reader.read())!=-1&&ch!='\n'){
            if(b.length()>=MAX_MESSAGE)throw new IOException("MCP input exceeds transport limit.");
            b.append((char)ch);
        }
        return ch==-1&&b.isEmpty()?null:b.toString();
    }
    static void run(Path data,boolean smoke)throws Exception{
        Endpoint ep=connect(data,smoke);
        var pool=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(24),r->{
            Thread t=new Thread(r,"jmeter-mcp-stdio");t.setDaemon(true);return t;
        },new ThreadPoolExecutor.AbortPolicy());
        // Independent control lane for stop/ping while other requests wait on native approvals.
        var control=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8),r->{
            Thread t=new Thread(r,"jmeter-mcp-stdio-control");t.setDaemon(true);return t;
        },new ThreadPoolExecutor.AbortPolicy());
        try(Reader in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){
            String next;
            while((next=line(in))!=null){
                if(next.isBlank())continue;
                JsonNode request;
                try{request=JSON.readTree(next);}catch(Exception e){send(error(null,"Invalid JSON-RPC message."));continue;}
                if(request==null||!request.isObject()){send(error(null,"Expected a JSON-RPC request object."));continue;}
                JsonNode id=request.get("id");
                if(!"2.0".equals(request.path("jsonrpc").asText())||!request.path("method").isTextual()){
                    if(id!=null)send(error(id,"Invalid JSON-RPC request."));continue;
                }
                String method=request.path("method").asText();String tool=request.path("params").path("name").asText();
                ExecutorService lane="ping".equals(method)||"stop_test".equals(tool)||"get_execution_metrics".equals(tool)?control:pool;
                try{
                    lane.execute(()->{
                        try{
                            checkPinned(data,ep);
                            JsonNode response=post(ep.uri,ep.token,request,120);
                            // A mutating call is never retried if the result was lost.
                            if(id!=null){
                                if(response==null||!response.path("id").equals(id))send(error(id,"Native MCP returned no matching result; inspect JMeter before retrying."));
                                else send(response);
                            }
                        }catch(Exception e){
                            try{if(id!=null)send(error(id,"JMeter GUI connection failed or request did not finish. Inspect the open plan and reconnect; no action was automatically retried."));}
                            catch(Exception ignored){}
                        }
                    });
                }catch(RejectedExecutionException e){if(id!=null)send(error(id,"JMeter MCP is busy; wait for outstanding calls."));}
            }
        }finally{pool.shutdownNow();control.shutdownNow();}
    }
}
