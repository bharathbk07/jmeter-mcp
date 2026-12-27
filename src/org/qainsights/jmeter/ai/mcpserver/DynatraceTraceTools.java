package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.time.*;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Narrow Grail span query adapter. Never accepts arbitrary DQL, tenant URLs or credentials from MCP. */
final class DynatraceTraceTools {
    static final String ROOT="/platform/storage/query/v1/query:";
    static final int LIMIT=1000,MAX_BYTES=1024*1024;
    record Query(Set<String> ids,Instant start,Instant end,ObjectNode body) {}
    @FunctionalInterface interface Transport { JsonNode request(String method,String endpoint,ObjectNode body)throws Exception; }
    private DynatraceTraceTools(){}
    static void register(ToolRegistry registry){
        var ids=p("trace_ids",ParamType.STRING_ARRAY,true,"1-20 exact 32-hex trace IDs from authorized tests");
        var start=p("start_time",ParamType.STRING,true,"ISO-8601 UTC start, at most 1 hour before end");
        var end=p("end_time",ParamType.STRING,true,"ISO-8601 UTC end");
        add(registry,"preview_dynatrace_trace_query","Preview bounded read-only Grail DQL and requested time window; does not contact a tenant.",a->{
            var q=query(a);return q.body.deepCopy().put("networkAccess",false).put("note","Execution requires explicit approval and operator-configured tenant/token.");
        },ids,start,end);
        add(registry,"query_dynatrace_trace_evidence","With explicit approval, query only the supplied trace IDs and timeframe in the operator-configured Dynatrace SaaS tenant. Returns aggregate service evidence, not raw spans or causal proof.",a->{
            Query q=query(a);String host=System.getProperty("jmeter.mcp.dynatrace.host","");
            URI tenant=tenant(host);String token=token();
            return execute(q,(method,endpoint,body)->http(tenant,token,method,endpoint,body));
        },ids,start,end);
    }
    static Query query(Map<String,Object> a){
        if(!(a.get("trace_ids") instanceof List<?> values)||values.isEmpty()||values.size()>20)throw new IllegalArgumentException("Provide 1..20 exact trace IDs");
        Set<String> ids=new LinkedHashSet<>();
        for(Object item:values){if(!(item instanceof String id)||!id.matches("[0-9a-fA-F]{32}")||id.matches("0{32}"))throw new IllegalArgumentException("Trace IDs must be nonzero 32-hex strings");ids.add(id.toLowerCase(Locale.ROOT));}
        Instant start,end;
        try{start=Instant.parse(str(a,"start_time"));end=Instant.parse(str(a,"end_time"));}catch(DateTimeException ex){throw new IllegalArgumentException("Use absolute ISO-8601 timestamps");}
        if(!end.isAfter(start)||Duration.between(start,end).compareTo(Duration.ofHours(1))>0||end.isAfter(Instant.now().plusSeconds(300)))throw new IllegalArgumentException("Select an elapsed timeframe of at most 1 hour");
        List<String> filters=ids.stream().map(x->"trace.id == toUid(\""+x+"\")").toList();
        String dql="fetch spans | filter "+String.join(" or ",filters)+" | fields traceId = toString(trace.id), service = coalesce(service.name, toString(dt.entity.service), \"unknown\"), durationMs = toDouble(toLong(duration))/1000000.0, error = coalesce(span.status_code == \"error\", false) or coalesce(request.is_failed, false) | limit "+LIMIT;
        var body=JSON.createObjectNode().put("query",dql).put("defaultTimeframeStart",start.toString()).put("defaultTimeframeEnd",end.toString()).put("defaultScanLimitGbytes",1).put("enforceQueryConsumptionLimit",true).put("enablePreview",false).put("maxResultRecords",LIMIT).put("maxResultBytes",MAX_BYTES/2).put("fetchTimeoutSeconds",10).put("requestTimeoutMilliseconds",1000).put("pollingPromiseSeconds",10);
        return new Query(ids,start,end,body);
    }
    static URI tenant(String host){
        if(!host.matches("[a-z0-9][a-z0-9-]{0,62}\\.apps\\.dynatrace\\.com"))throw new IllegalArgumentException("Operator must configure exact Dynatrace SaaS environment host");
        return URI.create("https://"+host);
    }
    static String token()throws IOException{
        String configured=System.getProperty("jmeter.mcp.dynatrace.token_file","");
        if(configured.isBlank())throw new IllegalArgumentException("Operator must configure an owner-only local Dynatrace token file");
        Path p=Path.of(configured);
        if(!p.isAbsolute()||Files.isSymbolicLink(p)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>8192)throw new IllegalArgumentException("Invalid token file");
        var perms=Files.getPosixFilePermissions(p,LinkOption.NOFOLLOW_LINKS);
        if(perms.stream().anyMatch(v->v.name().startsWith("GROUP_")||v.name().startsWith("OTHERS_"))||!perms.contains(PosixFilePermission.OWNER_READ))throw new IllegalArgumentException("Token file must be owner-only (0600 or 0400)");
        if(!Files.getOwner(p,LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(Path.of(System.getProperty("user.home")))))throw new IllegalArgumentException("Token file owner does not match local user");
        String token;
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){byte[] bytes=in.readNBytes(8193);if(bytes.length>8192)throw new IllegalArgumentException("Invalid token file");token=new String(bytes,StandardCharsets.UTF_8).strip();}
        if(token.length()<10||token.length()>8192||!token.matches("[A-Za-z0-9._~+/=-]+"))throw new IllegalArgumentException("Invalid local token format");
        return token;
    }
    static JsonNode http(URI tenant,String token,String method,String endpoint,ObjectNode body)throws Exception{
        var conn=(HttpURLConnection)tenant.resolve(endpoint).toURL().openConnection(Proxy.NO_PROXY);
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5000);conn.setReadTimeout(8000);
        conn.setRequestMethod(method);conn.setRequestProperty("Authorization","Bearer "+token);conn.setRequestProperty("Accept","application/json");
        try{
            if(body!=null){conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json");byte[] payload=JSON.writeValueAsBytes(body);conn.setFixedLengthStreamingMode(payload.length);try(var out=conn.getOutputStream()){out.write(payload);}}
            int status=conn.getResponseCode();
            if(status!=200&&status!=202)throw new IllegalArgumentException("Grail API returned HTTP "+status+"; no retry or raw response returned");
            try(var in=conn.getInputStream()){byte[] data=in.readNBytes(MAX_BYTES+1);if(data.length>MAX_BYTES)throw new IllegalArgumentException("Grail response exceeded local bound");return JSON.readTree(data);}
        }finally{conn.disconnect();}
    }
    static ObjectNode execute(Query q,Transport t)throws Exception{
        JsonNode state=t.request("POST",ROOT+"execute",q.body);
        String token=state.path("requestToken").asText();
        for(int i=0;i<5;i++){
            String s=state.path("state").asText();
            if("SUCCEEDED".equals(s))return summarize(q,state.path("result"));
            if(!Set.of("RUNNING","NOT_STARTED").contains(s))throw new IllegalArgumentException("Grail query did not succeed; no partial evidence returned");
            if(token.isBlank()||token.length()>8192)throw new IllegalArgumentException("Grail did not provide a bounded polling token");
            state=t.request("GET",ROOT+"poll?request-token="+URLEncoder.encode(token,StandardCharsets.UTF_8)+"&request-timeout-milliseconds=1000",null);
        }
        if("SUCCEEDED".equals(state.path("state").asText()))return summarize(q,state.path("result"));
        throw new IllegalArgumentException("Grail query did not finish within five polls; polling promise expires");
    }
    static ObjectNode summarize(Query q,JsonNode result){
        var records=result.path("records");if(!records.isArray()||records.size()>LIMIT)throw new IllegalArgumentException("Unexpected Grail result schema");
        Set<String> found=new HashSet<>();Map<String,double[]> groups=new TreeMap<>();
        for(var row:records){
            String trace=row.path("traceId").asText().toLowerCase(Locale.ROOT),service=row.path("service").asText();
            double duration=row.path("durationMs").asDouble(-1);
            if(!q.ids.contains(trace)||service.isBlank()||service.length()>256||!row.path("durationMs").isNumber()||!Double.isFinite(duration)||duration<0||duration>86400000||!row.path("error").isBoolean())throw new IllegalArgumentException("Unexpected trace or scalar fields in Grail response");
            found.add(trace);var g=groups.computeIfAbsent(service,k->new double[3]);g[0]++;g[1]+=duration;if(row.path("error").asBoolean())g[2]++;
        }
        var meta=result.path("metadata").path("grail");
        var out=JSON.createObjectNode().put("classification","trace_evidence_not_causal_proof").put("requestedTraceCount",q.ids.size()).put("foundTraceCount",found.size()).put("missingTraceCount",q.ids.size()-found.size()).put("spans",records.size()).put("possiblyIncomplete",records.size()>=LIMIT||found.size()!=q.ids.size()||meta.path("sampled").asBoolean()||meta.path("notifications").size()>0).put("warning","Span durations may overlap; missing spans, sampling or query limits can affect evidence.");
        var services=out.putArray("services");groups.forEach((k,v)->services.addObject().put("service",k).put("spanCount",(int)v[0]).put("averageDurationMs",v[1]/v[0]).put("errorSpans",(int)v[2]));
        return out;
    }
}
