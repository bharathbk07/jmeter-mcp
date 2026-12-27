package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.save.CSVSaveService;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.agent.tool.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** Local, bounded, explicitly scoped engineering tools shared by both native transports. */
public final class EngineeringTools {
    static final ObjectMapper JSON = new ObjectMapper();
    static final long MAX_BYTES = 32L * 1024 * 1024;
    static final int MAX_SAMPLES = 250_000;
    public static final Set<String> READ_TOOLS = Set.of("get_execution_metrics","analyze_jtl","validate_sla","compare_baseline",
        "investigate_errors","calculate_workload","analyze_multi_session_correlation","validate_distributed_manifest",
        "analyze_dynatrace_evidence","get_recording_status","preview_dynatrace_trace_query","preview_managed_run","preview_managed_distributed_run","preview_worker_csv_partition","investigate_trace_linked_results","preview_dynatrace_rca_query","preview_api_definition");
    private EngineeringTools() { }
    @FunctionalInterface interface Operation { JsonNode run(Map<String,Object> a) throws Exception; }
    static ToolParameter p(String name, ParamType type, boolean required, String desc) {
        return ToolParameter.builder(name,type).required(required).description(desc).build();
    }
    static void add(ToolRegistry registry,String name,String description,Operation op,ToolParameter... params) {
        var b=ToolSpec.builder(name).description(description);for(var param:params)b.addParameter(param);var spec=b.build();
        registry.register(new Tool() {
            public ToolSpec getSpec(){return spec;}
            public ToolResult execute(Map<String,Object> a){
                try{return ToolResult.ok(op.run(a).toString());}
                catch(IllegalArgumentException e){return ToolResult.error("invalid_input",e.getMessage());}
                catch(Exception e){return ToolResult.error("operation_failed","Local operation failed; check input format, permissions and JMeter logs. No raw input or credential returned.");}
            }
        });
    }
    static String str(Map<String,Object> a,String k){Object v=a.get(k);if(!(v instanceof String s)||s.isBlank()||s.length()>4096)throw new IllegalArgumentException("Required nonempty "+k);return s;}
    static double num(Map<String,Object> a,String k,double lo,double hi){Object v=a.get(k);if(!(v instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<lo||n.doubleValue()>hi)throw new IllegalArgumentException(k+" outside allowed range");return n.doubleValue();}
    static int integer(Map<String,Object> a,String k,int lo,int hi){double n=num(a,k,lo,hi);if(n!=Math.rint(n))throw new IllegalArgumentException(k+" must be integral");return (int)n;}
    static Path workspace() throws IOException {
        String configured=System.getProperty("jmeter.mcp.workspace","");
        if(configured.isBlank())throw new IllegalArgumentException("Configure jmeter.mcp.workspace to an explicit local test-artifact directory.");
        Path p=Path.of(configured).toRealPath();if(!Files.isDirectory(p))throw new IllegalArgumentException("Invalid workspace directory");return p;
    }
    static Path path(Map<String,Object> a,String k,String suffix,boolean exists) throws IOException {
        Path root=workspace(), p=root.resolve(str(a,k)).normalize();
        if(!p.startsWith(root)||p.equals(root)||(!suffix.isEmpty()&&!p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(suffix)))throw new IllegalArgumentException("Select a scoped "+suffix+" path");
        Path walk=root;for(Path part:root.relativize(p)){walk=walk.resolve(part);if(Files.isSymbolicLink(walk))throw new IllegalArgumentException("Symlink paths are refused");}
        if(exists){if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_BYTES)throw new IllegalArgumentException("Expected a regular file <=32 MiB");}
        else if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)||!Files.isDirectory(p.getParent(),LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Output must be new and parent directory must exist");
        return p;
    }
    static JsonNode jsonFile(Map<String,Object> a,String key,String suffix) throws IOException {
        Path f=path(a,key,suffix,true);try(var in=Files.newInputStream(f,LinkOption.NOFOLLOW_LINKS)){return JSON.readTree(in);}
    }
    record Sample(long start,long ms,String label,String code,boolean success,String threadName) {}
    record Results(List<Sample> samples,long min,long max) {}
    static Set<String> exclusions(Map<String,Object> a) {
        Object raw=a.get("exclude_labels");
        if(raw==null)return Set.of();if(!(raw instanceof List<?> list)||list.size()>1000||list.stream().anyMatch(x->!(x instanceof String)))throw new IllegalArgumentException("Invalid exclude_labels");
        var out=new HashSet<String>();for(Object x:list)out.add((String)x);return out;
    }
    static Results readJtl(Path p,Set<String> excluded) throws IOException {
        List<Sample> samples=new ArrayList<>();long min=Long.MAX_VALUE,max=Long.MIN_VALUE;
        try(var reader=Files.newBufferedReader(p,StandardCharsets.UTF_8)){
            String[] h=CSVSaveService.csvReadFile(reader,',');var keys=Arrays.asList(h==null?new String[0]:h);
            int ts=keys.indexOf("timeStamp"),elapsed=keys.indexOf("elapsed"),label=keys.indexOf("label"),code=keys.indexOf("responseCode"),ok=keys.indexOf("success"),count=keys.indexOf("SampleCount"),thread=keys.indexOf("threadName");
            if(ts<0||elapsed<0||label<0||code<0||ok<0)throw new IllegalArgumentException("Expected standard timestamp/elapsed/label/responseCode/success JMeter CSV header");
            int limit=0;
            while(true){
                String[] line=CSVSaveService.csvReadFile(reader,',');if(line==null||line.length==0)break;
                if(++limit>MAX_SAMPLES)throw new IllegalArgumentException("JTL row limit exceeded; use a filtered/exported sample set");
                if(line.length!=h.length)throw new IllegalArgumentException("Incomplete or malformed JTL row; wait for writer flush");
                if(count>=0&&!line[count].equals("1"))throw new IllegalArgumentException("Aggregated JTL samples are unsupported");
                long start=Long.parseLong(line[ts]),ms=Long.parseLong(line[elapsed]);if(start<0||ms<0||ms>86_400_000L||start>Long.MAX_VALUE-ms)throw new IllegalArgumentException("Invalid epoch timestamp or elapsed ms");
                if(!line[ok].equalsIgnoreCase("true")&&!line[ok].equalsIgnoreCase("false"))throw new IllegalArgumentException("Invalid success value");
                min=Math.min(min,start);max=Math.max(max,start+ms);
                if(!excluded.contains(line[label])){
                    if(line[label].length()>256)throw new IllegalArgumentException("Sampler label exceeds 256 characters");
                    String c=line[code].matches("[0-9]{3}")?line[code]:"non_http_or_exception";
                    samples.add(new Sample(start,ms,line[label],c,Boolean.parseBoolean(line[ok]),thread<0?null:line[thread]));
                }
            }
        }
        if(samples.isEmpty())throw new IllegalArgumentException("No eligible complete sample rows");
        return new Results(samples,min,max);
    }
    static ObjectNode stats(List<Sample> samples,long durationMs) {
        List<Long> times=samples.stream().map(Sample::ms).sorted().toList();
        long errors=samples.stream().filter(s->!s.success).count();
        ObjectNode o=JSON.createObjectNode();o.put("samples",samples.size()).put("errors",errors).put("errorPct",100.0*errors/samples.size());
        o.put("averageMs",times.stream().mapToLong(Long::longValue).average().orElse(0));o.put("p50Ms",percentile(times,.50)).put("p90Ms",percentile(times,.90)).put("p95Ms",percentile(times,.95)).put("p99Ms",percentile(times,.99)).put("maxMs",times.get(times.size()-1));
        if(durationMs>0)o.put("samplesPerSecond",samples.size()*1000.0/durationMs);else o.putNull("samplesPerSecond");return o;
    }
    static long percentile(List<Long> times,double p){return times.get(Math.max(0,(int)Math.ceil(p*times.size())-1));}
    static ObjectNode summary(Results r){
        long duration=r.max-r.min;ObjectNode o=stats(r.samples,duration);o.put("observedSpanMs",duration).put("percentileMethod","nearest_rank").put("timestampConvention","epoch_ms_sample_start").put("rateBasis","first sample start to last sample end; no ramp exclusion unless input is filtered");
        o.put("population","all included sample rows; transaction parents and HTTP samples may coexist. Exclude explicit labels to isolate a population.");
        var groups=new TreeMap<String,List<Sample>>();for(Sample s:r.samples)groups.computeIfAbsent(s.label,k->new ArrayList<>()).add(s);
        if(groups.size()>1000)throw new IllegalArgumentException("Sampler label cardinality exceeds 1000");
        var labels=o.putArray("labels");for(var e:groups.entrySet()){var entry=stats(e.getValue(),duration);entry.put("label",e.getKey());labels.add(entry);}return o;
    }
    private static Set<String> exactNames(Map<String,Object> a,String key,int max){
        Object raw=a.get(key);if(!(raw instanceof List<?> list)||list.isEmpty()||list.size()>max)throw new IllegalArgumentException("Provide nonempty "+key);
        Set<String> names=new LinkedHashSet<>();
        for(Object value:list)if(!(value instanceof String name)||name.isBlank()||name.length()>256||name.chars().anyMatch(c->c<32)||!names.add(name))
            throw new IllegalArgumentException("Invalid or duplicate name in "+key);
        return names;
    }
    private static ObjectNode population(List<Sample> rows,long duration,String rateName){
        ObjectNode node;
        if(rows.isEmpty()){
            node=JSON.createObjectNode().put("samples",0).put("errors",0);
            for(String key:List.of("errorPct","averageMs","p50Ms","p90Ms","p95Ms","p99Ms","maxMs"))node.putNull(key);
            node.putNull(rateName);node.put("observed",false);
        }else{
            node=stats(rows,duration);node.put("observed",true);
            node.set(rateName,node.remove("samplesPerSecond"));
        }
        return node;
    }
    private static ObjectNode groupSummary(Results r,Map<String,Object> a){
        if(!exclusions(a).isEmpty())throw new IllegalArgumentException("Do not exclude labels from a combined result; specify complete populations.");
        var groups=exactNames(a,"thread_groups",100);
        var txns=exactNames(a,"parent_transaction_labels",1000);
        var http=exactNames(a,"http_request_labels",1000);
        if(!Collections.disjoint(txns,http))throw new IllegalArgumentException("Parent transaction and HTTP labels must be disjoint.");
        Map<String,List<Sample>> byGroup=new LinkedHashMap<>();
        for(String group:groups)byGroup.put(group,new ArrayList<>());
        Map<String,String> threadGroupCache=new HashMap<>();
        List<Sample> allHttp=new ArrayList<>(),allTxn=new ArrayList<>();
        for(Sample row:r.samples){
            if(row.threadName==null||row.threadName.length()>512)throw new IllegalArgumentException("A standard local JMeter threadName column is required.");
            String group=threadGroupCache.get(row.threadName);
            if(group==null){
                var matcher=java.util.regex.Pattern.compile("^(.+) [1-9][0-9]*-[1-9][0-9]*$").matcher(row.threadName);
                if(!matcher.matches()||!groups.contains(matcher.group(1)))throw new IllegalArgumentException("Unmatched native local thread name; verify exact Thread Group names.");
                group=matcher.group(1);threadGroupCache.put(row.threadName,group);
            }
            if(txns.contains(row.label))allTxn.add(row);
            else if(http.contains(row.label))allHttp.add(row);
            else throw new IllegalArgumentException("Unclassified JTL label; provide complete parent and HTTP labels.");
            byGroup.get(group).add(row);
        }
        long duration=r.max-r.min;
        ObjectNode report=JSON.createObjectNode().put("observedSpanMs",duration).put("rateBasis","common first sample start to last sample end; JTL rows only").put("populationBasis","explicit disjoint parent and HTTP labels; do not add parent and child counts");
        report.set("http",population(allHttp,duration,"requestsPerSecond"));
        report.set("transactions",population(allTxn,duration,"transactionsPerSecond"));
        var out=report.putArray("threadGroups");
        for(var entry:byGroup.entrySet()){
            var group=out.addObject().put("threadGroup",entry.getKey()).put("observed",!entry.getValue().isEmpty());
            List<Sample> h=entry.getValue().stream().filter(q->http.contains(q.label)).toList();
            List<Sample> t=entry.getValue().stream().filter(q->txns.contains(q.label)).toList();
            group.set("http",population(h,duration,"requestsPerSecond"));
            group.set("transactions",population(t,duration,"transactionsPerSecond"));
            var labels=group.putArray("labels");
            Map<String,List<Sample>> byLabel=new TreeMap<>();
            for(Sample row:entry.getValue())byLabel.computeIfAbsent(row.label,k->new ArrayList<>()).add(row);
            for(var label:byLabel.entrySet()){
                boolean parent=txns.contains(label.getKey());
                var metrics=population(label.getValue(),duration,parent?"transactionsPerSecond":"requestsPerSecond");
                metrics.put("label",label.getKey()).put("kind",parent?"parent_transaction":"http");labels.add(metrics);
            }
        }
        var omittedHttp=report.putArray("unobservedHttpLabels");var omittedTxn=report.putArray("unobservedParentLabels");
        Set<String> usedHttp=new HashSet<>(),usedTxn=new HashSet<>();for(Sample q:allHttp)usedHttp.add(q.label);for(Sample q:allTxn)usedTxn.add(q.label);
        http.stream().filter(n->!usedHttp.contains(n)).forEach(omittedHttp::add);txns.stream().filter(n->!usedTxn.contains(n)).forEach(omittedTxn::add);
        report.put("note","A group with no rows or a population with zero rows has no measured latency; CSV listeners may omit HTTP children. Local standard thread names only; no distributed name inference.");
        return report;
    }
    static Results results(Map<String,Object> a,String k)throws IOException{return readJtl(path(a,k,".jtl",true),exclusions(a));}
    public static void register(ToolRegistry reg,String mode) {
        ToolParameter file=p("jtl_file",ParamType.STRING,true,"Relative CSV JTL path under configured test workspace");
        ToolParameter exclude=p("exclude_labels",ParamType.STRING_ARRAY,false,"Exact sampler labels to exclude, e.g. aggregate transaction rows");
        add(reg,"get_execution_metrics","Live native JVM thread counters and optional observed CSV JTL snapshot. JTL metrics are flushed rows only; without a JTL no sample rates are claimed.",a->{
            var counts=JMeterContextService.getThreadCounts();var o=JSON.createObjectNode();
            boolean running=TestPlanRunner.hasActiveRun()||counts.activeThreads>0;
            o.put("mode",mode).put("running",running).put("activeThreads",counts.activeThreads).put("startedThreads",counts.startedThreads).put("finishedThreads",counts.finishedThreads);
            long start=JMeterContextService.getTestStartTime();if(running&&start>0)o.put("elapsedMs",Math.max(0,System.currentTimeMillis()-start));else o.putNull("elapsedMs");
            if(a.containsKey("jtl_file")){o.set("observedJtl",summary(results(a,"jtl_file")));o.put("note","Observed rows may lag the live engine; choose the JTL for this run.");}
            else o.put("note","No JTL selected. Native thread counts only; sample latency/throughput unavailable.");
            return o;
        },p("jtl_file",ParamType.STRING,false,"Optional currently written CSV JTL in configured workspace"),exclude);
        add(reg,"analyze_jtl","Analyze local JMeter CSV JTL. Optional same-plan groups and explicit HTTP/parent labels produce separate per-group and overall metrics using a common time interval.",a->{
            var r=results(a,"jtl_file");
            return a.containsKey("thread_groups")||a.containsKey("parent_transaction_labels")||a.containsKey("http_request_labels")?groupSummary(r,a):summary(r);
        },file,exclude,p("thread_groups",ParamType.STRING_ARRAY,false,"Exact native local Thread Group names; supply with both label lists"),
            p("parent_transaction_labels",ParamType.STRING_ARRAY,false,"Complete disjoint native parent transaction labels"),
            p("http_request_labels",ParamType.STRING_ARRAY,false,"Complete disjoint HTTP request labels"));
        add(reg,"validate_sla","Evaluate run-level SLA on a selected CSV JTL, with minimum sample evidence and no mutation.",a->{
            var s=summary(results(a,"jtl_file"));int min=integer(a,"min_samples",1,MAX_SAMPLES);
            var o=JSON.createObjectNode();var checks=o.putArray("checks");boolean enough=s.path("samples").asInt()>=min,pass=enough;boolean specified=false;
            for(String key:List.of("max_p95_ms","max_error_pct","min_samples_per_second")){
                if(!a.containsKey(key))continue;specified=true;
                double threshold=num(a,key,0,key.equals("max_error_pct")?100:1e9);
                String metric=key.equals("max_p95_ms")?"p95Ms":key.equals("max_error_pct")?"errorPct":"samplesPerSecond";
                JsonNode value=s.path(metric);boolean hit=value.isNumber()&&(key.startsWith("min")?value.asDouble()>=threshold:value.asDouble()<=threshold);
                checks.addObject().put("metric",metric).put("threshold",threshold).set("observed",value);((ObjectNode)checks.get(checks.size()-1)).put("passed",hit);pass&=hit;
            }
            if(!specified)throw new IllegalArgumentException("Specify at least one SLA threshold");
            o.put("status",!enough?"insufficient_samples":pass?"pass":"fail").put("minimumSamples",min).put("samples",s.path("samples").asInt());return o;
        },file,exclude,p("min_samples",ParamType.INTEGER,true,"Minimum eligible rows"),p("max_p95_ms",ParamType.NUMBER,false,"Maximum p95 milliseconds"),p("max_error_pct",ParamType.NUMBER,false,"Maximum error percent"),p("min_samples_per_second",ParamType.NUMBER,false,"Minimum samples per second"));
        add(reg,"compare_baseline","Compare exact selected baseline and candidate JTL populations. Reports deltas; not statistical proof or automatic release approval.",a->{
            var b=summary(results(a,"baseline_jtl"));var c=summary(results(a,"candidate_jtl"));var o=JSON.createObjectNode();o.set("baseline",b);o.set("candidate",c);
            var d=o.putObject("delta");for(String m:List.of("averageMs","p95Ms","p99Ms","errorPct","samplesPerSecond"))if(b.path(m).isNumber()&&c.path(m).isNumber())d.put(m,c.path(m).asDouble()-b.path(m).asDouble());
            var bl=new HashSet<String>();b.path("labels").forEach(n->bl.add(n.path("label").asText()));var cl=new HashSet<String>();c.path("labels").forEach(n->cl.add(n.path("label").asText()));o.put("sameLabelSet",bl.equals(cl));o.put("warning","Compare matched workload mix, duration, environment and sample population before drawing a regression conclusion.");return o;
        },p("baseline_jtl",ParamType.STRING,true,"Baseline CSV JTL"),p("candidate_jtl",ParamType.STRING,true,"Candidate CSV JTL"),exclude);
        add(reg,"investigate_errors","Group failed samples by sampler and response code, with ranked p95 evidence. No raw response body or speculative root cause.",a->{
            var r=results(a,"jtl_file");var errors=new TreeMap<String,Integer>();for(var s:r.samples)if(!s.success)errors.merge(s.label+" | "+s.code,1,Integer::sum);
            var o=JSON.createObjectNode();var arr=o.putArray("failureGroups");errors.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed()).limit(50).forEach(e->arr.addObject().put("labelAndCode",e.getKey()).put("count",e.getValue()));
            var labels=new ArrayList<JsonNode>();summary(r).path("labels").forEach(labels::add);labels.sort(Comparator.comparingLong((JsonNode n)->n.path("p95Ms").asLong()).reversed());var slow=o.putArray("slowLabels");labels.stream().limit(10).forEach(slow::add);
            o.put("classification","evidence_only").put("nextStep","Correlate failing time windows and sampler labels with backend traces, resource saturation, dependencies and business assertions; JTL alone cannot prove cause.");return o;
        },file,exclude);
        add(reg,"calculate_workload","Closed workload sizing using entire measured iteration execution, additional think/post delay or minimum-cycle pacing. No load is executed.",a->{
            double exec=num(a,"iteration_seconds",.001,86400),think=num(a,"think_seconds",0,86400),pace=num(a,"pacing_seconds",0,86400);
            String pacing=str(a,"pacing_mode");double cycle=switch(pacing){case "minimum_cycle"->Math.max(exec+think,pace);case "post_delay"->exec+think+pace;default->throw new IllegalArgumentException("pacing_mode must be minimum_cycle or post_delay");};
            double goal=num(a,"target_per_second",.000001,1e7);int per=integer(a,"transactions_per_iteration",1,10000);int duration=integer(a,"duration_seconds",1,604800);
            double users=goal*cycle/per;if(users>1e7)throw new IllegalArgumentException("Estimated users exceed safe modelling bound");
            int threads=(int)Math.ceil(users);var o=JSON.createObjectNode();o.put("cycleSeconds",cycle).put("estimatedUsers",threads).put("estimatedRate",threads*per/cycle).put("targetVolume",goal*duration).put("estimatedSteadyVolume",threads*per/cycle*duration).put("assumption","Closed steady-state estimate; input execution excludes added think/delay. Ramp, variance, stalls and generator capacity require pilot measurement.");return o;
        },p("iteration_seconds",ParamType.NUMBER,true,"Measured whole iteration excluding additional delays"),p("think_seconds",ParamType.NUMBER,true,"Extra think time per iteration"),p("pacing_seconds",ParamType.NUMBER,true,"Pacing duration"),p("pacing_mode",ParamType.STRING,true,"minimum_cycle or post_delay"),p("target_per_second",ParamType.NUMBER,true,"Target transaction rate"),p("transactions_per_iteration",ParamType.INTEGER,true,"Number of counted transactions per iteration"),p("duration_seconds",ParamType.INTEGER,true,"Steady-state seconds"));
        add(reg,"generate_html_dashboard","Generate the original Apache JMeter HTML report from a local completed CSV JTL, into a new workspace directory. No load execution.",a->{
            Path input=path(a,"jtl_file",".jtl",true);readJtl(input,Set.of());Path output=path(a,"output_dir","",false);
            Path jmeter=Path.of(JMeterUtils.getJMeterHome()).resolve("bin/ApacheJMeter.jar");
            Path java=Path.of(System.getProperty("java.home"),"bin","java");
            if(!Files.isRegularFile(jmeter)||!Files.isExecutable(java))throw new IllegalArgumentException("Native JMeter launcher unavailable");
            Files.createDirectory(output);
            Path log=output.getParent().resolve(output.getFileName()+".report.log");if(Files.exists(log,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Report log path exists");
            Files.createFile(log);
            Process proc=new ProcessBuilder(java.toString(),"-Djava.awt.headless=true","-jar",jmeter.toString(),"-g",input.toString(),"-o",output.toString(),"-j",log.toString()).directory(output.getParent().toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try{if(!proc.waitFor(90,TimeUnit.SECONDS)){proc.destroyForcibly();throw new IllegalArgumentException("Report generation timed out; inspect the new output directory");}
                if(proc.exitValue()!=0||!Files.isRegularFile(output.resolve("index.html"))||!Files.isRegularFile(output.resolve("statistics.json")))throw new IllegalArgumentException("Native report generation failed; inspect local report log");
            }finally{if(proc.isAlive())proc.destroyForcibly();}
            return JSON.createObjectNode().put("status","generated").put("report",workspace().relativize(output.resolve("index.html")).toString()).put("statistics",workspace().relativize(output.resolve("statistics.json")).toString());
        },file,p("output_dir",ParamType.STRING,true,"New directory relative to configured workspace"));
        add(reg,"validate_distributed_manifest","Check explicit local controller/worker manifest compatibility and thread allocation. Does not contact hosts or verify RMI/TLS health.",a->{
            JsonNode m=jsonFile(a,"manifest_file",".json");String fp=m.path("pluginInventorySha256").asText();if(!fp.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Missing inventory digest");
            int expected=integer(a,"expected_total_threads",1,1000000);var workers=m.path("workers");if(!workers.isArray()||workers.isEmpty()||workers.size()>100)throw new IllegalArgumentException("Expected 1..100 worker entries");
            long total=0;Set<String> ids=new HashSet<>();var errors=JSON.createArrayNode();
            for(JsonNode w:workers){String id=w.path("workerId").asText();int n=w.path("threads").asInt(-1);if(id.isBlank()||!ids.add(id)||n<=0||n>1000000)errors.add("Invalid or duplicate worker ID or thread allocation");else total+=n;
                if(!"5.6.3".equals(w.path("jmeterVersion").asText())||w.path("javaFeature").asInt()!=21||!fp.equals(w.path("pluginInventorySha256").asText()))errors.add("Worker manifest version or plugin hash differs");
                if(!w.path("dataSha256").asText().matches("[0-9a-f]{64}"))errors.add("Worker data hash missing");
                if(w.has("expectedDataSha256")&&(!w.path("expectedDataSha256").asText().matches("[0-9a-f]{64}")||!w.path("expectedDataSha256").asText().equals(w.path("dataSha256").asText())))errors.add("Worker data hash differs from approved shard");
                if(m.has("runtimeInventorySha256")&&(!m.path("runtimeInventorySha256").asText().matches("[0-9a-f]{64}")||!m.path("runtimeInventorySha256").asText().equals(w.path("runtimeInventorySha256").asText())))errors.add("Worker full runtime inventory differs");
            }
            if(total!=expected)errors.add("Worker thread allocations do not equal approved total");
            var o=JSON.createObjectNode().put("manifestConsistent",errors.isEmpty()).put("plannedWorkers",workers.size()).put("plannedTotalThreads",total).put("networkVerified",false).put("note","Manifest only. Standard JMeter distributed mode runs full plan per worker; use explicit per-worker configuration, verify RMI TLS, plugins and data before any execution.");o.set("errors",errors);return o;
        },p("manifest_file",ParamType.STRING,true,"Scoped worker manifest JSON"),p("expected_total_threads",ParamType.INTEGER,true,"Approved aggregate threads"));
        add(reg,"analyze_dynatrace_evidence","Summarize supplied local JSON trace evidence (normalized rows: traceId, service, durationMs, error). No tenant requests or credentials.",a->{
            JsonNode rows=jsonFile(a,"trace_file",".json");if(!rows.isArray()||rows.isEmpty()||rows.size()>20000)throw new IllegalArgumentException("Expected 1..20000 normalized trace rows");
            var counts=new TreeMap<String,long[]>();Set<String> traces=new HashSet<>();for(JsonNode row:rows){String service=row.path("service").asText();String trace=row.path("traceId").asText();long duration=row.path("durationMs").asLong(-1);
                if(service.isBlank()||trace.isBlank()||duration<0||duration>86400000||!row.path("error").isBoolean())throw new IllegalArgumentException("Invalid normalized trace evidence row");
                if(service.length()>256||trace.length()>256)throw new IllegalArgumentException("Trace evidence value too long");traces.add(trace);var stat=counts.computeIfAbsent(service,k->new long[3]);stat[0]++;stat[1]+=duration;if(row.path("error").asBoolean())stat[2]++;
            }
            var o=JSON.createObjectNode().put("distinctTraceIds",traces.size()).put("classification","offline_evidence_only").put("warning","Span times can overlap. This is a service evidence summary, not causal proof or a live Dynatrace query.");var arr=o.putArray("services");counts.forEach((k,v)->arr.addObject().put("service",k).put("spans",v[0]).put("averageDurationMs",(double)v[1]/v[0]).put("errorSpans",v[2]));return o;
        },p("trace_file",ParamType.STRING,true,"Normalized local export JSON"));
        HarEngineeringTools.register(reg);
        TraceInvestigationTools.register(reg);
        ApiDefinitionTools.register(reg);
    }
}
