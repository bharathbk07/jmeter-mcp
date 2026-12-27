package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.apache.jmeter.save.CSVSaveService;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Local explicit trace joins. Reports evidence, not predicted causes. */
final class TraceInvestigationTools {
    private record Link(String trace,String client,String label,long start,double duration,boolean success,String transaction,String code){}
    private record Span(String trace,String id,String parent,String service,long start,double duration,boolean error){}
    private record Input(List<Link> links,int missing,String state){}
    private record SpanInput(Map<String,List<Span>> rows,boolean possiblyIncomplete){}
    private record Window(double start,double end){}
    private record Cohort(String label,String service){}
    private static final int MAX_LINKS=5000,MAX_SPANS=20000;
    private TraceInvestigationTools(){}
    static void register(ToolRegistry r){
        add(r,"investigate_trace_linked_results","Join managed trace-link metadata or explicit trace-ID JTL to normalized backend span export using exact trace IDs and request time windows; compare same-label impacted/healthy evidence, dependency overlap, optional correlated log/resource observations. No tenant calls, raw log content or causal proof.",TraceInvestigationTools::investigate,
            p("trace_links_file",ParamType.STRING,false,"Scoped managed trace-links.json; choose this or jtl_file"),
            p("jtl_file",ParamType.STRING,false,"Scoped CSV JTL with unique trace_id column"),
            p("trace_id_column",ParamType.STRING,false,"Explicit JTL trace column; defaults to trace_id"),
            p("timestamp_convention",ParamType.STRING,false,"JTL epoch milliseconds: start (default) or end"),
            p("span_file",ParamType.STRING,true,"Scoped normalized span JSON array or object with spans array"),
            p("slow_ms",ParamType.NUMBER,true,"Slow HTTP threshold; failures always included"),
            p("clock_tolerance_ms",ParamType.INTEGER,false,"0..5000 ms clock tolerance (default 250)"),
            p("resource_file",ParamType.STRING,false,"Optional normalized service metric breach windows"),
            p("log_file",ParamType.STRING,false,"Optional normalized exact trace/service/error log timestamps"));
    }
    private static void require(boolean value,String message){if(!value)throw new IllegalArgumentException(message);}
    static String traceId(String s){require(s.matches("[0-9a-fA-F]{32}")&&!s.matches("0{32}"),"Trace IDs must be nonzero 32-hex values");return s.toLowerCase(Locale.ROOT);}
    static String spanId(String s){require(s.matches("[0-9a-fA-F]{16}")&&!s.matches("0{16}"),"Span IDs must be nonzero 16-hex values");return s.toLowerCase(Locale.ROOT);}
    static String literal(JsonNode n,String key,int length){var v=n.path(key);require(v.isTextual()&&!v.asText().isBlank()&&v.asText().length()<=length,"Invalid "+key);return v.asText();}
    static long start(JsonNode n,String k){var v=n.path(k);require(v.isIntegralNumber()&&v.canConvertToLong()&&v.asLong()>=0&&v.asLong()<4_102_444_800_000L,"Invalid epoch milliseconds: "+k);return v.asLong();}
    static double duration(JsonNode n,String k){var v=n.path(k);require(v.isNumber()&&Double.isFinite(v.asDouble())&&v.asDouble()>=0&&v.asDouble()<=86_400_000,"Invalid milliseconds: "+k);return v.asDouble();}
    static String optional(JsonNode n,String k,int max){var v=n.path(k);if(v.isNull()||v.isMissingNode()||v.asText().isBlank())return "";return literal(n,k,max);}
    private static Input input(Map<String,Object>a)throws Exception{
        require(a.containsKey("trace_links_file")!=a.containsKey("jtl_file"),"Select exactly one trace-link JSON or trace-ID JTL");
        List<Link> links=new ArrayList<>();int missing=0;String state="external_jtl";
        if(a.containsKey("trace_links_file")){
            var doc=jsonFile(a,"trace_links_file",".json");require("jmeter-mcp-trace-links-v1".equals(doc.path("schema").asText()),"Expected managed trace link schema");
            var rows=doc.path("links");require(rows.isArray()&&rows.size()<=MAX_LINKS,"Invalid trace link rows");
            int observed=doc.path("observedHttpCount").asInt(-1);require(observed>=rows.size()&&observed<=MAX_LINKS,"Invalid observed trace coverage");missing=observed-rows.size();state=literal(doc,"runState",32);
            for(var row:rows){require(row.path("success").isBoolean(),"Invalid native success value");
                String trace=traceId(literal(row,"traceId",32)),client=spanId(literal(row,"clientSpanId",16));
                links.add(new Link(trace,client,literal(row,"label",128),start(row,"startMs"),duration(row,"durationMs"),row.path("success").asBoolean(),optional(row,"transactionLabel",128),optional(row,"responseCode",32)));
            }
        }else{
            Path file=path(a,"jtl_file",".jtl",true);String traceCol=a.containsKey("trace_id_column")?str(a,"trace_id_column"):"trace_id", convention=a.containsKey("timestamp_convention")?str(a,"timestamp_convention"):"start";
            require(Set.of("start","end").contains(convention),"Timestamp convention must be start or end");
            try(var reader=Files.newBufferedReader(file,StandardCharsets.UTF_8)){
                var header=CSVSaveService.csvReadFile(reader,',');require(header!=null,"Missing JTL header");var h=Arrays.asList(header);require(new HashSet<>(h).size()==h.size(),"Duplicate JTL column");
                int id=h.indexOf(traceCol),label=h.indexOf("label"),ts=h.indexOf("timeStamp"),elapsed=h.indexOf("elapsed"),ok=h.indexOf("success"),code=h.indexOf("responseCode"),count=h.indexOf("SampleCount");
                require(id>=0&&label>=0&&ts>=0&&elapsed>=0&&ok>=0&&code>=0,"JTL must contain trace ID, label, timestamp, elapsed, success, responseCode");
                while(true){
                    var row=CSVSaveService.csvReadFile(reader,',');if(row==null||row.length==0)break;
                    require(row.length==header.length&&links.size()+missing<MAX_LINKS,"Malformed or excessive JTL rows");if(count>=0)require(row[count].equals("1"),"Aggregated JTL rows unsupported");
                    if(row[id].isBlank()){missing++;continue;}
                    long ms=Long.parseLong(row[elapsed]),at=Long.parseLong(row[ts]);if(convention.equals("end"))at-=ms;
                    require(ms>=0&&ms<=86400000&&at>=0&&at<4102444800000L&&!row[label].isBlank()&&row[label].length()<=128&&Set.of("true","false").contains(row[ok].toLowerCase(Locale.ROOT)),"Invalid JTL row");
                    links.add(new Link(traceId(row[id]),"",row[label],at,ms,Boolean.parseBoolean(row[ok]),"",row[code].matches("[0-9]{3}")?row[code]:"non_http"));
                }
            }
        }
        Set<String> ids=new HashSet<>();for(Link l:links)require(ids.add(l.trace),"Trace ID appears in multiple sample rows; select a unique HTTP trace population");
        require(!links.isEmpty(),"No exact trace-linked sample rows");return new Input(links,missing,state);
    }
    private static SpanInput spans(Map<String,Object>a)throws Exception{
        var doc=jsonFile(a,"span_file",".json");var rows=doc.isArray()?doc:doc.path("spans");require(rows.isArray()&&rows.size()<=MAX_SPANS,"Expected up to 20,000 normalized spans");
        Map<String,List<Span>> byTrace=new HashMap<>();Set<String> keys=new HashSet<>();
        for(var row:rows){
            String trace=traceId(literal(row,"traceId",32)),id=spanId(literal(row,"spanId",16)),parent=optional(row,"parentSpanId",16);if(!parent.isEmpty())parent=spanId(parent);
            require(keys.add(trace+"/"+id)&&!id.equals(parent)&&row.path("error").isBoolean(),"Duplicate, self-parent or invalid span");
            byTrace.computeIfAbsent(trace,x->new ArrayList<>()).add(new Span(trace,id,parent,literal(row,"service",128),start(row,"startMs"),duration(row,"durationMs"),row.path("error").asBoolean()));
        }
        return new SpanInput(byTrace,!doc.isArray()&&doc.path("possiblyIncomplete").asBoolean());
    }
    private static double union(List<Window> spans){
        if(spans.isEmpty())return 0;spans.sort(Comparator.comparingDouble(Window::start));double start=spans.get(0).start,end=spans.get(0).end,total=0;
        for(int i=1;i<spans.size();i++){Window n=spans.get(i);if(n.start<=end)end=Math.max(end,n.end);else{total+=end-start;start=n.start;end=n.end;}}return total+end-start;
    }
    private static boolean contained(Link l,Span s,int skew){return s.start>=l.start-(long)skew&&s.start+s.duration<=l.start+l.duration+skew;}
    private static boolean overlap(double a,double b,double c,double d){return a<=d&&c<=b;}
    private static final class ServiceEvidence{
        double maxDuration,maxExclusive;boolean error;int spanCount,logErrors,breaches;
    }
    private static final class Aggregate{
        int impacted,healthy,impactErrors,healthyErrors,completeImpact,logErrorTraces,resourceTraces;
        double impactMax;final List<Double> impactExclusive=new ArrayList<>(),healthyExclusive=new ArrayList<>();
        void add(ServiceEvidence e,boolean bad,boolean complete){
            if(bad){impacted++;if(e.error)impactErrors++;if(complete)completeImpact++;if(e.logErrors>0)logErrorTraces++;if(e.breaches>0)resourceTraces++;impactMax=Math.max(impactMax,e.maxDuration);impactExclusive.add(e.maxExclusive);}
            else{healthy++;if(e.error)healthyErrors++;healthyExclusive.add(e.maxExclusive);}
        }
    }
    private static Double median(List<Double> v){if(v.isEmpty())return null;var s=v.stream().sorted().toList();int n=s.size();return n%2==1?s.get(n/2):(s.get(n/2-1)+s.get(n/2))/2;}
    private static List<JsonNode> supporting(Map<String,Object>a,String key)throws Exception{
        if(!a.containsKey(key))return List.of();var n=jsonFile(a,key,".json");require(n.isArray()&&n.size()<=MAX_SPANS,"Supporting evidence must be bounded normalized array");List<JsonNode> rows=new ArrayList<>();n.forEach(rows::add);return rows;
    }
    private static ObjectNode investigate(Map<String,Object>a)throws Exception{
        Input input=input(a);SpanInput spanInput=spans(a);Map<String,List<Span>> all=spanInput.rows;double slow=num(a,"slow_ms",1,86400000);int skew=a.containsKey("clock_tolerance_ms")?integer(a,"clock_tolerance_ms",0,5000):250;
        var logs=supporting(a,"log_file");var resources=supporting(a,"resource_file");
        Map<String,List<JsonNode>> logsByTrace=new HashMap<>(),resourcesByService=new HashMap<>();
        for(var row:logs){String id=traceId(literal(row,"traceId",32));literal(row,"service",128);start(row,"timeMs");String level=literal(row,"severity",16);require(Set.of("ERROR","WARN","INFO","DEBUG","TRACE","FATAL").contains(level),"Invalid severity");logsByTrace.computeIfAbsent(id,k->new ArrayList<>()).add(row);}
        for(var row:resources){String service=literal(row,"service",128);literal(row,"metric",128);long start=start(row,"startMs"),end=start(row,"endMs");require(end>=start,"Invalid resource observation window");require(row.path("breached").isBoolean(),"Resource observation must supply an explicit breached Boolean");resourcesByService.computeIfAbsent(service,k->new ArrayList<>()).add(row);}
        // Bound pathological cross product even when many rows share a service.
        require((long)input.links.size()*resources.size()<=5_000_000,"Resource evidence too broad; narrow time window or sample population");
        Map<Cohort,Aggregate> groups=new HashMap<>();Set<String> linkedIds=new HashSet<>();input.links.forEach(l->linkedIds.add(l.trace));
        var out=JSON.createObjectNode().put("classification","trace_linked_evidence_not_causal_proof").put("inputState",input.state).put("slowThresholdMs",slow).put("clockToleranceMs",skew).put("linkedSamples",input.links.size()).put("unlinkedSamples",input.missing);
        var ids=out.putArray("impactedTraceIds");var missingIds=out.putArray("missingImpactedTraceIds");var examples=out.putArray("impactedExamples");
        int impacted=0,healthy=0,impactedMatched=0,healthyMatched=0,outside=0,partialGraphs=0,verifiedRoots=0,http200Failures=0;long suggestedStart=Long.MAX_VALUE,suggestedEnd=0;
        for(Link l:input.links){
            boolean bad=!l.success||l.duration>=slow;if(bad){impacted++;if(!l.success&&l.code.equals("200"))http200Failures++;if(ids.size()<20){ids.add(l.trace);suggestedStart=Math.min(suggestedStart,Math.max(0,l.start-skew));suggestedEnd=Math.max(suggestedEnd,l.start+(long)Math.ceil(l.duration)+skew);}}else healthy++;
            List<Span> candidates=all.getOrDefault(l.trace,List.of());var filtered=candidates.stream().filter(s->contained(l,s,skew)).toList();outside+=candidates.size()-filtered.size();
            if(filtered.isEmpty()){if(bad&&missingIds.size()<20)missingIds.add(l.trace);continue;}
            if(bad)impactedMatched++;else healthyMatched++;
            Map<String,Span> byId=new HashMap<>();filtered.forEach(s->byId.put(s.id,s));
            List<Span> roots=new ArrayList<>();Map<String,List<Span>> children=new HashMap<>();
            for(Span s:filtered){if(s.parent.isEmpty()||!byId.containsKey(s.parent))roots.add(s);else children.computeIfAbsent(s.parent,k->new ArrayList<>()).add(s);}
            // Walk from all roots; a cycle or disconnected parent graph is invalid evidence.
            Set<String> walked=new HashSet<>();Deque<Span> stack=new ArrayDeque<>(roots);while(!stack.isEmpty()){Span s=stack.pop();if(!walked.add(s.id))throw new IllegalArgumentException("Cyclic span graph");stack.addAll(children.getOrDefault(s.id,List.of()));}
            require(walked.size()==filtered.size(),"Cyclic span graph");
            boolean rootVerified=!l.client.isEmpty()&&roots.size()==1&&roots.get(0).parent.equals(l.client);
            boolean complete=!spanInput.possiblyIncomplete&&roots.size()==1&&(l.client.isEmpty()?roots.get(0).parent.isEmpty():rootVerified)&&outsideFor(candidates,filtered)==0;
            if(rootVerified)verifiedRoots++;if(!complete)partialGraphs++;
            Map<String,ServiceEvidence> services=new HashMap<>();
            for(Span s:filtered){
                List<Window> intervals=new ArrayList<>();for(Span c:children.getOrDefault(s.id,List.of())){double st=Math.max(s.start,c.start),en=Math.min(s.start+s.duration,c.start+c.duration);if(en>st)intervals.add(new Window(st,en));}
                double exclusive=Math.max(0,s.duration-union(intervals));var ev=services.computeIfAbsent(s.service,x->new ServiceEvidence());ev.spanCount++;ev.maxDuration=Math.max(ev.maxDuration,s.duration);ev.maxExclusive=Math.max(ev.maxExclusive,exclusive);ev.error|=s.error;
            }
            for(var row:logsByTrace.getOrDefault(l.trace,List.of())){
                var ev=services.get(row.path("service").asText());long when=row.path("timeMs").asLong();if(ev!=null&&when>=l.start-skew&&when<=l.start+l.duration+skew&&Set.of("ERROR","FATAL").contains(row.path("severity").asText()))ev.logErrors++;
            }
            for(var e:services.entrySet()){
                for(var row:resourcesByService.getOrDefault(e.getKey(),List.of()))if(row.path("breached").asBoolean()&&overlap(l.start,l.start+l.duration,row.path("startMs").asLong(),row.path("endMs").asLong()))e.getValue().breaches++;
                groups.computeIfAbsent(new Cohort(l.label,e.getKey()),x->new Aggregate()).add(e.getValue(),bad,complete);
            }
            if(bad&&examples.size()<10){
                var row=examples.addObject().put("traceId",l.trace).put("label",l.label).put("durationMs",l.duration).put("success",l.success).put("responseCode",l.code).put("entryParentVerified",rootVerified).put("observedGraphComplete",complete).put("matchedSpans",filtered.size());
                if(!l.transaction.isEmpty())row.put("transactionLabel",l.transaction);
                var sn=row.putArray("services");services.entrySet().stream().sorted(Comparator.<Map.Entry<String,ServiceEvidence>>comparingDouble(x->x.getValue().maxExclusive).reversed()).limit(10).forEach(e->sn.addObject().put("service",e.getKey()).put("maxSpanMs",e.getValue().maxDuration).put("maxObservedExclusiveMs",e.getValue().maxExclusive).put("errorSpanObserved",e.getValue().error).put("correlatedErrorLogs",e.getValue().logErrors).put("coincidentResourceBreaches",e.getValue().breaches));
            }
        }
        var rank=out.putArray("serviceEvidence");groups.entrySet().stream().filter(e->e.getValue().impacted>0).sorted(Comparator.<Map.Entry<Cohort,Aggregate>>comparingInt(e->e.getValue().impactErrors).reversed().thenComparing(Comparator.<Map.Entry<Cohort,Aggregate>>comparingInt(e->e.getValue().impacted).reversed()).thenComparing(e->e.getKey().label).thenComparing(e->e.getKey().service)).limit(50).forEach(e->{
            Aggregate v=e.getValue();Double i=median(v.impactExclusive),h=median(v.healthyExclusive);
            var row=rank.addObject().put("label",e.getKey().label).put("service",e.getKey().service).put("impactedTraces",v.impacted).put("healthySameLabelTraces",v.healthy).put("impactedTracesWithErrorSpan",v.impactErrors).put("healthyTracesWithErrorSpan",v.healthyErrors).put("completeObservedImpactGraphs",v.completeImpact).put("maxImpactedSpanMs",v.impactMax).put("impactedTracesWithExactErrorLog",v.logErrorTraces).put("impactedTracesWithCoincidentResourceBreach",v.resourceTraces);
            row.put("medianImpactedObservedExclusiveMs",i);if(h!=null)row.put("medianHealthyObservedExclusiveMs",h).put("deltaObservedExclusiveMs",i-h);else row.putNull("medianHealthyObservedExclusiveMs").putNull("deltaObservedExclusiveMs");
        });
        if(!ids.isEmpty()&&suggestedEnd>suggestedStart&&suggestedEnd-suggestedStart<=3600000L){var suggested=out.putObject("suggestedDynatraceQuery");suggested.set("trace_ids",ids.deepCopy());suggested.put("start_time",java.time.Instant.ofEpochMilli(suggestedStart).toString()).put("end_time",java.time.Instant.ofEpochMilli(suggestedEnd).toString());}else if(!ids.isEmpty())out.put("queryNote","Narrow selected trace time range to one hour before tenant query");
        out.put("spanExportPossiblyIncomplete",spanInput.possiblyIncomplete);
        return out.put("impactedSamples",impacted).put("healthySamples",healthy).put("impactedMatched",impactedMatched).put("healthyMatched",healthyMatched).put("missingImpacted",impacted-impactedMatched).put("http200BusinessFailures",http200Failures).put("outOfWindowSpans",outside).put("partiallyObservedGraphs",partialGraphs).put("entryParentsVerified",verifiedRoots).put("unrelatedTraceCount",all.keySet().stream().filter(t->!linkedIds.contains(t)).count()).put("warning","Exact ID and request-window evidence only. Exclusive duration is span duration minus union of observed direct-child intervals, not CPU time or critical path; missing spans can overestimate it. Coincident resource breaches and exact trace error logs support investigation, not causality. Compare matched workloads and confirm instrumentation coverage.");
    }
    private static int outsideFor(List<Span> a,List<Span>b){return a.size()-b.size();}
}
