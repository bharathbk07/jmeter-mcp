package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Bounded exact-value producer/consumer comparisons, never return recorded values. */
final class HarCorrelation {
    private record Entry(String route,String origin,Map<String,String> produced,Map<String,String> consumed){}
    private static final Pattern TOKEN=Pattern.compile("[A-Za-z0-9._~+/=-]{6,512}");
    private static final Pattern FIELD=Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]{0,127}");
    private static final Pattern INPUT=Pattern.compile("(?is)<input\\b[^>]{0,500}>");
    private static final Pattern HIDDEN=Pattern.compile("(?i)\\btype=\"hidden\"");
    private static final Pattern HTML_FIELD=Pattern.compile("name=\"([A-Za-z_][A-Za-z0-9_]{0,63})\" value=\"([A-Za-z0-9._~+/=-]{6,512})\"");
    private HarCorrelation(){}
    static boolean token(String v){return v!=null&&TOKEN.matcher(v).matches();}
    static boolean field(String k){return k!=null&&FIELD.matcher(k).matches();}
    static boolean customHeader(String name){
        String n=name.toLowerCase(Locale.ROOT);
        return n.matches("x-[a-z0-9][a-z0-9-]{0,62}")&&!n.matches(".*(?:authorization|auth-|api-key|cookie|forwarded|real-ip|override|proxy|original|rewrite|host).*");
    }
    static String headerRegex(String header){
        if(!customHeader(header))throw new IllegalArgumentException("Unsupported correlated header");
        return "(?mi)^"+header+":[ \\t]*([A-Za-z0-9._~+/=-]{6,512})[ \\t]*\\r?$";
    }
    static String origin(URI uri){
        String scheme=uri.getScheme(),host=uri.getHost();
        if(host==null||uri.getUserInfo()!=null||!Set.of("http","https").contains(scheme))throw new IllegalArgumentException("Unsupported HAR URL");
        int port=uri.getPort()<0?("https".equals(scheme)?443:80):uri.getPort();
        return scheme+"://"+host.toLowerCase(Locale.ROOT)+":"+port;
    }
    private static void flatten(JsonNode n,String path,Map<String,String> out,int depth){
        if(depth>12||out.size()>=250)return;
        if(n.isObject())n.fields().forEachRemaining(e->{if(e.getKey().matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))flatten(e.getValue(),path+"/"+e.getKey(),out,depth+1);});
        else if(n.isArray())for(int i=0;i<Math.min(n.size(),100);i++)flatten(n.get(i),path+"/"+i,out,depth+1);
        else if(n.isTextual()&&token(n.asText()))out.put(path,n.asText());
    }
    private static Map<String,String> jsonValues(JsonNode text,String root){
        Map<String,String> result=new LinkedHashMap<>();String s=text.asText("");
        if(s.length()<=512000&&(s.stripLeading().startsWith("{")||s.stripLeading().startsWith("[")))try{flatten(JSON.readTree(s),root,result,0);}catch(com.fasterxml.jackson.core.JsonProcessingException ignored){}
        return result;
    }
    private static void unique(Map<String,String> out,Set<String> duplicates,String key,String value){
        if(duplicates.contains(key))return;
        if(out.containsKey(key)){out.remove(key);duplicates.add(key);return;}
        if(token(value))out.put(key,value);else duplicates.add(key);
    }
    private static void pairs(JsonNode array,String prefix,Map<String,String> out){
        Set<String> ambiguous=new HashSet<>();
        for(JsonNode n:array){String k=n.path("name").asText();if(field(k))unique(out,ambiguous,prefix+k,n.path("value").asText());}
    }
    private static void headers(JsonNode array,String prefix,Map<String,String> out){
        Set<String> ambiguous=new HashSet<>();
        for(JsonNode n:array){String k=n.path("name").asText().toLowerCase(Locale.ROOT);if(customHeader(k))unique(out,ambiguous,prefix+k,n.path("value").asText().strip());}
    }
    private static void cookies(JsonNode source,boolean response,Map<String,String> out){
        String prefix=response?"response.cookie/":"cookie/";JsonNode list=source.path("cookies");
        if(list.isArray()&&!list.isEmpty()){pairs(list,prefix,out);return;}
        Set<String> ambiguous=new HashSet<>();
        for(JsonNode h:source.path("headers")){
            if(!h.path("name").asText().equalsIgnoreCase(response?"Set-Cookie":"Cookie"))continue;
            String[] sections=h.path("value").asText().split(";");if(response&&sections.length>1)sections=Arrays.copyOf(sections,1);
            for(String pair:sections){int pos=pair.indexOf('=');if(pos<1)continue;String k=pair.substring(0,pos).strip(),v=pair.substring(pos+1).strip();if(field(k))unique(out,ambiguous,prefix+k,v);}
        }
    }
    private static void html(JsonNode content,Map<String,String> out){
        String html=content.path("text").asText();if(html.length()>512000)return;
        var inputs=INPUT.matcher(html);Set<String> duplicates=new HashSet<>();
        while(inputs.find()){
            String tag=inputs.group();if(!HIDDEN.matcher(tag).find())continue;
            var m=HTML_FIELD.matcher(tag);if(!m.find())continue;String name=m.group(1),left="name=\""+name+"\" value=\"";
            // Exact literal native boundary must occur only once in this entire response.
            if(html.indexOf(left)==html.lastIndexOf(left))unique(out,duplicates,"response.html/"+name,m.group(2));
        }
    }
    private static List<Entry> load(Map<String,Object>a,String file)throws Exception{
        var copy=new HashMap<>(a);copy.put("file",file);var entries=jsonFile(copy,"file",".har").path("log").path("entries");
        if(!entries.isArray()||entries.isEmpty()||entries.size()>300)throw new IllegalArgumentException("HAR requires 1..300 entries; narrow recorded journey");
        var result=new ArrayList<Entry>();
        for(JsonNode e:entries){
            var request=e.path("request");var response=e.path("response");URI u=URI.create(request.path("url").asText());String base=origin(u),method=request.path("method").asText();
            if(!method.matches("[A-Z]{3,10}"))throw new IllegalArgumentException("Unsupported method");
            var produced=new LinkedHashMap<String,String>();var consume=new LinkedHashMap<String,String>();
            JsonNode content=response.path("content");String mime=content.path("mimeType").asText().toLowerCase(Locale.ROOT);
            if(!content.has("encoding")){if(mime.contains("json"))produced.putAll(jsonValues(content.path("text"),"response.body"));else if(mime.contains("html"))html(content,produced);}
            headers(response.path("headers"),"response.header/",produced);cookies(response,true,produced);
            pairs(request.path("queryString"),"query/",consume);headers(request.path("headers"),"header/",consume);cookies(request,false,consume);
            var post=request.path("postData");String pm=post.path("mimeType").asText().toLowerCase(Locale.ROOT);
            if(pm.contains("json"))consume.putAll(jsonValues(post.path("text"),"request.body"));
            if(pm.contains("application/x-www-form-urlencoded"))pairs(post.path("params"),"form/",consume);
            result.add(new Entry(method+" "+base+(u.getRawPath().isEmpty()?"/":u.getRawPath()),base,produced,consume));
        }
        return result;
    }
    static ObjectNode analyze(Map<String,Object>a)throws Exception{
        Object raw=a.get("har_files");if(!(raw instanceof List<?> list)||list.size()<2||list.size()>3||list.stream().anyMatch(v->!(v instanceof String))||new HashSet<>(list).size()!=list.size())throw new IllegalArgumentException("Provide 2 or 3 distinct fresh-session HAR files");
        List<List<Entry>> runs=new ArrayList<>();for(Object f:list)runs.add(load(a,(String)f));var first=runs.get(0);
        for(var run:runs){if(run.size()!=first.size())throw new IllegalArgumentException("HAR flow lengths differ");for(int i=0;i<run.size();i++)if(!run.get(i).route.equals(first.get(i).route))throw new IllegalArgumentException("HAR route order differs; ambiguous alignment refused");}
        var o=JSON.createObjectNode().put("sessions",runs.size()).put("alignedRequests",first.size()).put("classification","differential_candidates_require_review_and_business_replay");var candidates=o.putArray("candidates");
        for(int i=0;i<first.size();i++)for(String source:new TreeSet<>(first.get(i).produced.keySet())){
            var values=new ArrayList<String>();boolean all=true;
            for(var run:runs){String v=run.get(i).produced.get(source);if(v==null){all=false;break;}values.add(v);}
            if(!all||new HashSet<>(values).size()!=values.size())continue;
            for(int j=i+1;j<first.size();j++){
                if(!first.get(j).origin.equals(first.get(i).origin))continue;
                for(String consumer:new TreeSet<>(first.get(j).consumed.keySet())){
                    boolean cookie=source.startsWith("response.cookie/");
                    if(cookie!=consumer.startsWith("cookie/"))continue;
                    if(cookie&&!source.substring("response.cookie/".length()).equals(consumer.substring("cookie/".length())))continue;
                    boolean match=true;for(int k=0;k<runs.size();k++)if(!values.get(k).equals(runs.get(k).get(j).consumed.get(consumer))){match=false;break;}
                    if(match){if(candidates.size()>=200)throw new IllegalArgumentException("Candidate limit exceeded; split journey");candidates.addObject().put("producerRequest",i+1).put("producerField",source).put("consumerRequest",j+1).put("consumerField",consumer).put("sessionMatches",runs.size()).put("mechanism",cookie?"native_cookie_manager":source.startsWith("response.header/")?"response_header_regex":source.startsWith("response.html/")?"html_boundary":"json_extractor");}
                }
            }
        }
        o.put("limitations","Exact same-origin ordered path alignment and distinct token-shaped strings. JSON strings, custom headers, unique HTML hidden-input literal boundaries, and same-name cookies only. Independent sessions and fresh business replay required; no numeric type changes or partial-value guesses.");
        return o;
    }
}
