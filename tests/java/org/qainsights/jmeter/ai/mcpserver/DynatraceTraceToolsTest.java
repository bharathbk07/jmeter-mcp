package org.qainsights.jmeter.ai.mcpserver;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.JSON;
public final class DynatraceTraceToolsTest {
    static final String ID="86b11c85e1bc1dc039252a95fd009d16";
    static void check(boolean pass){if(!pass)throw new AssertionError();}
    static Map<String,Object> args(String trace,String start,String end){return Map.of("trace_ids",List.of(trace),"start_time",start,"end_time",end);}
    static void refuse(Runnable r){try{r.run();throw new AssertionError("Expected rejection");}catch(IllegalArgumentException expected){}}
    public static void main(String[] ignored)throws Exception{
        var q=DynatraceTraceTools.query(args(ID,"2026-12-26T00:00:00Z","2026-12-26T00:15:00Z"));
        check(q.body().path("query").asText().contains("toUid(\""+ID+"\")"));
        check(q.body().path("query").asText().contains("1000000.0"));
        check(q.body().path("defaultScanLimitGbytes").asInt()==1&&q.body().path("maxResultRecords").asInt()==1000);
        refuse(()->DynatraceTraceTools.query(args(ID+"\" | fetch logs","2026-12-26T00:00:00Z","2026-12-26T00:15:00Z")));
        refuse(()->DynatraceTraceTools.query(args(ID,"2026-12-26T00:00:00Z","2026-12-26T02:00:00Z")));
        refuse(()->DynatraceTraceTools.tenant("x.apps.dynatrace.com.evil.org"));
        refuse(()->DynatraceTraceTools.tenant("https://x.apps.dynatrace.com"));
        check(DynatraceTraceTools.tenant("demo.apps.dynatrace.com").toString().equals("https://demo.apps.dynatrace.com"));
        var records=JSON.createArrayNode();
        records.addObject().put("traceId",ID).put("service","api").put("durationMs",400).put("error",false);
        records.addObject().put("traceId",ID).put("service","db").put("durationMs",150).put("error",true);
        var completed=JSON.createObjectNode().put("state","SUCCEEDED");completed.putObject("result").set("records",records);
        int[] calls={0};
        var evidence=DynatraceTraceTools.execute(q,(method,path,body)->{
            if(calls[0]++==0){check(method.equals("POST")&&path.endsWith("query:execute")&&body.equals(q.body()));return JSON.createObjectNode().put("state","RUNNING").put("requestToken","mock+/=");
            }check(method.equals("GET")&&path.contains("request-token=mock%2B%2F%3D")&&body==null);return completed;
        });
        check(calls[0]==2&&evidence.path("spans").asInt()==2&&evidence.path("foundTraceCount").asInt()==1);
        check(evidence.path("services").get(1).path("errorSpans").asInt()==1&&!evidence.toString().contains("mock+/="));
        var unexpected=records.addObject().put("traceId","a".repeat(32)).put("service","other").put("durationMs",1).put("error",false);
        refuse(()->DynatraceTraceTools.summarize(q,completed.path("result")));
        records.remove(records.size()-1);
        completed.path("result").deepCopy();
        int[] busy={0};
        try{DynatraceTraceTools.execute(q,(method,path,body)->{busy[0]++;return JSON.createObjectNode().put("state","RUNNING").put("requestToken","mock");});throw new AssertionError("Expected poll limit");}
        catch(IllegalArgumentException expected){check(busy[0]==6);}
        System.out.println("Dynatrace adapter contract: bounded DQL, injection/host/timeframe guards, execute/poll token URL encoding, scoped results, error summary and poll limit passed with mock transport; no tenant contacted.");
    }
}
