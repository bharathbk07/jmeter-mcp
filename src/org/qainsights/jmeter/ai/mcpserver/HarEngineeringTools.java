package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.JSONPathAssertion;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.save.SaveService;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Reviewable HAR-based differential correlation and JMX conversion; never transmits captures or runs them. */
final class HarEngineeringTools {
    private record Entry(String route,Map<String,String> produced,Map<String,String> consumed){}
    private static boolean sensitive(String key){return key.toLowerCase(Locale.ROOT).matches(".*(authorization|cookie|password|passwd|secret|token|session|api[-_]?key|credential).*");}
    private static String placeholder(String key){return "${HAR_"+key.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]","_")+"}";}
    private static String field(String s){return s.length()>128?"long_field":s;}
    private static void flatten(JsonNode node,String path,Map<String,String> out,int depth){
        if(depth>16||out.size()>250)return;
        if(node.isObject())node.fields().forEachRemaining(e->flatten(e.getValue(),path+"/"+field(e.getKey().replace("~","~0").replace("/","~1")),out,depth+1));
        else if(node.isArray())for(int i=0;i<Math.min(node.size(),100);i++)flatten(node.get(i),path+"/"+i,out,depth+1);
        else if(node.isValueNode()&&!node.isNull()){String v=node.asText();if(v.length()>=6&&v.length()<=512)out.put(path,v);}
    }
    private static Map<String,String> captureJson(JsonNode text,String root)throws Exception{
        Map<String,String> values=new HashMap<>();String v=text.asText("");if(!v.isBlank()&&v.length()<=512_000&&(v.stripLeading().startsWith("{")||v.stripLeading().startsWith("["))){try{flatten(JSON.readTree(v),root,values,0);}catch(com.fasterxml.jackson.core.JsonProcessingException ignored){}}
        return values;
    }
    private static List<Entry> load(Map<String,Object> args,String file)throws Exception {
        var copy=new HashMap<>(args);copy.put("file",file);JsonNode document=jsonFile(copy,"file",".har");var entries=document.path("log").path("entries");
        if(!entries.isArray()||entries.isEmpty()||entries.size()>300)throw new IllegalArgumentException("HAR requires 1..300 entries; narrow the recorded journey");
        List<Entry> result=new ArrayList<>();
        for(JsonNode e:entries){
            JsonNode request=e.path("request"),response=e.path("response");URI uri=URI.create(request.path("url").asText());String method=request.path("method").asText();
            if(uri.getHost()==null||uri.getUserInfo()!=null||!Set.of("http","https").contains(uri.getScheme())||!method.matches("[A-Z]{3,10}"))throw new IllegalArgumentException("Unsupported HAR request scheme or method");
            String route=method+" "+uri.getScheme()+"://"+uri.getHost()+":"+uri.getPort()+uri.getRawPath();
            var produced=new HashMap<String,String>();var content=response.path("content");
            if(!content.has("encoding")&&content.path("mimeType").asText().toLowerCase(Locale.ROOT).contains("json"))produced.putAll(captureJson(content.path("text"),"response.body"));
            var consume=new HashMap<String,String>();for(JsonNode q:request.path("queryString"))if(q.path("name").isTextual()&&q.path("value").isTextual())consume.put("query/"+field(q.path("name").asText()),q.path("value").asText());
            JsonNode post=request.path("postData");consume.putAll(captureJson(post.path("text"),"request.body"));for(JsonNode q:post.path("params"))if(q.path("name").isTextual()&&q.path("value").isTextual())consume.put("form/"+field(q.path("name").asText()),q.path("value").asText());
            result.add(new Entry(route,produced,consume));
        }
        return result;
    }
    private static ObjectNode differential(Map<String,Object> a)throws Exception {
            Object raw=a.get("har_files");if(!(raw instanceof List<?> list)||list.size()<2||list.size()>3||list.stream().anyMatch(v->!(v instanceof String)))throw new IllegalArgumentException("Provide 2 or 3 distinct scoped HAR files");
            if(new HashSet<>(list).size()!=list.size())throw new IllegalArgumentException("Each HAR must be a distinct session file");
            List<List<Entry>> runs=new ArrayList<>();for(Object f:list)runs.add(load(a,(String)f));
            var first=runs.get(0);for(var run:runs){if(run.size()!=first.size())throw new IllegalArgumentException("HAR flow lengths differ; isolate the same flow before comparison");for(int i=0;i<run.size();i++)if(!run.get(i).route.equals(first.get(i).route))throw new IllegalArgumentException("HAR route order differs; ambiguous alignment refused");}
            var o=JSON.createObjectNode().put("sessions",runs.size()).put("alignedRequests",first.size()).put("classification","differential_candidates_require_review_and_business_replay");var candidates=o.putArray("candidates");
            for(int i=0;i<first.size();i++)for(String field:new TreeSet<>(first.get(i).produced.keySet())){
                List<String> values=new ArrayList<>();boolean valid=true;for(var run:runs){String v=run.get(i).produced.get(field);if(v==null){valid=false;break;}values.add(v);}
                if(!valid||new HashSet<>(values).size()!=values.size())continue;
                for(int j=i+1;j<first.size();j++)for(String consumer:new TreeSet<>(first.get(j).consumed.keySet())){
                    boolean matched=true;for(int k=0;k<runs.size();k++)if(!values.get(k).equals(runs.get(k).get(j).consumed.get(consumer))){matched=false;break;}
                    if(matched){if(candidates.size()>=200)throw new IllegalArgumentException("Candidate limit exceeded; split the journey");candidates.addObject().put("producerRequest",i+1).put("producerField",field).put("consumerRequest",j+1).put("consumerField",consumer).put("sessionMatches",runs.size());}
                }
            }
            o.put("limitations","Exact ordered path alignment; JSON scalar producer, query/form/JSON consumer; no cookie/header/path interpolation or automatic apply; independent session provenance must be supplied by operator.");return o;
    }
    static void register(ToolRegistry reg){
        add(reg,"analyze_multi_session_correlation","Compare two or three clean-session HAR captures of the same ordered flow. Report changing response JSON values propagated exactly downstream in every session, without raw values. Review and holdout business replay required.",a->{
            return differential(a);
        },p("har_files",ParamType.STRING_ARRAY,true,"Two or three independently captured, ordered HAR paths"));
        add(reg,"convert_har_to_jmx","Use the existing HAR importer and native JMeter SaveService to generate a new one-user JMX draft, without opening or running it. Credentials omitted; payload import opt-in.",a->{
            Path input=path(a,"har_file",".har",true);Path output=path(a,"output_jmx",".jmx",false);
            boolean bodies=Boolean.TRUE.equals(a.get("include_payloads"));
            String text=Files.readString(input);var source=ApiSourceParser.parse(input.getFileName().toString(),text).orElseThrow(()->new IllegalArgumentException("Unsupported HAR"));
            if(source.requests().isEmpty()||source.requests().size()>300)throw new IllegalArgumentException("HAR must have 1..300 supported requests");
            HashTree tree=new ListedHashTree();TestPlan plan=new TestPlan("Imported HAR — review before execution");mark(plan,"org.apache.jmeter.control.gui.TestPlanGui");HashTree children=tree.add(plan);
            ThreadGroup group=new ThreadGroup();group.setName("Recorded users (review)");mark(group,"org.apache.jmeter.threads.gui.ThreadGroupGui");group.setNumThreads(1);group.setRampUp(1);
            LoopController loop=new LoopController();loop.setLoops(1);loop.setContinueForever(false);mark(loop,"org.apache.jmeter.control.gui.LoopControlPanel");group.setSamplerController(loop);var groupTree=children.add(group);
            TransactionController transaction=new TransactionController();
            transaction.setName(a.containsKey("transaction_name")?str(a,"transaction_name"):"TXN_01_Recorded_Journey");
            mark(transaction,"org.apache.jmeter.control.gui.TransactionControllerGui");
            transaction.setGenerateParentSample(true);transaction.setIncludeTimers(false);
            var samplers=groupTree.add(transaction);
            // Match imported requests to the original HAR sequence. Do not invent expected codes.
            JsonNode entries=JSON.readTree(text).path("log").path("entries");
            List<Integer> sourceIndices=new ArrayList<>();int cursor=0;
            for(var req:source.requests()){
                boolean found=false;
                for(;cursor<entries.size();cursor++){
                    JsonNode item=entries.get(cursor).path("request");URI u=URI.create(item.path("url").asText());
                    if(req.method().equals(item.path("method").asText())&&req.host().equalsIgnoreCase(u.getHost())&&req.protocol().equals(u.getScheme())&&req.path().equals(u.getRawPath())){
                        sourceIndices.add(++cursor);found=true;break;
                    }
                }
                if(!found)throw new IllegalArgumentException("Could not safely map imported sampler to recorded HTTP response");
            }
            Map<Integer,List<JsonNode>> producers=new HashMap<>();Map<Integer,Map<String,String>> queryReplacements=new HashMap<>();int corrCount=0;
            if(a.containsKey("har_files")){
                Object fileList=a.get("har_files");if(!(fileList instanceof List<?> fl)||fl.isEmpty()||!fl.get(0).equals(a.get("har_file")))throw new IllegalArgumentException("First differential HAR must be the conversion HAR");
                var diff=differential(a);
                for(JsonNode c:diff.path("candidates")){
                    int producer=c.path("producerRequest").asInt(),consumer=c.path("consumerRequest").asInt();
                    if(!sourceIndices.contains(producer)||!sourceIndices.contains(consumer))continue;
                    String field=c.path("producerField").asText(),target=c.path("consumerField").asText();
                    if(!target.startsWith("query/")||!field.matches("response\\.body(?:/[A-Za-z_][A-Za-z0-9_]*|/[0-9]+)+"))continue;
                    String key=target.substring(6);
                    var map=queryReplacements.computeIfAbsent(consumer,k->new HashMap<>());
                    if(map.containsKey(key))throw new IllegalArgumentException("Multiple differential producers for a consumer; review manually");
                    String ref=String.format("corr_%03d",++corrCount);
                    map.put(key,"${"+ref+"}");
                    ObjectNode item=JSON.createObjectNode().put("var",ref).put("path",toJsonPath(field));
                    producers.computeIfAbsent(producer,k->new ArrayList<>()).add(item);
                }
            }
            Map<Integer,List<?>> business=new HashMap<>();
            if(a.get("business_assertions") instanceof List<?> assertions){
                for(Object x:assertions){
                    if(!(x instanceof Map<?,?> m)||!(m.get("request_index") instanceof Number i)||!sourceIndices.contains(i.intValue())||!(m.get("json_path") instanceof String jp)||!jp.matches("\\$(?:\\.[A-Za-z_][A-Za-z0-9_]*|\\[[0-9]+\\]){1,12}")||!(m.get("expected") instanceof String expected)||expected.length()>256)throw new IllegalArgumentException("Invalid business assertion: request_index, simple json_path and expected string required");
                    if(business.putIfAbsent(i.intValue(),List.of(jp,expected))!=null)throw new IllegalArgumentException("Duplicate business assertion for a request");
                }
            }
            int n=0,omitted=0;
            for(var req:source.requests()){
                if(!Set.of("http","https").contains(req.protocol())||req.host()==null||req.host().isBlank()||req.host().contains("${"))throw new IllegalArgumentException("Unsupported URL or unresolved host");
                if(!Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS").contains(req.method()))throw new IllegalArgumentException("Unsupported request method");
                HTTPSamplerProxy sampler=new HTTPSamplerProxy();sampler.setName(String.format("%03d %s",++n,req.method()));mark(sampler,"org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui");
                sampler.setProtocol(req.protocol());sampler.setDomain(req.host());sampler.setPort(req.port()>0?req.port():0);sampler.setMethod(req.method());sampler.setPath(req.path());sampler.setFollowRedirects(false);sampler.setUseKeepAlive(true);sampler.setConnectTimeout("3000");sampler.setResponseTimeout("3000");
                int originalIndex=sourceIndices.get(n-1);
                var replacements=queryReplacements.getOrDefault(originalIndex,Map.of());
                for(var q:req.query())sampler.addArgument(q.name(),replacements.getOrDefault(q.name(),sensitive(q.name())?placeholder(q.name()):q.value()));
                if(!replacements.keySet().stream().allMatch(k->req.query().stream().anyMatch(q->q.name().equals(k))))throw new IllegalArgumentException("Differential consumer absent in imported sampler");
                if(bodies){
                    for(var q:req.form())sampler.addArgument(q.name(),sensitive(q.name())?placeholder(q.name()):q.value());
                    if(req.body()!=null&&!req.body().isBlank()&&req.form().isEmpty()){
                        // Raw payloads may contain embedded secrets; parse JSON and redact known sensitive keys.
                        try{JsonNode body=JSON.readTree(req.body());redact(body);sampler.addNonEncodedArgument("",JSON.writeValueAsString(body),"");sampler.setPostBodyRaw(true);}catch(com.fasterxml.jackson.core.JsonProcessingException ex){omitted++;}
                    }
                }else if(!req.form().isEmpty()||(req.body()!=null&&!req.body().isBlank()))omitted++;
                HashTree sub=samplers.add(sampler);HeaderManager headers=new HeaderManager();headers.setName("Reviewed non-secret content headers");mark(headers,"org.apache.jmeter.protocol.http.gui.HeaderPanel");
                for(var h:req.headers())if(Set.of("content-type","accept").contains(h.name().toLowerCase(Locale.ROOT)))headers.add(new Header(h.name(),h.value()));
                if(headers.size()>0)sub.add(headers);
                int status=entries.get(originalIndex-1).path("response").path("status").asInt(-1);
                if(status<100||status>599)throw new IllegalArgumentException("Recorded response status unavailable");
                ResponseAssertion assertion=new ResponseAssertion();assertion.setName("Assert recorded HTTP "+status);mark(assertion,"org.apache.jmeter.assertions.gui.AssertionGui");
                assertion.setScopeParent();assertion.setTestFieldResponseCode();assertion.setToEqualsType();assertion.addTestString(Integer.toString(status));sub.add(assertion);
                if(business.containsKey(originalIndex)){
                    var data=business.get(originalIndex);JSONPathAssertion check=new JSONPathAssertion();
                    check.setName("Assert business response");mark(check,"org.apache.jmeter.assertions.gui.JSONPathAssertionGui");check.setJsonPath((String)data.get(0));check.setExpectedValue((String)data.get(1));check.setJsonValidationBool(true);check.setIsRegex(false);sub.add(check);
                }
                for(JsonNode c:producers.getOrDefault(originalIndex,List.of())){
                    JSONPostProcessor extractor=new JSONPostProcessor();extractor.setName("Correlate "+c.path("var").asText());mark(extractor,"org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui");extractor.setScopeParent();
                    extractor.setRefNames(c.path("var").asText());extractor.setJsonPathExpressions(c.path("path").asText());extractor.setMatchNumbers("1");extractor.setDefaultValues("MCP_CORRELATION_NOT_FOUND");sub.add(extractor);
                }
            }
            try(var out=Files.newOutputStream(output,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){SaveService.saveTree(tree,out);}
            return JSON.createObjectNode().put("status","draft_created").put("requests",n).put("upstreamSkipped",source.skipped()).put("payloadsOmitted",omitted).put("parentTransaction",true).put("correlationsApplied",corrCount).put("businessAssertions",business.size()).put("output",workspace().relativize(output).toString()).put("reviewRequired",true).put("warning","No automatic playback. Review targets, credentials, data, dynamic values, transaction boundaries and business assertions.");
        },p("har_file",ParamType.STRING,true,"Scoped HAR input"),p("output_jmx",ParamType.STRING,true,"New JMX draft output"),p("include_payloads",ParamType.BOOLEAN,false,"Opt in to redacted JSON and form payload import; non-JSON raw bodies omitted"),p("transaction_name",ParamType.STRING,false,"Business transaction name; default TXN_01_Recorded_Journey"),p("har_files",ParamType.STRING_ARRAY,false,"Optional 2 or 3 fresh-session HARs including conversion HAR first; generate exact JSON→query correlation drafts"),p("business_assertions",ParamType.OBJECT_ARRAY,false,"Explicit business assertion objects: request_index, json_path, expected string"));
    }
    private static String toJsonPath(String field){
        StringBuilder out=new StringBuilder("$");for(String segment:field.substring("response.body/".length()).split("/"))if(segment.matches("[0-9]+"))out.append("[").append(segment).append("]");else out.append(".").append(segment);return out.toString();
    }
    private static void mark(TestElement e,String gui){e.setProperty(TestElement.TEST_CLASS,e.getClass().getName());e.setProperty(TestElement.GUI_CLASS,gui);e.setEnabled(true);}
    private static void redact(JsonNode node){
        if(node instanceof ObjectNode o){var names=new ArrayList<String>();o.fieldNames().forEachRemaining(names::add);for(String name:names)if(sensitive(name))o.put(name,placeholder(name));else redact(o.get(name));}
        else if(node.isArray())for(var value:node)redact(value);
    }
}
