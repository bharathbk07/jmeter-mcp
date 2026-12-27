package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Bounded, operator-enabled local native RMI qualification. No arbitrary plan or target. */
final class DistributedTools implements AutoCloseable {
    private record Run(String id,Path output,Path result,Process process) {}
    private Run current;
    private boolean cancelled,closed;
    private final Thread shutdownHook=new Thread(this::close,"mcp-distributed-shutdown");
    DistributedTools(){Runtime.getRuntime().addShutdownHook(shutdownHook);}
    void register(ToolRegistry registry){
        add(registry,"start_local_distributed_check","Run an approved native JMeter TLS RMI smoke test with 1-2 separate local worker processes, one user each, fixed generated localhost test and missing-worker negative. Does not execute a user plan.",this::start,
            p("worker_count",ParamType.INTEGER,true,"1 or 2 loopback workers"),
            p("output_dir",ParamType.STRING,true,"New scoped result directory"));
        add(registry,"get_distributed_check_status","Get reconnectable status and separate parent/HTTP counts for the selected local distributed check.",this::status,
            p("run_id",ParamType.STRING,true,"Exact run ID"));
        add(registry,"stop_local_distributed_check","Stop only the selected owned local test and its ephemeral native workers.",this::stop,
            p("run_id",ParamType.STRING,true,"Exact run ID"));
    }
    private static Path config(String key,boolean executable){
        String value=System.getProperty(key,"");
        if(value.isBlank())throw new IllegalArgumentException("Operator must configure "+key);
        Path p=Path.of(value);
        if(!p.isAbsolute()||(!Files.isRegularFile(p)&&!Files.isDirectory(p))||(executable&&!Files.isExecutable(p)))throw new IllegalArgumentException("Invalid local configuration: "+key);
        return p;
    }
    private synchronized ObjectNode start(Map<String,Object> a)throws Exception{
        if(closed)throw new IllegalArgumentException("Distributed check service is closed");
        if(current!=null&&current.process.isAlive())throw new IllegalArgumentException("One local distributed check is already active");
        int workers=integer(a,"worker_count",1,2);
        Path out=path(a,"output_dir","",false),python=config("jmeter.mcp.distributed.python",true),script=config("jmeter.mcp.distributed.script",false),jmeter=config("jmeter.mcp.distributed.jmeter_home",false);
        Path log=Files.createTempFile(workspace(),".distributed-result-",".json",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Process proc=new ProcessBuilder(python.toString(),script.toString(),"--jmeter-home",jmeter.toString(),"--java-home",System.getProperty("java.home"),"--output",out.toString(),"--workers",Integer.toString(workers)).redirectOutput(log.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        current=new Run(UUID.randomUUID().toString(),out,log,proc);cancelled=false;
        return status(Map.of("run_id",current.id));
    }
    private void requireRun(Map<String,Object> a){
        if(current==null||!current.id.equals(str(a,"run_id")))throw new IllegalArgumentException("Select the current distributed check ID");
    }
    private synchronized ObjectNode status(Map<String,Object>a)throws Exception{
        requireRun(a);
        var o=JSON.createObjectNode().put("runId",current.id).put("scope","local_loopback_only");
        if(current.process.isAlive())return o.put("state",cancelled?"stopping":"running");
        if(cancelled)return o.put("state","cancelled");
        if(current.process.exitValue()!=0||Files.size(current.result)>32768)return o.put("state","failed").put("note","Local check did not qualify; consult the operator.");
        var r=JSON.readTree(Files.readString(current.result));
        if(!"passed".equals(r.path("status").asText()))return o.put("state","failed");
        return o.put("state","completed").put("resultDir",workspace().relativize(current.output).toString()).set("result",r);
    }
    private synchronized ObjectNode stop(Map<String,Object>a)throws Exception{
        requireRun(a);
        if(current.process.isAlive()){cancelled=true;current.process.destroy();}
        return status(a);
    }
    @Override public synchronized void close(){
        closed=true;
        if(Thread.currentThread()!=shutdownHook)try{Runtime.getRuntime().removeShutdownHook(shutdownHook);}catch(IllegalStateException ignored){}
        if(current!=null&&current.process.isAlive()){
            cancelled=true;var children=current.process.descendants().toList();current.process.destroy();
            try{if(!current.process.waitFor(30,TimeUnit.SECONDS)){children.forEach(ProcessHandle::destroyForcibly);current.process.destroyForcibly();}}catch(InterruptedException ex){children.forEach(ProcessHandle::destroyForcibly);current.process.destroyForcibly();Thread.currentThread().interrupt();}
        }
    }
}
