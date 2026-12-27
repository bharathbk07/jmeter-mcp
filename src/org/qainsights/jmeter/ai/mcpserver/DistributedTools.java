package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Bounded, operator-enabled local native RMI qualification and reviewed managed plans. */
final class DistributedTools implements AutoCloseable {
    private record Run(String id,Path output,Path result,Process process,boolean managed) {}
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
        var plan=p("plan_file",ParamType.STRING,true,"Saved scoped native JMX, managed loopback HTTP profile");
        var workers=p("worker_count",ParamType.INTEGER,true,"1 or 2 local TLS workers; full group per worker");
        add(registry,"preview_managed_distributed_run","Review the exact saved JMX and multiply the bounded per-worker workload across the selected local workers; no execution.",a->preview(a),plan,workers,p("data_manifest_file",ParamType.STRING,false,"Scoped worker CSV partition manifest"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(registry,"start_managed_distributed_run","Execute an exact reviewed and explicitly approved saved JMX on 1 or 2 owned local native TLS workers. Reconcile every worker independently; no external hosts.",this::startManaged,plan,workers,
            p("plan_sha256",ParamType.STRING,true,"Exact reviewed digest"),p("expected_total_threads",ParamType.INTEGER,true,"Explicit aggregate users after multiplication"),
            p("output_dir",ParamType.STRING,true,"New private scoped result directory"),p("timeout_seconds",ParamType.INTEGER,true,"5..120 second controller budget"),p("data_manifest_file",ParamType.STRING,false,"Scoped worker CSV partition manifest"),p("data_manifest_sha256",ParamType.STRING,false,"Exact reviewed manifest digest"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(registry,"get_managed_distributed_status","Poll exact managed distributed run ID for native controller and per-worker observed HTTP/transaction results.",this::status,p("run_id",ParamType.STRING,true,"Exact distributed run ID"));
        add(registry,"stop_managed_distributed_run","Stop exact owned distributed controller and all its ephemeral worker processes.",this::stop,p("run_id",ParamType.STRING,true,"Exact distributed run ID"));
        add(registry,"preview_cluster_run","Review a saved single-group plan for the qualified controller-owned 1–2 LOCAL native TLS workers. Remote config templates are not executable by this tool.",this::preview,plan,workers,p("data_manifest_file",ParamType.STRING,false,"Scoped worker CSV partition manifest"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(registry,"start_cluster_run","One MCP coordinates all 1–2 owned local TLS JMeter workers. Exact reviewed plan and aggregate users; explicit native approval. Independent remote hosts not enabled.",this::startManaged,plan,workers,
            p("plan_sha256",ParamType.STRING,true,"Exact reviewed plan digest"),p("expected_total_threads",ParamType.INTEGER,true,"Reviewed aggregate users"),p("output_dir",ParamType.STRING,true,"New private scoped result directory"),p("timeout_seconds",ParamType.INTEGER,true,"5..120 second controller budget"),p("data_manifest_file",ParamType.STRING,false,"Scoped worker CSV partition manifest"),p("data_manifest_sha256",ParamType.STRING,false,"Exact reviewed manifest digest"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(registry,"get_cluster_status","Read exact controller-owned local distributed run and per-worker metrics from the same MCP.",this::status,p("run_id",ParamType.STRING,true,"Exact distributed run ID"));
        add(registry,"stop_cluster_run","Stop exact owned controller and its local native TLS worker processes, never arbitrary remote processes.",this::stop,p("run_id",ParamType.STRING,true,"Exact distributed run ID"));
    }
    private static ObjectNode review(ManagedPlanPolicy.Plan plan,int workers){
        int total=plan.users()*workers,req=plan.maxRequests()*workers,txn=plan.maxTransactions()*workers;
        if(total>20||req>2000||txn>2000)throw new IllegalArgumentException("Aggregate distributed limits: 20 users, 2000 HTTP samples, 2000 transactions");
        return plan.preview().put("workerCount",workers).put("usersPerWorker",plan.users()).put("aggregateUsers",total)
            .put("maximumHttpRequestsPerWorker",plan.maxRequests()).put("maximumTransactionsPerWorker",plan.maxTransactions())
            .put("maximumHttpRequests",req).put("maximumTransactions",txn).put("scope","local_loopback_only")
            .put("note","Each native worker executes the full reviewed Thread Group. Aggregate load equals users per worker times worker count.");
    }
    private static String authorized(){return ManagedPlanPolicy.origin(System.getProperty("jmeter.mcp.run.allowed_origin",""));}
    private ObjectNode preview(Map<String,Object>a)throws Exception{
        int workers=integer(a,"worker_count",1,2);
        var plan=ManagedPlanPolicy.inspect(ManagedPlanPolicy.read(path(a,"plan_file",".jmx",true)),authorized());var out=review(plan,workers);var bundle=ManagedDataStaging.distributed(plan,workers,a,false);if(bundle!=null)out.setAll(bundle.preview());return out;
    }
    private synchronized ObjectNode startManaged(Map<String,Object>a)throws Exception{
        if(closed)throw new IllegalArgumentException("Distributed service is closed");
        if(current!=null&&current.process.isAlive())throw new IllegalArgumentException("A distributed run is already active");
        int workers=integer(a,"worker_count",1,2),timeout=integer(a,"timeout_seconds",5,120);
        byte[] bytes=ManagedPlanPolicy.read(path(a,"plan_file",".jmx",true));
        var plan=ManagedPlanPolicy.inspect(bytes,authorized());var review=review(plan,workers).put("timeoutSeconds",timeout);
        if(!plan.sha256().equals(str(a,"plan_sha256")))throw new IllegalArgumentException("Plan changed since preview; review again");
        if(integer(a,"expected_total_threads",1,20)!=review.path("aggregateUsers").asInt())throw new IllegalArgumentException("Aggregate user count differs from reviewed worker allocation");
        var bundle=ManagedDataStaging.distributed(plan,workers,a,true);if(bundle!=null)review.setAll(bundle.preview());
        Path out=path(a,"output_dir","",false),python=config("jmeter.mcp.distributed.python",true),script=config("jmeter.mcp.distributed.script",false),jmeter=config("jmeter.mcp.distributed.jmeter_home",false);
        Files.createDirectory(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Files.write(out.resolve("approved.jmx"),bytes,StandardOpenOption.CREATE_NEW);if(bundle!=null)ManagedDataStaging.writeBundle(out,bundle);Files.writeString(out.resolve("review.json"),review.toString(),StandardOpenOption.CREATE_NEW);
        Path log=Files.createTempFile(workspace(),".distributed-result-",".json",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Process proc=new ProcessBuilder(python.toString(),script.toString(),"--jmeter-home",jmeter.toString(),"--java-home",System.getProperty("java.home"),"--output",out.toString(),"--workers",Integer.toString(workers),"--review-file",out.resolve("review.json").toString()).redirectOutput(log.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        current=new Run(UUID.randomUUID().toString(),out,log,proc,true);cancelled=false;
        Thread watchdog=new Thread(()->{try{if(!proc.waitFor(timeout+105L,TimeUnit.SECONDS)){var children=proc.descendants().toList();proc.destroy();if(!proc.waitFor(30,TimeUnit.SECONDS)){children.forEach(ProcessHandle::destroyForcibly);proc.destroyForcibly();}}}catch(InterruptedException e){Thread.currentThread().interrupt();}},"mcp-distributed-managed-watchdog");watchdog.setDaemon(true);watchdog.start();
        return status(Map.of("run_id",current.id));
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
        current=new Run(UUID.randomUUID().toString(),out,log,proc,false);cancelled=false;
        return status(Map.of("run_id",current.id));
    }
    private void requireRun(Map<String,Object> a){
        if(current==null||!current.id.equals(str(a,"run_id")))throw new IllegalArgumentException("Select the current distributed check ID");
    }
    private synchronized ObjectNode status(Map<String,Object>a)throws Exception{
        requireRun(a);
        var o=JSON.createObjectNode().put("runId",current.id).put("scope","local_loopback_only").put("managed",current.managed);
        if(current.managed){
            Path snapshot=current.output.resolve("status.json");
            if(Files.isRegularFile(snapshot,LinkOption.NOFOLLOW_LINKS)&&Files.size(snapshot)<65536)o.set("observation",JSON.readTree(Files.readString(snapshot)));
            o.put("resultDir",workspace().relativize(current.output).toString());
            if(Files.isRegularFile(current.output.resolve("distributed.jtl"),LinkOption.NOFOLLOW_LINKS))o.put("nativeJtl",workspace().relativize(current.output.resolve("distributed.jtl")).toString());
        }
        if(current.process.isAlive())return o.put("state",cancelled?"stopping":"running");
        if(cancelled)return o.put("state","cancelled");
        if(current.process.exitValue()!=0||Files.size(current.result)>32768)return o.put("state","failed").put("note","Local check did not qualify; consult the operator.");
        var r=JSON.readTree(Files.readString(current.result));
        if(current.managed){
            String outcome=r.path("status").asText();
            if(!Set.of("completed","incomplete","timed_out","worker_lost").contains(outcome))return o.put("state","failed");
            return o.put("state",outcome).set("result",r);
        }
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
