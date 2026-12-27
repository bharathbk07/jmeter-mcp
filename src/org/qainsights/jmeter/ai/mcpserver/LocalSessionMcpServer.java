package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import org.apache.jmeter.gui.GuiPackage;

import javax.swing.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Manual native GUI local transport. No bearer token is entered by a user.
 * Each new MCP client is paired by explicit native consent; session IDs are
 * negotiated automatically over standard Streamable HTTP and never logged.
 */
final class LocalSessionMcpServer implements AutoCloseable {
    static final String PATH="/mcp";
    private static final String SESSION="Mcp-Session-Id";
    private static final String VERSION="MCP-Protocol-Version";
    private static final int MAX_BODY=2*1024*1024;
    private static final int MAX_SESSIONS=16;
    private static final long IDLE=TimeUnit.HOURS.toNanos(1);
    private static final ObjectMapper JSON=new ObjectMapper();
    private final SecureRandom random=new SecureRandom();
    private final ConcurrentHashMap<String,Session> sessions=new ConcurrentHashMap<>();
    private final AtomicBoolean live;
    private final AtomicBoolean prompting=new AtomicBoolean();
    private final AtomicReference<JDialog> dialog=new AtomicReference<>();
    private final AtomicReference<CompletableFuture<Boolean>> pending=new AtomicReference<>();
    private final AtomicLong lastPrompt=new AtomicLong();
    private final HttpServer server;
    private final ThreadPoolExecutor http=pool(4,32,"native-mcp-http"), tools=pool(4,24,"native-mcp-tool"), control=pool(1,8,"native-mcp-control");
    private final McpServerProtocol protocol;

