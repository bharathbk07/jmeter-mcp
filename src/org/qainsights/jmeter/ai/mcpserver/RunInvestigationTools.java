package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.apache.jmeter.save.CSVSaveService;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Read-only preflight, failure evidence, managed run history and local JVM health. */
final class RunInvestigationTools {
    static final Set<String> READ_TOOLS=Set.of("preflight_run","get_failed_samples","get_run_history","analyze_generator_health");
    static void register(ToolRegistry r){
        add(r,"preflight_run","Check exact saved JMX digest, configured authorized managed-run profile, test data and local disk/heap. Does not send network requests or start a test.",RunInvestigationTools::preflight,p("plan_file",ParamType.STRING,true,"Saved scoped JMX"),p("plan_sha256",ParamType.STRING,true,"Reviewed exact plan digest"),p("data_file",ParamType.STRING,false,"Scoped CSV for managed data profile"),p("unique_key_column",ParamType.STRING,false,"Optional unique identity column"));
        add(r,"get_failed_samples","Read completed CSV JTL only; bounded failure rows with response code, timing and evidence category. Never returns raw payload or failure text or starts a replay.",RunInvestigationTools::failures,p("jtl_file",ParamType.STRING,true,"Scoped completed CSV JTL"),p("max_rows",ParamType.INTEGER,false,"1..100; default 25"),p("exclude_labels",ParamType.STRING_ARRAY,false,"Exact aggregate labels to omit"));
        add(r,"get_run_history","Read bounded run manifests from a specified workspace directory; only recorded owned managed-run metadata, not live process verification.",RunInvestigationTools::history,p("history_root",ParamType.STRING,false,"Workspace-relative folder of run directories (default workspace root)"),p("limit",ParamType.INTEGER,false,"1..50 records; default 20"));
        add(r,"analyze_generator_health","Report current owner JVM health or a recorded managed child status snapshot. Pressure flags are heuristic evidence, not proof of generator or application saturation.",RunInvestigationTools::health,p("status_file",ParamType.STRING,false,"Scoped managed status.json; omit for current owner JVM"));
    }
    static ObjectNode snapshot(){
        var rt=Runtime.getRuntime();var memory=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        var out=JSON.createObjectNode().put("availableProcessors",rt.availableProcessors()).put("heapUsedBytes",memory.getUsed()).put("heapMaxBytes",memory.getMax()).put("liveJvmThreads",ManagementFactory.getThreadMXBean().getThreadCount());
        long count=0,ms=0;for(var gc:ManagementFactory.getGarbageCollectorMXBeans()){if(gc.getCollectionCount()>=0)count+=gc.getCollectionCount();if(gc.getCollectionTime()>=0)ms+=gc.getCollectionTime();}
        out.put("gcCollectionCount",count).put("gcCollectionTimeCumulativeMs",ms);
        var os=ManagementFactory.getOperatingSystemMXBean();
        if(os instanceof com.sun.management.OperatingSystemMXBean extended){double pc=extended.getProcessCpuLoad(),host=extended.getCpuLoad();if(pc>=0&&pc<=1)out.put("processCpuFraction",pc);else out.putNull("processCpuFraction");if(host>=0&&host<=1)out.put("hostCpuFraction",host);else out.putNull("hostCpuFraction");}
        else out.putNull("processCpuFraction").putNull("hostCpuFraction");return out;
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    private static ObjectNode preflight(Map<String,Object>a)throws Exception{
        var p=ScriptDoctorTools.load(a,"plan_file");require(p.sha().equals(str(a,"plan_sha256")),"Plan changed since review");
        var o=JSON.createObjectNode().put("planSha256",p.sha()).put("nodes",p.nodes().size()).put("networkProbed",false).put("executionPerformed",false);
        var checks=o.putArray("checks");boolean eligible=false;String origin=System.getProperty("jmeter.mcp.run.allowed_origin","");
        try{var reviewed=ManagedPlanPolicy.inspect(p.bytes(),origin);var data=ManagedDataStaging.single(reviewed,a,false);eligible=true;checks.addObject().put("check","managed_profile_and_target").put("passed",true);o.put("managedMaxHttp",reviewed.maxRequests()).put("managedMaxTransactions",reviewed.maxTransactions());
            if(data!=null)o.put("reviewedDataSha256",data.parsed().sha()).put("dataRecords",data.parsed().rows().size());
        }catch(Exception e){checks.addObject().put("check","managed_profile_and_target").put("passed",false).put("detail","Plan, configured origin or required data does not satisfy the current bounded managed profile; inspect existing managed preview. No network contacted.");}
        long free=Files.getFileStore(workspace()).getUsableSpace();o.put("workspaceUsableBytes",free);boolean disk=free>=64L*1024*1024;
        checks.addObject().put("check","workspace_minimum_64MiB").put("passed",disk);o.set("ownerJvm",snapshot());o.put("readyForBoundedManagedPreview",eligible&&disk).put("note","No live worker, target or production readiness claim; existing reviewed start and native confirmation remain required.");return o;
    }
    private static String safeLabel(String l){return l.matches("[A-Za-z0-9 _.()/-]{1,128}")?l:"redacted_label";}
    private static String category(String code,String failureMessage,String responseMessage){
        if(code.equals("401")||code.equals("403"))return "authentication_or_authorization";
        if(code.matches("5[0-9]{2}"))return "http_server_error";
        if(code.matches("4[0-9]{2}"))return "http_client_error";
        if(code.matches("2[0-9]{2}"))return failureMessage.isBlank()?"http_success_sample_failed":"http_success_assertion_evidence";
        String text=(code+" "+responseMessage+" "+failureMessage).toLowerCase(Locale.ROOT);
        if(text.contains("timeout")||text.contains("timed out"))return "timeout";
        if(text.contains("unknownhost")||text.contains("name or service not known"))return "dns";
        if(text.contains("ssl")||text.contains("certificate"))return "tls";
        if(text.contains("connect"))return "connection";
        return "other_or_non_http_failure";
    }
    private static ObjectNode failures(Map<String,Object>a)throws Exception{
        Path file=path(a,"jtl_file",".jtl",true);int cap=a.containsKey("max_rows")?integer(a,"max_rows",1,100):25;Set<String> excluded=exclusions(a);
        var out=JSON.createObjectNode();var result=out.putArray("failedRows");int count=0,failed=0;
        try(var reader=Files.newBufferedReader(file)){
            String[] header=org.apache.jmeter.save.CSVSaveService.csvReadFile(reader,',');require(header!=null,"Expected CSV header");
            var h=Arrays.asList(header);int timestamp=h.indexOf("timeStamp"),elapsed=h.indexOf("elapsed"),label=h.indexOf("label"),code=h.indexOf("responseCode"),ok=h.indexOf("success"),msg=h.indexOf("failureMessage"),response=h.indexOf("responseMessage");
            require(timestamp>=0&&elapsed>=0&&label>=0&&code>=0&&ok>=0,"Expected standard CSV JTL header");
            while(true){String[] row=CSVSaveService.csvReadFile(reader,',');if(row==null||row.length==0)break;require(++count<=MAX_SAMPLES&&row.length==header.length,"Incomplete or excessive JTL");
                require(Set.of("true","false").contains(row[ok].toLowerCase(Locale.ROOT)),"Invalid success field");if(Boolean.parseBoolean(row[ok])||excluded.contains(row[label]))continue;failed++;
                if(result.size()>=cap)continue;String fm=msg<0?"":row[msg],rm=response<0?"":row[response];long ts=Long.parseLong(row[timestamp]),ms=Long.parseLong(row[elapsed]);require(ts>=0&&ms>=0,"Invalid result timing");
                result.addObject().put("rowNumber",count).put("timestampMs",ts).put("elapsedMs",ms).put("label",safeLabel(row[label])).put("responseCode",row[code].matches("[0-9]{3}")?row[code]:"non_http").put("failureMessageRecorded",!fm.isBlank()).put("category",category(row[code],fm,rm));
            }
        }
        return out.put("rowsScanned",count).put("failedRowsObserved",failed).put("truncated",failed>cap).put("note","Recorded status and redacted categories only; no body retrieval, no rerun.");
    }
    private static ObjectNode history(Map<String,Object>a)throws Exception{
        Path root=workspace(),dir=root;if(a.containsKey("history_root")){dir=root.resolve(str(a,"history_root")).normalize();require(dir.startsWith(root),"Outside workspace");Path walk=root;for(Path part:root.relativize(dir)){walk=walk.resolve(part);require(!Files.isSymbolicLink(walk),"Symlink refused");}require(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS),"Expected history directory");}
        int limit=a.containsKey("limit")?integer(a,"limit",1,50):20;var rows=new ArrayList<ObjectNode>();int scanned=0;
        try(var dirs=Files.list(dir)){for(Path child:dirs.limit(501).toList()){
            if(++scanned>500)throw new IllegalArgumentException("Select a narrower history directory (max 500 entries)");
            if(!Files.isDirectory(child,LinkOption.NOFOLLOW_LINKS))continue;
            Path manifest=child.resolve("mcp-run-manifest.json"),status=child.resolve("status.json");
            if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)||Files.size(manifest)>8192)continue;
            JsonNode m=JSON.readTree(Files.readString(manifest));String id=m.path("runId").asText(),sha=m.path("planSha256").asText(),started=m.path("startedAt").asText();
            if(!id.matches("[a-f0-9-]{36}")||!sha.matches("[a-f0-9]{64}"))continue;
            try{Instant.parse(started);}catch(Exception ex){continue;}
            var row=JSON.createObjectNode().put("runId",id).put("planSha256",sha).put("startedAt",started).put("outputDir",root.relativize(child).toString()).put("liveVerified",false).put("state","no_status");
            if(Files.isRegularFile(status,LinkOption.NOFOLLOW_LINKS)&&Files.size(status)<65536){JsonNode s=JSON.readTree(Files.readString(status));String state=s.path("state").asText();if(Set.of("starting","running","stopping","completed","cancelled","timed_out","incomplete","failed_to_stop").contains(state))row.put("state",state);if(s.path("businessPassed").isBoolean())row.put("businessPassed",s.path("businessPassed").asBoolean());}
            if(Files.isRegularFile(child.resolve("native.jtl"),LinkOption.NOFOLLOW_LINKS))row.put("nativeJtl",root.relativize(child.resolve("native.jtl")).toString());
            rows.add(row);
        }}
        rows.sort(Comparator.comparing((ObjectNode r)->r.path("startedAt").asText()).reversed());var out=JSON.createObjectNode().put("recordedRuns",rows.size()).put("truncated",rows.size()>limit).put("note","Recorded owned manifests; running state may be stale after process loss or restart. Use current exact run status for live control.");var data=out.putArray("runs");rows.stream().limit(limit).forEach(data::add);return out;
    }
    private static ObjectNode health(Map<String,Object>a)throws Exception{
        JsonNode metrics;
        String scope;
        if(a.containsKey("status_file")){
            Path file=path(a,"status_file",".json",true);require(Files.size(file)<65536,"Expected bounded native status snapshot");metrics=JSON.readTree(Files.readString(file)).path("generatorHealth");require(metrics.isObject(),"Status snapshot lacks generator-health evidence");scope="recorded_managed_child_snapshot";
        }else{metrics=snapshot();scope="current_owner_jvm";}
        var out=JSON.createObjectNode().put("scope",scope);var normalized=out.putObject("metrics");var flags=out.putArray("pressureFlags");
        for(String k:List.of("availableProcessors","heapUsedBytes","heapMaxBytes","liveJvmThreads","gcCollectionCount","gcCollectionTimeCumulativeMs","processCpuFraction","hostCpuFraction")){JsonNode n=metrics.path(k);if(n.isNumber()&&Double.isFinite(n.asDouble())&&n.asDouble()>=0)normalized.set(k,n);else normalized.putNull(k);}
        if(normalized.path("heapMaxBytes").asDouble()>0&&normalized.path("heapUsedBytes").asDouble()/normalized.path("heapMaxBytes").asDouble()>.85)flags.add("heap_above_85_percent");
        if(normalized.path("processCpuFraction").asDouble(0)>.85)flags.add("process_cpu_above_85_percent");
        if(normalized.path("hostCpuFraction").asDouble(0)>.9)flags.add("host_cpu_above_90_percent");
        return out.put("note","Single local JVM snapshot and heuristic flags; compare time-aligned generator, throughput, backend metrics and GC delta before diagnosing capacity.");
    }
}
