package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.JSONPathAssertion;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.extractor.BoundaryExtractor;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.protocol.http.control.CookieManager;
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
    private static boolean sensitive(String key){return key.toLowerCase(Locale.ROOT).matches(".*(authorization|cookie|password|passwd|secret|token|session|api[-_]?key|credential).*");}
    private static String placeholder(String key){return "${HAR_"+key.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]","_")+"}";}
    private static ObjectNode differential(Map<String,Object> a)throws Exception{return HarCorrelation.analyze(a);}
    static void register(ToolRegistry reg){
        add(reg,"analyze_multi_session_correlation","Compare two or three clean-session HAR captures of the same ordered flow. Report exact same-origin changing JSON strings, response header, unique HTML boundary and cookie candidates propagated downstream, without raw values. Review and holdout business replay required.",a->{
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
            // Match imported requests to the original HAR sequence. Do not invent expected codes.
            JsonNode entries=JSON.readTree(text).path("log").path("entries");
            List<Integer> sourceIndices=new ArrayList<>();int cursor=0;
            for(var req:source.requests()){
                boolean found=false;
                for(;cursor<entries.size();cursor++){
                    JsonNode item=entries.get(cursor).path("request");URI u=URI.create(item.path("url").asText());
                    if(req.method().equals(item.path("method").asText())&&req.host().equalsIgnoreCase(u.getHost())&&req.protocol().equals(u.getScheme())&&req.path().equals(u.getRawPath())&&(req.port()>0?req.port():"https".equals(req.protocol())?443:80)==(u.getPort()>0?u.getPort():"https".equals(u.getScheme())?443:80)){
                        sourceIndices.add(++cursor);found=true;break;
                    }
                }
                if(!found)throw new IllegalArgumentException("Could not safely map imported sampler to recorded HTTP response");
            }
            Map<Integer,List<JsonNode>> producers=new HashMap<>();Map<Integer,Map<String,String>> replacements=new HashMap<>();
            Map<String,String> refs=new LinkedHashMap<>();Set<String> claimedConsumers=new HashSet<>();int corrCount=0,cookieEdges=0,skippedCandidates=0;
            if(a.containsKey("har_files")){
                Object fileList=a.get("har_files");if(!(fileList instanceof List<?> fl)||fl.isEmpty()||!fl.get(0).equals(a.get("har_file")))throw new IllegalArgumentException("First differential HAR must be conversion HAR");
                var diff=differential(a);
                for(JsonNode c:diff.path("candidates")){
                    int producer=c.path("producerRequest").asInt(),consumer=c.path("consumerRequest").asInt();
                    if(!sourceIndices.contains(producer)||!sourceIndices.contains(consumer)){skippedCandidates++;continue;}
                    String field=c.path("producerField").asText(),target=c.path("consumerField").asText(),mechanism=c.path("mechanism").asText();
                    if((target.startsWith("form/")||target.startsWith("request.body/"))&&!bodies){skippedCandidates++;continue;}
                    if(!claimedConsumers.add(consumer+"|"+target))throw new IllegalArgumentException("Multiple differential producers for a consumer; review manually");
                    if(mechanism.equals("native_cookie_manager")){cookieEdges++;corrCount++;continue;}
                    String sourceKey=producer+"|"+field;
                    String ref=refs.get(sourceKey);
                    if(ref==null){
                        ref=String.format("corr_%03d",refs.size()+1);refs.put(sourceKey,ref);
                        ObjectNode item=JSON.createObjectNode().put("var",ref).put("field",field).put("mechanism",mechanism);
                        producers.computeIfAbsent(producer,k->new ArrayList<>()).add(item);
                    }
                    replacements.computeIfAbsent(consumer,k->new HashMap<>()).put(target,"${"+ref+"}");corrCount++;
                }
            }
            if(cookieEdges>0){
                CookieManager cookies=new CookieManager();cookies.setName("Fresh session cookies (native)");mark(cookies,"org.apache.jmeter.protocol.http.gui.CookiePanel");
                cookies.setClearEachIteration(true);groupTree.add(cookies);
            }
            Map<Integer,HashTree> transactionTrees=transactions(a,sourceIndices,groupTree);
            var identityTrees=Collections.newSetFromMap(new IdentityHashMap<HashTree,Boolean>());identityTrees.addAll(transactionTrees.values());int transactionCount=identityTrees.size();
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
                var replacement=new HashMap<>(replacements.getOrDefault(originalIndex,Map.of()));
                safeLiteral(req.path());safeLiteral(req.host());
                for(var q:req.query()){
                    safeLiteral(q.name());safeLiteral(q.value());
                    String ref=replacement.remove("query/"+q.name());
                    sampler.addArgument(q.name(),ref!=null?ref:sensitive(q.name())?placeholder(q.name()):q.value());
                }
                if(bodies){
                    if(!req.query().isEmpty()&&(!req.form().isEmpty()||(req.body()!=null&&!req.body().isBlank())))throw new IllegalArgumentException("Mixed query and body requires manual import review");
                    for(var q:req.form()){
                        safeLiteral(q.name());safeLiteral(q.value());String ref=replacement.remove("form/"+q.name());sampler.addArgument(q.name(),ref!=null?ref:sensitive(q.name())?placeholder(q.name()):q.value());
                    }
                    if(req.body()!=null&&!req.body().isBlank()&&req.form().isEmpty()){
                        try{
                            JsonNode body=JSON.readTree(req.body());safeJson(body);redact(body);
                            for(String key:new TreeSet<>(replacement.keySet()))if(key.startsWith("request.body/")){
                                replaceJson(body,key.substring("request.body".length()),replacement.remove(key));
                            }
                            sampler.addNonEncodedArgument("",JSON.writeValueAsString(body),"");sampler.setPostBodyRaw(true);
                        }catch(com.fasterxml.jackson.core.JsonProcessingException ex){omitted++;}
                    }
                }else if(!req.form().isEmpty()||(req.body()!=null&&!req.body().isBlank()))omitted++;
                HashTree sub=transactionTrees.get(originalIndex).add(sampler);
                HeaderManager headers=new HeaderManager();headers.setName("Reviewed content and correlated application headers");mark(headers,"org.apache.jmeter.protocol.http.gui.HeaderPanel");
                for(var h:req.headers())if(Set.of("content-type","accept").contains(h.name().toLowerCase(Locale.ROOT))){safeLiteral(h.value());headers.add(new Header(h.name(),h.value()));}
                for(String key:new TreeSet<>(replacement.keySet()))if(key.startsWith("header/")){
                    String header=key.substring("header/".length());if(!HarCorrelation.customHeader(header))throw new IllegalArgumentException("Unsupported correlated header");
                    headers.add(new Header(header,replacement.remove(key)));
                }
                if(!replacement.isEmpty())throw new IllegalArgumentException("Differential consumer absent in imported sampler; review form/body/header locations");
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
                    String ref=c.path("var").asText(),field=c.path("field").asText(),mechanism=c.path("mechanism").asText();
                    if(mechanism.equals("json_extractor")){
                        JSONPostProcessor extractor=new JSONPostProcessor();extractor.setName("Correlate "+ref);mark(extractor,"org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui");extractor.setScopeParent();
                        extractor.setRefNames(ref);extractor.setJsonPathExpressions(toJsonPath(field));extractor.setMatchNumbers("1");extractor.setDefaultValues("MCP_CORRELATION_NOT_FOUND");sub.add(extractor);
                    }else if(mechanism.equals("html_boundary")){
                        BoundaryExtractor extractor=new BoundaryExtractor();extractor.setName("Correlate "+ref);mark(extractor,"org.apache.jmeter.extractor.gui.BoundaryExtractorGui");extractor.setScopeParent();
                        extractor.setRefName(ref);extractor.setMatchNumber(1);extractor.setUseField("false");extractor.setLeftBoundary("name=\""+field.substring("response.html/".length())+"\" value=\"");extractor.setRightBoundary("\"");extractor.setDefaultValue("MCP_CORRELATION_NOT_FOUND");sub.add(extractor);
                    }else if(mechanism.equals("response_header_regex")){
                        RegexExtractor extractor=new RegexExtractor();extractor.setName("Correlate "+ref);mark(extractor,"org.apache.jmeter.extractor.gui.RegexExtractorGui");extractor.setScopeParent();
                        String header=field.substring("response.header/".length());extractor.setUseField(RegexExtractor.USE_HDRS);extractor.setRefName(ref);extractor.setRegex(HarCorrelation.headerRegex(header));extractor.setTemplate("$1$");extractor.setMatchNumber(1);extractor.setDefaultValue("MCP_CORRELATION_NOT_FOUND");sub.add(extractor);
                    }else throw new IllegalArgumentException("Unsupported correlation extraction mechanism");
                }
            }
            try(var out=Files.newOutputStream(output,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){SaveService.saveTree(tree,out);}
            return JSON.createObjectNode().put("status","draft_created").put("requests",n).put("upstreamSkipped",source.skipped()).put("payloadsOmitted",omitted).put("parentTransaction",true).put("transactionCount",transactionCount).put("correlationsApplied",corrCount).put("extractorCount",refs.size()).put("cookieCorrelations",cookieEdges).put("skippedCandidates",skippedCandidates).put("businessAssertions",business.size()).put("output",workspace().relativize(output).toString()).put("reviewRequired",true).put("warning","No automatic playback. Review targets, credentials, data, dynamic values, transaction boundaries and business assertions.");
        },p("har_file",ParamType.STRING,true,"Scoped HAR input"),p("output_jmx",ParamType.STRING,true,"New JMX draft output"),p("include_payloads",ParamType.BOOLEAN,false,"Opt in to redacted JSON and form payload import; non-JSON raw bodies omitted"),p("transaction_name",ParamType.STRING,false,"Business transaction name; default TXN_01_Recorded_Journey"),p("transaction_ranges",ParamType.OBJECT_ARRAY,false,"Named ranges: name, start_request, end_request inclusive original HAR indexes; cover imported requests in order"),p("har_files",ParamType.STRING_ARRAY,false,"Optional 2 or 3 fresh-session HARs, conversion HAR first; generate exact native correlation drafts"),p("business_assertions",ParamType.OBJECT_ARRAY,false,"Explicit business assertion objects: request_index, json_path, expected string"));
    }
    private static Map<Integer,HashTree> transactions(Map<String,Object> a,List<Integer> indexes,HashTree group){
        Map<Integer,HashTree> result=new LinkedHashMap<>();Set<String> names=new HashSet<>();
        if(a.get("transaction_ranges") instanceof List<?> ranges){
            if(a.containsKey("transaction_name")||ranges.isEmpty()||ranges.size()>50)throw new IllegalArgumentException("Specify either transaction_name or 1..50 named ranges");
            int cursor=0;
            for(Object item:ranges){
                if(!(item instanceof Map<?,?> m)||!(m.get("name") instanceof String name)||!(m.get("start_request") instanceof Number start)||!(m.get("end_request") instanceof Number end))throw new IllegalArgumentException("Expected name/start_request/end_request for each range");
                if(cursor>=indexes.size()||start.doubleValue()!=start.intValue()||end.doubleValue()!=end.intValue()||indexes.get(cursor)!=start.intValue()||end.intValue()<start.intValue()||!indexes.contains(end.intValue()))throw new IllegalArgumentException("Transaction ranges must exactly cover imported requests in order without overlap or gaps");
                HashTree tree=addTxn(group,name,names);
                while(cursor<indexes.size()&&indexes.get(cursor)<=end.intValue())result.put(indexes.get(cursor++),tree);
            }
            if(cursor!=indexes.size())throw new IllegalArgumentException("Transaction ranges do not cover every imported request");
        }else{
            HashTree tree=addTxn(group,a.containsKey("transaction_name")?str(a,"transaction_name"):"TXN_01_Recorded_Journey",names);
            for(int index:indexes)result.put(index,tree);
        }
        return result;
    }
    private static HashTree addTxn(HashTree group,String name,Set<String> names){
        safeLiteral(name);if(name.isBlank()||name.length()>128||name.chars().anyMatch(c->c<32)||!names.add(name)||name.matches("[0-9]{3} [A-Z]{3,10}"))throw new IllegalArgumentException("Unique literal business transaction names required");
        TransactionController txn=new TransactionController();txn.setName(name);mark(txn,"org.apache.jmeter.control.gui.TransactionControllerGui");txn.setGenerateParentSample(true);txn.setIncludeTimers(false);return group.add(txn);
    }
    private static void safeLiteral(String s){if(s!=null&&s.contains("${"))throw new IllegalArgumentException("Literal captured JMeter expressions are refused");}
    private static void safeJson(JsonNode n){if(n.isTextual())safeLiteral(n.asText());else if(n.isObject())n.fields().forEachRemaining(e->{safeLiteral(e.getKey());safeJson(e.getValue());});else if(n.isArray())for(JsonNode x:n)safeJson(x);}
    private static void replaceJson(JsonNode body,String pointer,String value){
        int split=pointer.lastIndexOf('/');if(split<0)throw new IllegalArgumentException("Invalid JSON consumer path");
        String leaf=pointer.substring(split+1);JsonNode parent=body.at(pointer.substring(0,split));
        if(parent instanceof ObjectNode obj&&obj.path(leaf).isTextual())obj.put(leaf,value);
        else if(parent instanceof com.fasterxml.jackson.databind.node.ArrayNode arr&&leaf.matches("[0-9]{1,3}")&&arr.path(Integer.parseInt(leaf)).isTextual())arr.set(Integer.parseInt(leaf),JSON.getNodeFactory().textNode(value));
        else throw new IllegalArgumentException("Missing or unsupported JSON string consumer after redaction");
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
