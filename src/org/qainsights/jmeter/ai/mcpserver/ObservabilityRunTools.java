package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import org.qainsights.jmeter.ai.agent.tool.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Offline cross-source evidence for an explicit test run, exact trace IDs and time window. */
final class ObservabilityRunTools {
    private record Key(String source,String service){}
    private static final class Counts{long spans,spanErrors,logs,logErrors,totalMs;Set<String> ids=new HashSet<>();}
    static void register(ToolRegistry r){
        add(r,"analyze_observability_run","Join normalized local Dynatrace spans and Splunk-style log metadata using exact reviewed run ID, trace IDs and absolute time window. No tenant query or log content returned.",ObservabilityRunTools::analyze,
            p("run_id",ParamType.STRING,true,"Exact test run ID supplied in normalized rows"),p("trace_ids",ParamType.STRING_ARRAY,true,"1..100 reviewed exact W3C 32-hex trace IDs"),p("start_time",ParamType.STRING,true,"ISO instant"),p("end_time",ParamType.STRING,true,"ISO instant within 24 hours"),p("span_file",ParamType.STRING,true,"Scoped normalized JSON span array"),p("log_file",ParamType.STRING,true,"Scoped normalized JSON log metadata array"));
    }
    private static void require(boolean ok,String s){if(!ok)throw new IllegalArgumentException(s);}
    private static Instant instant(String s){try{return Instant.parse(s);}catch(Exception e){throw new IllegalArgumentException("Invalid ISO time");}}
    private static String service(JsonNode n){String s=n.path("service").asText();return s.matches("[A-Za-z0-9_. -]{1,100}")?s:"redacted_service";}
    private static JsonNode analyze(Map<String,Object>a)throws Exception{
        String run=str(a,"run_id");require(run.matches("[A-Za-z0-9_-]{1,128}"),"Expected explicit run ID");
        Instant start=instant(str(a,"start_time")),end=instant(str(a,"end_time"));require(start.isBefore(end)&&Duration.between(start,end).compareTo(Duration.ofHours(24))<=0,"Use a positive time range <=24 hours");
        Object raw=a.get("trace_ids");require(raw instanceof List<?> list&&!list.isEmpty()&&list.size()<=100,"Specify up to 100 trace IDs");Set<String> wanted=new HashSet<>();for(Object x:(List<?>)raw)require(x instanceof String s&&s.matches("[0-9a-fA-F]{32}")&&!s.equals("0".repeat(32))&&wanted.add(s.toLowerCase(Locale.ROOT)),"Invalid or duplicate trace ID");
        JsonNode spans=jsonFile(a,"span_file",".json"),logs=jsonFile(a,"log_file",".json");require(spans.isArray()&&logs.isArray()&&spans.size()+logs.size()<=20000,"Expected <=20,000 normalized rows");
        Map<Key,Counts> byService=new LinkedHashMap<>();Set<String> spanIds=new HashSet<>(),logIds=new HashSet<>();int ignored=0,invalid=0;
        for(boolean span:List.of(true,false))for(JsonNode row:span?spans:logs){
            if(!row.isObject()){invalid++;continue;}
            String trace=row.path("traceId").asText().toLowerCase(Locale.ROOT);if(!run.equals(row.path("runId").asText())||!wanted.contains(trace)){ignored++;continue;}
            Instant ts;try{ts=Instant.parse(row.path("timestamp").asText());}catch(Exception e){invalid++;continue;}if(ts.isBefore(start)||!ts.isBefore(end)){ignored++;continue;}
            if(span&&(!row.path("durationMs").isIntegralNumber()||row.path("durationMs").asLong()<0||row.path("durationMs").asLong()>86400000||!row.path("error").isBoolean())){invalid++;continue;}
            String level=row.path("level").asText("").toUpperCase(Locale.ROOT);if(!span&&!Set.of("TRACE","DEBUG","INFO","WARN","ERROR","FATAL").contains(level)){invalid++;continue;}
            Key key=new Key(span?"span":"log",service(row));require(byService.size()<500||byService.containsKey(key),"Service cardinality exceeds limit");
            Counts c=byService.computeIfAbsent(key,x->new Counts());c.ids.add(trace);
            if(span){c.spans++;c.totalMs+=row.path("durationMs").asLong();if(row.path("error").asBoolean())c.spanErrors++;spanIds.add(trace);}
            else{c.logs++;if(Set.of("ERROR","FATAL").contains(level))c.logErrors++;logIds.add(trace);}
        }
        Set<String> matched=new HashSet<>(spanIds);matched.retainAll(logIds);
        var result=JSON.createObjectNode().put("classification","offline_exact_run_trace_time_join").put("requestedTraceCount",wanted.size()).put("spanTraceCount",spanIds.size()).put("logTraceCount",logIds.size()).put("matchedTraceCount",matched.size()).put("ignoredOutOfScopeRows",ignored).put("invalidRows",invalid).put("networkAccess",false).put("note","Normalized local evidence only; matching trace IDs and time window establish association, not root cause. No live Splunk or Dynatrace tenant queried.");
        var rows=result.putArray("services");byService.forEach((k,c)->{var x=rows.addObject().put("sourceKind",k.source).put("service",k.service).put("traces",c.ids.size()).put("spans",c.spans).put("spanErrors",c.spanErrors).put("logRecords",c.logs).put("errorLogs",c.logErrors);if(c.spans>0)x.put("averageSpanDurationMs",(double)c.totalMs/c.spans);else x.putNull("averageSpanDurationMs");});
        return result;
    }
}
