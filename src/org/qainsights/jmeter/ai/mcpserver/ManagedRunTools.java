package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.apache.jmeter.util.JMeterUtils;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** An MCP-owned asynchronous, isolated native JMeter run; no in-memory GUI plan changes. */
final class ManagedRunTools implements AutoCloseable {
    private record Run(String id,Path dir,Process process,long deadline) {}
    private Run current;private boolean closed;
    private final Thread hook=new Thread(this::close,"mcp-managed-run-shutdown");
    ManagedRunTools(){Runtime.getRuntime().addShutdownHook(hook);}
    void register(ToolRegistry r){
        var plan=p("plan_file",ParamType.STRING,true,"Scoped saved JMX in explicit workspace");
        add(r,"preview_managed_run","Read and validate the exact saved JMX and digest; no execution. Bounded local HTTP profile only; operator must configure the exact authorized origin.",a->{var reviewed=inspect(a);var out=reviewed.preview();var data=ManagedDataStaging.single(reviewed,a,false);if(data!=null)out.put("dataSha256",data.parsed().sha()).put("dataRows",data.parsed().rows().size()).put("uniqueKeyColumn",ManagedDataStaging.key(a));return out;},plan,p("data_file",ParamType.STRING,false,"Scoped CSV for managed data plan"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(r,"start_managed_run","Start an explicitly approved native JMeter child run from exact reviewed plan digest; bounded local HTTP profile, separate GUI/session, reconnectable ID and native JTL.",this::start,plan,
            p("plan_sha256",ParamType.STRING,true,"Exact reviewed preview digest"),p("output_dir",ParamType.STRING,true,"New scoped private result directory"),p("timeout_seconds",ParamType.INTEGER,true,"5..120 second native hard deadline"),p("trace_context",ParamType.BOOLEAN,false,"Explicit opt-in: generate unique W3C sampled traceparent headers and private trace-link metadata; default false"),p("data_file",ParamType.STRING,false,"Scoped CSV for managed data plan"),p("data_sha256",ParamType.STRING,false,"Exact reviewed dataset digest"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(r,"get_managed_run_status","Poll exact owned run ID: active threads, separate parent transaction TPS and HTTP RPS, observed errors, p95 and native JTL.",this::status,p("run_id",ParamType.STRING,true,"Exact run ID"));
        add(r,"stop_managed_run","Gracefully stop only the exact MCP-owned child run.",this::stop,p("run_id",ParamType.STRING,true,"Exact run ID"));
    }
    private static String authorized(){return ManagedPlanPolicy.origin(System.getProperty("jmeter.mcp.run.allowed_origin",""));}
    private ManagedPlanPolicy.Plan inspect(Map<String,Object>a)throws Exception{return ManagedPlanPolicy.inspect(ManagedPlanPolicy.read(path(a,"plan_file",".jmx",true)),authorized());}
    private synchronized ObjectNode start(Map<String,Object>a)throws Exception{
        if(closed)throw new IllegalArgumentException("Managed execution is closed");
        if(current!=null&&current.process.isAlive())throw new IllegalArgumentException("A managed run is already active");
        int timeout=integer(a,"timeout_seconds",5,120);
        if(a.containsKey("trace_context")&&!(a.get("trace_context") instanceof Boolean))throw new IllegalArgumentException("trace_context must be Boolean");
        boolean trace=Boolean.TRUE.equals(a.get("trace_context"));
        byte[] bytes=ManagedPlanPolicy.read(path(a,"plan_file",".jmx",true));String origin=authorized();var review=ManagedPlanPolicy.inspect(bytes,origin);
        if(!review.sha256().equals(str(a,"plan_sha256")))throw new IllegalArgumentException("Plan changed after review; obtain a new preview");
        var data=ManagedDataStaging.single(review,a,true);
        Path output=path(a,"output_dir","",false);
        Path home=Path.of(JMeterUtils.getJMeterHome()).toRealPath();
        Path java=Path.of(System.getProperty("java.home"),"bin","java");
        Path plugin=Path.of(ManagedRunTools.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String sep=System.getProperty("path.separator");
        String cp=plugin+sep+home.resolve("lib/*")+sep+home.resolve("lib/ext/*");
        Files.createDirectory(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Files.write(output.resolve("approved.jmx"),bytes,StandardOpenOption.CREATE_NEW);if(data!=null)ManagedDataStaging.write(output,data);
        String runId=UUID.randomUUID().toString();
        Files.writeString(output.resolve("mcp-run-manifest.json"),JSON.createObjectNode().put("runId",runId).put("planSha256",review.sha256()).put("startedAt",Instant.now().toString()).put("kind","managed-local").toString(),StandardOpenOption.CREATE_NEW);
        Process proc=new ProcessBuilder(java.toString(),"-Djava.awt.headless=true","-Xms128m","-Xmx512m","-cp",cp,ManagedNativeRun.class.getName(),home.toString(),output.toString(),origin,review.sha256(),Integer.toString(timeout),Boolean.toString(trace),data!=null?data.parsed().sha():"").directory(output.toFile()).redirectErrorStream(true).redirectOutput(output.resolve("native.log").toFile()).start();
        current=new Run(runId,output,proc,System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout+35));
        Run run=current;
        Thread watchdog=new Thread(()->{try{if(!proc.waitFor(timeout+35L,TimeUnit.SECONDS)){proc.descendants().forEach(ProcessHandle::destroyForcibly);proc.destroyForcibly();}}catch(InterruptedException ignored){Thread.currentThread().interrupt();}},"mcp-run-watchdog");watchdog.setDaemon(true);watchdog.start();
        return status(Map.of("run_id",run.id));
    }
    private void require(Map<String,Object>a){if(current==null||!current.id.equals(str(a,"run_id")))throw new IllegalArgumentException("Select the exact current managed run ID");}
    private synchronized ObjectNode status(Map<String,Object>a)throws Exception{
        require(a);Path f=current.dir.resolve("status.json");boolean live=current.process.isAlive();
        var o=JSON.createObjectNode().put("runId",current.id).put("active",live).put("outputDir",workspace().relativize(current.dir).toString());
        if(Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&Files.size(f)<65536){
            JsonNode observation=JSON.readTree(Files.readString(f));o.set("metrics",observation);o.put("state",live?Files.exists(current.dir.resolve("stop"))?"stopping":"running":current.process.exitValue()==0?observation.path("state").asText():"failed");
        }else o.put("state",live?"starting":"failed");
        if(!live&&Files.isRegularFile(current.dir.resolve("native.jtl"),LinkOption.NOFOLLOW_LINKS))o.put("nativeJtl",workspace().relativize(current.dir.resolve("native.jtl")).toString());
        if(!live&&Files.isRegularFile(current.dir.resolve("trace-links.json"),LinkOption.NOFOLLOW_LINKS))o.put("traceLinksFile",workspace().relativize(current.dir.resolve("trace-links.json")).toString());
        return o;
    }
    private synchronized ObjectNode stop(Map<String,Object>a)throws Exception{
        require(a);if(current.process.isAlive()&&!Files.exists(current.dir.resolve("stop")))Files.createFile(current.dir.resolve("stop"));return status(a);
    }
    @Override public synchronized void close(){
        closed=true;if(Thread.currentThread()!=hook)try{Runtime.getRuntime().removeShutdownHook(hook);}catch(IllegalStateException ignored){}
        if(current!=null&&current.process.isAlive()){
            try{if(!Files.exists(current.dir.resolve("stop")))Files.createFile(current.dir.resolve("stop"));if(!current.process.waitFor(15,TimeUnit.SECONDS)){current.process.descendants().forEach(ProcessHandle::destroyForcibly);current.process.destroyForcibly();}}
            catch(Exception ex){current.process.descendants().forEach(ProcessHandle::destroyForcibly);current.process.destroyForcibly();}
        }
    }
}