    private record Session(String version, AtomicBoolean initialized, AtomicLong touched){}
    private static ThreadPoolExecutor pool(int n,int max,String name){
        return new ThreadPoolExecutor(n,n,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(max),r->{
            Thread t=new Thread(r,name);t.setDaemon(true);return t;
        },new ThreadPoolExecutor.AbortPolicy());
    }
    static LocalSessionMcpServer start(int port,McpServerProtocol protocol,AtomicBoolean live)throws IOException{
        return new LocalSessionMcpServer(port,protocol,live);
    }
    private LocalSessionMcpServer(int port,McpServerProtocol protocol,AtomicBoolean live)throws IOException{
        this.protocol=protocol;this.live=live;
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),port),32);
        server.setExecutor(http);server.createContext(PATH,this::receive);server.start();
    }
    int port(){return server.getAddress().getPort();}
    /** Read-only readiness checks. No artificial client session or consent bypass. */
    int checkReadiness() throws IOException {
        var ping=JSON.createObjectNode().put("jsonrpc","2.0").put("id",1).put("method","ping");
        var list=ping.deepCopy().put("method","tools/list");
        JsonNode pong=protocol.handle(ping), inventory=protocol.handle(list);
        if(pong==null||!pong.path("result").isObject()||inventory==null)
            throw new IOException("MCP protocol not ready");
        JsonNode exposed=inventory.path("result").path("tools");
        if(!exposed.isArray()||exposed.isEmpty())throw new IOException("MCP tool registry not ready");
        Set<String> names=new HashSet<>();
        for(JsonNode tool:exposed)
            if(tool.path("name").asText().isBlank()||!names.add(tool.path("name").asText())||!tool.path("inputSchema").isObject())
                throw new IOException("Invalid MCP tool inventory");
        // Verify the actual listening endpoint rejects unauthenticated tools/list.
        HttpURLConnection check=(HttpURLConnection)new URL("http://127.0.0.1:"+port()+PATH).openConnection(Proxy.NO_PROXY);
        try{
            check.setConnectTimeout(2000);check.setReadTimeout(2000);
            check.setRequestMethod("POST");check.setDoOutput(true);
            check.setRequestProperty("Content-Type","application/json");
            try(OutputStream out=check.getOutputStream()){out.write(JSON.writeValueAsBytes(list));}
            if(check.getResponseCode()!=400)throw new IOException("MCP listener/session guard not ready");
        }finally{check.disconnect();}
        return names.size();
    }
    private boolean localRequest(HttpExchange x){
        if(!x.getRemoteAddress().getAddress().isLoopbackAddress()||!PATH.equals(x.getRequestURI().getRawPath())||x.getRequestURI().getRawQuery()!=null)return false;
        String ip="127.0.0.1:"+port(),local="localhost:"+port();
        List<String> hosts=x.getRequestHeaders().get("Host");
        if(hosts==null||hosts.size()!=1||!Set.of(ip,local).contains(hosts.get(0).toLowerCase(Locale.ROOT)))return false;
        List<String> origins=x.getRequestHeaders().get("Origin");
        return origins==null||(origins.size()==1&&Set.of("http://"+ip,"http://"+local).contains(origins.get(0)));
    }
    private static String singleHeader(HttpExchange x,String name){
        var values=x.getRequestHeaders().get(name);
        return values!=null&&values.size()==1?values.get(0):null;
    }
    private void receive(HttpExchange x){
        boolean dispatched=false;
        try{
            if(!live.get()){reply(x,503,null,null);return;}
            if(!localRequest(x)){reply(x,403,null,null);return;}
            String method=x.getRequestMethod();
            if(!Set.of("POST","GET","DELETE").contains(method)){
                x.getResponseHeaders().set("Allow","POST, GET, DELETE");reply(x,405,null,null);return;
            }
            String sid=singleHeader(x,SESSION);
            if(x.getRequestHeaders().containsKey(SESSION)&&sid==null){reply(x,400,null,null);return;}
            if(!method.equals("POST")){
                Session s=session(sid);
                if(s==null){reply(x,sid==null?400:404,null,null);return;}
                if(!versionOkay(x,s)){reply(x,400,null,null);return;}
                if(method.equals("DELETE")){sessions.remove(sid,s);reply(x,204,null,null);}
                else {x.getResponseHeaders().set("Allow","POST, DELETE");reply(x,405,null,null);}
                return;
            }
            String ct=singleHeader(x,"Content-Type");
            if(ct==null||!ct.toLowerCase(Locale.ROOT).split(";",2)[0].trim().equals("application/json")){reply(x,415,null,null);return;}
            byte[] data=x.getRequestBody().readNBytes(MAX_BODY+1);
            if(data.length>MAX_BODY){reply(x,413,null,null);return;}
            JsonNode request;
            try{request=JSON.readTree(data);}catch(Exception e){reply(x,400,protocol.parseError(),null);return;}
            if(request==null||!request.isObject()){reply(x,400,null,null);return;}
            String action=request.path("method").asText("");
            if(action.equals("initialize")){
                if(sid!=null){reply(x,400,null,null);return;}
                if(!"2.0".equals(request.path("jsonrpc").asText())||!request.hasNonNull("id")){reply(x,400,null,null);return;}
                try{tools.execute(()->initialize(x,request));dispatched=true;}
                catch(RejectedExecutionException e){reply(x,429,null,null);}
                return;
            }
            Session s=session(sid);
            if(s==null){reply(x,sid==null?400:404,null,null);return;}
            if(!versionOkay(x,s)){reply(x,400,null,null);return;}
            if(action.equals("notifications/initialized")&&!request.has("id")&&"2.0".equals(request.path("jsonrpc").asText())){
                s.initialized.set(true);reply(x,202,null,null);return;
            }
            if(!s.initialized.get()){reply(x,400,null,null);return;}
            try{
                (McpServerProtocol.isControlRequest(request)?control:tools).execute(()->process(x,request,sid,s));dispatched=true;
            }catch(RejectedExecutionException e){reply(x,429,null,null);}
        }catch(Exception e){try{reply(x,400,null,null);}catch(Exception ignored){}}
        finally{if(!dispatched)x.close();}
    }
    private Session session(String id){
        if(id==null||!id.matches("[A-Za-z0-9_-]{43}"))return null;
        Session s=sessions.get(id);if(s==null)return null;
        long now=System.nanoTime();
        if(now-s.touched.get()>IDLE){sessions.remove(id,s);return null;}
        s.touched.set(now);return s;
    }
    private static boolean versionOkay(HttpExchange x,Session s){
        if(!x.getRequestHeaders().containsKey(VERSION))return true;
        return s.version.equals(singleHeader(x,VERSION));
    }
    private void initialize(HttpExchange x,JsonNode request){
        try{
            if(!live.get()){reply(x,503,null,null);return;}
            JsonNode result=protocol.handle(request);
            if(result==null||!result.path("result").isObject()){
                reply(x,400,result,null);return;
            }
            long now=System.nanoTime();
            sessions.entrySet().removeIf(e->now-e.getValue().touched.get()>IDLE);
            if(sessions.size()>=MAX_SESSIONS||!prompting.compareAndSet(false,true)){reply(x,429,null,null);return;}
            try{
                long previous=lastPrompt.get();
                if(previous!=0&&now-previous<TimeUnit.SECONDS.toNanos(3)){reply(x,429,null,null);return;}
                lastPrompt.set(now);
                String name=request.path("params").path("clientInfo").path("name").asText("Unknown");
                name=name.replaceAll("[^A-Za-z0-9 ._()/-]","?");
                if(name.length()>80)name=name.substring(0,80);
                if(!approve(name)||!live.get()){reply(x,403,null,null);return;}
                byte[] key=new byte[32];random.nextBytes(key);
                String id=Base64.getUrlEncoder().withoutPadding().encodeToString(key);
                String version=result.path("result").path("protocolVersion").asText();
                if(!live.get()){reply(x,503,null,null);return;}
                sessions.put(id,new Session(version,new AtomicBoolean(),new AtomicLong(System.nanoTime())));
                // Local session mode presents our app name; the legacy authenticated transport remains unchanged.
                if(result.path("result").path("serverInfo") instanceof com.fasterxml.jackson.databind.node.ObjectNode info)
                    info.put("name","jmeter-mcp").put("title","JMeter MCP");
                if(!live.get()){sessions.remove(id);reply(x,503,null,null);return;}
                try{reply(x,200,result,id);}catch(Exception e){sessions.remove(id);throw e;}
            }finally{prompting.set(false);lastPrompt.set(System.nanoTime());}
        }catch(Exception e){try{reply(x,500,null,null);}catch(Exception ignored){}}
        finally{x.close();}
    }
    private boolean approve(String name){
        CompletableFuture<Boolean> decision=new CompletableFuture<>();pending.set(decision);
        SwingUtilities.invokeLater(()->{
            if(!live.get()||decision.isDone()){decision.complete(false);return;}
            String allow="Allow this session",deny="Deny";
            JTextArea text=new JTextArea("A local MCP client wants to access the open JMeter plan.\n\nClient name (self-reported): "+name+
                "\n\nAllow only if you just connected this AI assistant.\nProtected edits and test execution still require approval.");
            text.setEditable(false);text.setOpaque(false);text.setLineWrap(true);text.setWrapStyleWord(true);text.setColumns(45);text.setRows(8);
            JOptionPane pane=new JOptionPane(text,JOptionPane.WARNING_MESSAGE,JOptionPane.DEFAULT_OPTION,null,new Object[]{deny,allow},deny);
            java.awt.Component parent=GuiPackage.getInstance()==null?null:GuiPackage.getInstance().getMainFrame();
            JDialog d=pane.createDialog(parent,"Allow local MCP connection?");dialog.set(d);
            javax.swing.Timer timeout=new javax.swing.Timer(30000,event->{decision.complete(false);d.dispose();});timeout.setRepeats(false);timeout.start();
            try{
                if(live.get()&&!decision.isDone())d.setVisible(true);
                decision.complete(live.get()&&allow.equals(pane.getValue()));
            }finally{timeout.stop();d.dispose();dialog.compareAndSet(d,null);}
        });
        try{return Boolean.TRUE.equals(decision.get(35,TimeUnit.SECONDS));}
        catch(Exception e){decision.complete(false);SwingUtilities.invokeLater(()->{JDialog d=dialog.get();if(d!=null)d.dispose();});return false;}
        finally{pending.compareAndSet(decision,null);}
    }
    private void process(HttpExchange x,JsonNode r,String sid,Session expected){
        try{
            if(!live.get()||session(sid)!=expected){reply(x,404,null,null);return;}
            JsonNode progress=r.path("params").path("_meta").path("progressToken");
            if(McpServerProtocol.supportsReadProgress(r)&&r.hasNonNull("id")&&
              ((progress.isTextual()&&progress.asText().length()<=128)||progress.isIntegralNumber())&&acceptsSse(x)){
                streamReadProgress(x,r,progress);return;
            }
            JsonNode result=protocol.handle(r);
            reply(x,result==null?202:200,result,null);
        }catch(Exception e){try{reply(x,500,null,null);}catch(Exception ignored){}}
        finally{x.close();}
    }
    private static boolean acceptsSse(HttpExchange x){
        for(String header:x.getRequestHeaders().getOrDefault("Accept",List.of()))
            for(String value:header.split(",")){
                String item=value.trim().toLowerCase(Locale.ROOT);
                if(item.split(";",2)[0].trim().equals("text/event-stream")&&!item.matches(".*;\\s*q=0(?:\\.0*)?(?:;.*)?$"))return true;
            }
        return false;
    }
    private static void event(OutputStream out,JsonNode value)throws IOException{
        byte[] data=JSON.writeValueAsBytes(value);if(data.length>MAX_BODY)throw new IOException("MCP event exceeds response bound");
        out.write("event: message\n".getBytes(StandardCharsets.UTF_8));out.write("data: ".getBytes(StandardCharsets.UTF_8));out.write(data);out.write("\n\n".getBytes(StandardCharsets.UTF_8));out.flush();
    }
    private static JsonNode progress(JsonNode token,int phase,String message){
        var o=JSON.createObjectNode().put("jsonrpc","2.0").put("method","notifications/progress");
        var p=o.putObject("params").put("progress",phase).put("total",1).put("message",message);p.set("progressToken",token);return o;
    }
    private void streamReadProgress(HttpExchange x,JsonNode request,JsonNode token)throws IOException{
        var headers=x.getResponseHeaders();headers.set("Content-Type","text/event-stream; charset=utf-8");headers.set("Cache-Control","no-store");headers.set("X-Content-Type-Options","nosniff");
        x.sendResponseHeaders(200,0);
        try(OutputStream out=x.getResponseBody()){
            event(out,progress(token,0,"Started read-only analysis"));
            JsonNode response=protocol.handle(request);
            event(out,progress(token,1,"Read-only analysis finished"));
            if(response!=null)event(out,response);
        }catch(IOException disconnected){/* read-only work may finish; no plan mutated */}
    }
    private static void reply(HttpExchange x,int code,JsonNode value,String id)throws IOException{
        var headers=x.getResponseHeaders();headers.set("Cache-Control","no-store");headers.set("X-Content-Type-Options","nosniff");
        if(id!=null)headers.set(SESSION,id);
        if(value==null){x.sendResponseHeaders(code,-1);return;}
        byte[] body=JSON.writeValueAsBytes(value);
        if(body.length>MAX_BODY){headers.remove(SESSION);x.sendResponseHeaders(413,-1);return;}
        headers.set("Content-Type","application/json; charset=utf-8");x.sendResponseHeaders(code,body.length);
        try(OutputStream out=x.getResponseBody()){out.write(body);}
    }
    @Override public void close(){
        live.set(false);sessions.clear();var d=pending.get();if(d!=null)d.complete(false);
        SwingUtilities.invokeLater(()->{JDialog p=dialog.get();if(p!=null)p.dispose();});
        server.stop(0);http.shutdownNow();tools.shutdownNow();control.shutdownNow();
    }
}
