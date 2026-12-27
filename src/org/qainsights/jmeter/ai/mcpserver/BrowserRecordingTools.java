package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import java.net.URI;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Browser-only HAR recording. No global proxy, CA, provider or existing Chrome profile is modified. */
final class BrowserRecordingTools implements AutoCloseable {
    private record Session(String id,Path temp,Path output,String relativeOutput,Path metricsOutput,Path ready,Path stop,Process process) {}
    private Session current;
    private boolean closed;
    private final Thread shutdownHook = new Thread(this::close,"mcp-recording-shutdown");
    BrowserRecordingTools(){Runtime.getRuntime().addShutdownHook(shutdownHook); }
    void register(ToolRegistry r){
        add(r,"start_browser_recording","Start an approved disposable Playwright browser HAR recording. Local loopback by default; explicit operator-configured origin for other test hosts. No global proxy changes. Returns reconnectable recording ID.",this::start,
            p("start_url",ParamType.STRING,true,"Authorized starting URL"),p("har_file",ParamType.STRING,true,"New HAR output in configured workspace"),p("duration_seconds",ParamType.INTEGER,true,"10..120 second recording window"),p("headless",ParamType.BOOLEAN,false,"True for scripted recording; default visible browser"),p("steps",ParamType.OBJECT_ARRAY,false,"Optional approved click/fill/wait_text steps; no script evaluation"),p("experience_file",ParamType.STRING,false,"Optional new JSON browser timing sidecar; final measured document only"));
        add(r,"get_recording_status","Read reconnectable browser capture status. Does not read HAR payloads.",a->status());
        add(r,"stop_browser_recording","Stop the exact selected browser recording and flush its HAR.",this::stop,p("recording_id",ParamType.STRING,true,"Exact recording ID from status/start"));
    }
    private static Path configured(String key,boolean executable){
        String v=System.getProperty(key,"");if(v.isBlank())throw new IllegalArgumentException("Configure "+key+" in the local JMeter startup options");
        Path p=Path.of(v);if(!p.isAbsolute()||(!Files.isRegularFile(p)&&!Files.isDirectory(p))||(executable&&!Files.isExecutable(p)))throw new IllegalArgumentException("Invalid local browser adapter configuration: "+key);return p;
    }
    private static String origin(URI u){
        int port=u.getPort();if(port<0)port="https".equals(u.getScheme())?443:80;
        if(u.getHost()==null||u.getUserInfo()!=null||!Set.of("http","https").contains(u.getScheme()))throw new IllegalArgumentException("Use a valid approved HTTP(S) URL without embedded credentials");
        return u.getScheme()+"://"+u.getHost().toLowerCase(Locale.ROOT)+":"+port;
    }
    private synchronized JsonNode start(Map<String,Object> a)throws Exception{
        if(closed)throw new IllegalArgumentException("Recording service is stopped");
        if(current!=null&&current.process.isAlive())throw new IllegalArgumentException("Another recording is active; stop it first");
        URI url=URI.create(str(a,"start_url"));String allowed=System.getProperty("jmeter.mcp.browser.allowed_origin","");
        if(allowed.isBlank()){if(!"http".equals(url.getScheme())||!"127.0.0.1".equals(url.getHost()))throw new IllegalArgumentException("Browser recording defaults to explicit IPv4 localhost; configure an authorized test origin");}
        else if(!origin(url).equals(origin(URI.create(allowed))))throw new IllegalArgumentException("URL is outside operator-configured recording origin");
        origin(url);Path out=path(a,"har_file",".har",false); // only new output path
        Path metrics=a.containsKey("experience_file")?path(a,"experience_file",".json",false):null;
        int seconds=integer(a,"duration_seconds",10,120);boolean headless=Boolean.TRUE.equals(a.get("headless"));
        Path node=configured("jmeter.mcp.browser.node",true),script=configured("jmeter.mcp.browser.script",false),playwright=configured("jmeter.mcp.browser.playwright",false);
        List<?> steps=a.get("steps") instanceof List<?> list?list:List.of();if(steps.size()>20)throw new IllegalArgumentException("At most 20 explicit browser steps");
        for(Object step:steps){
            if(!(step instanceof Map<?,?> m)||!(m.get("action") instanceof String action)||!Set.of("click","fill","wait_text").contains(action))throw new IllegalArgumentException("Unsupported browser action");
            if(!action.equals("wait_text")&&(!(m.get("selector") instanceof String sel)||sel.isBlank()||sel.length()>512))throw new IllegalArgumentException("Missing or oversized selector");
            if(!action.equals("click")&&(!(m.get("value") instanceof String val)||val.length()>1024))throw new IllegalArgumentException("Missing or oversized input");
        }
        if(headless&&steps.isEmpty())throw new IllegalArgumentException("Headless recording requires explicit steps");
        Path temp=Files.createTempDirectory(workspace(),".recording-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Path stop=temp.resolve("stop"),ready=temp.resolve("ready"),config=temp.resolve("config.json"),tmpHar=temp.resolve("capture.har");
        var c=JSON.createObjectNode().put("startUrl",url.toString()).put("durationSeconds",seconds).put("headless",headless).put("tempHar",tmpHar.toString()).put("output",out.toString()).put("ready",ready.toString()).put("stop",stop.toString());c.set("steps",JSON.valueToTree(steps));if(metrics!=null)c.put("metricsOutput",metrics.toString()).put("tempMetrics",temp.resolve("experience.json").toString());
        String executable=System.getProperty("jmeter.mcp.browser.executable","");if(!executable.isBlank())c.put("executable",configured("jmeter.mcp.browser.executable",true).toString());
        Files.createFile(config,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));Files.writeString(config,c.toString());
        Process proc=new ProcessBuilder(node.toString(),script.toString(),playwright.toString(),config.toString()).directory(temp.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        current=new Session(UUID.randomUUID().toString(),temp,out,workspace().relativize(out).toString(),metrics,ready,stop,proc);
        proc.onExit().thenRun(()->{try{Files.deleteIfExists(config);}catch(Exception ignored){}});
        return status();
    }
    private synchronized ObjectNode status()throws java.io.IOException{
        var o=JSON.createObjectNode();
        if(current==null)return o.put("active",false).put("state","idle").put("mode","isolated_browser_har");
        boolean running=current.process.isAlive();boolean complete=Files.isRegularFile(current.output,LinkOption.NOFOLLOW_LINKS);
        o.put("recordingId",current.id).put("mode","isolated_browser_har").put("active",running).put("state",running?(Files.exists(current.stop)?"stopping":Files.exists(current.ready)?"recording":"starting"):complete&&current.process.exitValue()==0?"completed":"failed");
        if(complete)o.put("harFile",current.relativeOutput);
        if(current.metricsOutput!=null&&Files.isRegularFile(current.metricsOutput,LinkOption.NOFOLLOW_LINKS))o.put("experienceFile",workspace().relativize(current.metricsOutput).toString());
        o.put("note","HAR may contain private test data; remains in configured local workspace.");return o;
    }
    private synchronized JsonNode stop(Map<String,Object> a)throws Exception{
        if(current==null||!current.id.equals(str(a,"recording_id")))throw new IllegalArgumentException("Select the active recording ID");
        if(current.process.isAlive()&&!Files.exists(current.stop))Files.createFile(current.stop);
        return status();
    }
    @Override public synchronized void close(){
        closed=true;
        if (Thread.currentThread()!=shutdownHook) try { Runtime.getRuntime().removeShutdownHook(shutdownHook); } catch (IllegalStateException ignored) {}
        if(current!=null&&current.process.isAlive())try{
            if(!Files.exists(current.stop))Files.createFile(current.stop);
            if(!current.process.waitFor(12,TimeUnit.SECONDS)){
                current.process.descendants().forEach(ProcessHandle::destroy);current.process.destroyForcibly();
            }
        }catch(Exception e){current.process.descendants().forEach(ProcessHandle::destroy);current.process.destroyForcibly();}
    }
}
