package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.JSONPathAssertion;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.http.control.*;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.save.SaveService;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser;
import java.io.*;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.regex.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** API definition authoring: upstream OpenAPI parser + bounded Postman JSON, explicit review only. */
final class ApiDefinitionTools {
    private static final Pattern VARIABLE=Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]{0,63})\\}");
    private static final Pattern POSTMAN=Pattern.compile("\\{\\{([A-Za-z_][A-Za-z0-9_]{0,63})\\}\\}");
    private static final Set<String> METHODS=Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS");
    private record Pair(String key,String value){}
    private record Operation(String name,String id,String method,String path,List<Pair> query,List<Pair> form,List<Pair> headers,String body,String bodyMode,List<Integer> statusCodes,int omittedHeaders){}
    private record Source(String type,String digest,List<Operation> requests,int skipped,int scripts,int authItems){}
    private static void require(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    static void register(ToolRegistry r){
        var file=p("source_file",ParamType.STRING,true,"Scoped local OpenAPI JSON/YAML or Postman v2.1 JSON definition");
        var kind=p("source_kind",ParamType.STRING,true,"openapi or postman");
        add(r,"preview_api_definition","Read bounded local API definition metadata and exact source digest, without fetching URLs, script execution, variable values, request bodies or auth credentials.",a->preview(read(a)),file,kind);
        add(r,"convert_api_definition_to_jmx","Generate native JMeter draft from an explicitly ordered reviewed API operation selection. Named parent transactions, explicit status/business assertions, JSON extractors, simple parameter bindings; no playback, source credential import or Postman script execution.",ApiDefinitionTools::convert,file,kind,
            p("source_sha256",ParamType.STRING,true,"Exact reviewed source digest"),p("target_origin",ParamType.STRING,true,"Explicit reviewed HTTP(S) origin; overrides source hosts, keeps reviewed paths"),
            p("steps",ParamType.OBJECT_ARRAY,true,"Ordered steps: request_index, transaction_name, expected_status; optional path_values, bindings, extractors, business_assertions"),
            p("include_payloads",ParamType.BOOLEAN,false,"Explicit opt-in to supported JSON and form payload import"),p("output_jmx",ParamType.STRING,true,"New scoped native JMX draft"));
    }
    private static Source read(Map<String,Object>a)throws Exception{
        Path f=path(a,"source_file","",true);String kind=str(a,"source_kind");
        require(Set.of("openapi","postman").contains(kind),"source_kind must be openapi or postman");
        String name=f.getFileName().toString().toLowerCase(Locale.ROOT);require(name.endsWith(".json")||kind.equals("openapi")&&(name.endsWith(".yaml")||name.endsWith(".yml")),"Unsupported API file extension");
        byte[] bytes;try(var in=Files.newInputStream(f,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(2*1024*1024+1);}
        require(bytes.length>0&&bytes.length<=2*1024*1024,"API definitions must be 1 byte..2 MiB");
        String content=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        String digest=ManagedPlanPolicy.hash(bytes);
        if(kind.equals("postman"))return postman(JSON.readTree(content),digest);
        var source=ApiSourceParser.parse(name,content).orElseThrow(()->new IllegalArgumentException("Unsupported OpenAPI definition"));
        require(source.kind().name().equals("OPENAPI"),"Expected upstream OpenAPI model");
        Map<String,List<Integer>> declared=new HashMap<>();
        if(name.endsWith(".json")){
            var doc=JSON.readTree(content);doc.path("paths").fields().forEachRemaining(e->e.getValue().fields().forEachRemaining(op->{String id=op.getValue().path("operationId").asText();if(!id.isBlank()&&METHODS.contains(op.getKey().toUpperCase(Locale.ROOT)))declared.put(id,statuses(op.getValue().path("responses").fieldNames()));}));
        }
        var requests=new ArrayList<Operation>();
        for(var op:source.requests()){
            var query=op.query().stream().map(x->new Pair(x.name(),x.value())).toList();var form=op.form().stream().map(x->new Pair(x.name(),x.value())).toList();var headers=op.headers().stream().map(x->new Pair(x.name(),x.value())).toList();
            String body=op.body()==null?"":op.body();String mode=!form.isEmpty()?"form":body.isBlank()?"none":headers.stream().anyMatch(h->h.key.equalsIgnoreCase("content-type")&&h.value.toLowerCase(Locale.ROOT).contains("json"))?"json":"unsupported";
            requests.add(new Operation(op.name(),op.id(),op.method(),op.path(),query,form,headers,body,mode,declared.getOrDefault(op.id(),List.of()),(int)headers.stream().filter(h->!contentHeader(h.key)).count()));
        }
        require(!requests.isEmpty()&&requests.size()<=300,"API definition requires 1..300 supported operations");
        return new Source(kind,digest,requests,source.skipped(),0,source.auth().size());
    }
    private static List<Integer> statuses(Iterator<String> iterator){
        Set<Integer> out=new TreeSet<>();iterator.forEachRemaining(x->{if(x.matches("[1-5][0-9]{2}"))out.add(Integer.parseInt(x));});return List.copyOf(out);
    }
    private static boolean contentHeader(String name){return Set.of("content-type","accept").contains(name.toLowerCase(Locale.ROOT));}
    private static Source postman(JsonNode doc,String digest){
        require(doc.path("info").path("schema").asText().contains("/v2.1.0/")&&doc.path("item").isArray(),"Expected Postman Collection v2.1 JSON");
        List<Operation> requests=new ArrayList<>();int[] counts={0,doc.path("event").size(),doc.hasNonNull("auth")?1:0};
        postmanItems(doc.path("item"),requests,counts,0);
        require(!requests.isEmpty()&&requests.size()<=300,"Postman collection requires 1..300 HTTP requests");return new Source("postman",digest,requests,counts[0],counts[1],counts[2]);
    }
    private static void postmanItems(JsonNode nodes,List<Operation> requests,int[] counts,int depth){
        require(nodes.isArray()&&depth<=12,"Unsupported Postman folder nesting");
        for(var item:nodes){
            require(requests.size()+counts[0]<300,"API definition exceeds 300 operations");
            counts[1]+=item.path("event").size();if(item.hasNonNull("auth"))counts[2]++;
            if(item.path("item").isArray()){postmanItems(item.path("item"),requests,counts,depth+1);continue;}
            var request=item.path("request");
            if(!request.isObject()){counts[0]++;continue;}
            if(request.hasNonNull("auth"))counts[2]++;
            String method=request.path("method").asText().toUpperCase(Locale.ROOT);if(!METHODS.contains(method)){counts[0]++;continue;}
            var url=request.path("url");String raw=url.isTextual()?url.asText():url.path("raw").asText();String path;List<Pair> query;
            int q=raw.indexOf('?');String route=q>=0?raw.substring(0,q):raw;
            if(route.startsWith("{{")){int end=route.indexOf("}}");require(end>2,"Invalid Postman origin template");String root=route.substring(2,end);require(root.matches("[A-Za-z_][A-Za-z0-9_]*"),"Unsupported Postman origin template");path=route.substring(end+2);}
            else if(route.matches("(?i)^https?://.*")){int scheme=route.indexOf("://")+3,slash=route.indexOf('/',scheme);String authority=slash<0?route.substring(scheme):route.substring(scheme,slash);require(!authority.isBlank()&&!authority.contains("@")&&!authority.contains("#")&&!authority.contains("\\")&&!authority.chars().anyMatch(c->c<32),"Invalid source URL authority");path=slash<0?"/":route.substring(slash);}
            else if(route.startsWith("/"))path=route;
            else if(url.path("path").isArray()){var segments=new ArrayList<String>();for(var segment:url.path("path")){require(segment.isTextual(),"Unsupported Postman path segment");segments.add(segment.asText());}path="/"+String.join("/",segments);}
            else throw new IllegalArgumentException("Unsupported Postman URL; supply literal HTTP path or base URL variable");
            if(path.isBlank())path="/";require(!path.contains("#"),"URL fragments are unsupported");
            path=postmanTemplate(path);path=Pattern.compile("/:(?=[A-Za-z_])([A-Za-z_][A-Za-z0-9_]*)(?=/|$)").matcher(path).replaceAll(m->Matcher.quoteReplacement("/${"+m.group(1)+"}"));
            if(url.path("query").isArray())query=pairs(url.path("query"));
            else query=q<0?List.of():rawQuery(raw.substring(q+1));
            List<Pair> headers=pairs(request.path("header"));
            var body=request.path("body");String mode=body.path("mode").asText("");String payload="";List<Pair> form=List.of();
            if("urlencoded".equals(mode)) {form=pairs(body.path("urlencoded"));mode="form";}
            else if("raw".equals(mode)){payload=body.path("raw").asText();String language=body.path("options").path("raw").path("language").asText();mode=(language.equals("json")||headers.stream().anyMatch(h->h.key.equalsIgnoreCase("content-type")&&h.value.toLowerCase(Locale.ROOT).contains("json")))?"json":"unsupported";}
            else if(mode.isEmpty())mode="none";else mode="unsupported";
            Set<Integer> statuses=new TreeSet<>();for(var r:item.path("response")){int c=r.path("code").asInt();if(c>=100&&c<=599)statuses.add(c);}
            requests.add(new Operation(item.path("name").asText("Request "+(requests.size()+1)),Integer.toString(requests.size()+1),method,path,query,form,headers,payload,mode,List.copyOf(statuses),(int)headers.stream().filter(h->!contentHeader(h.key)).count()));
        }
    }
    private static List<Pair> pairs(JsonNode list){
        if(!list.isArray())return List.of();List<Pair> out=new ArrayList<>();
        for(var n:list){if(n.path("disabled").asBoolean())continue;String key=n.path("key").asText();require(!key.isBlank()&&key.length()<=128,"Invalid Postman parameter name");out.add(new Pair(postmanTemplate(key),postmanTemplate(n.path("value").asText(""))));}
        return out;
    }
    private static List<Pair> rawQuery(String raw){
        require(!raw.contains("#"),"URL fragments unsupported");var out=new ArrayList<Pair>();
        if(!raw.isBlank())for(String param:raw.split("&",-1)){int cut=param.indexOf('=');String name=cut<0?param:param.substring(0,cut),value=cut<0?"":param.substring(cut+1);out.add(new Pair(postmanTemplate(URLDecoder.decode(name,StandardCharsets.UTF_8)),postmanTemplate(URLDecoder.decode(value,StandardCharsets.UTF_8))));}
        return out;
    }
    private static String postmanTemplate(String s){
        require(!s.contains("${"),"Native JMeter expression embedded in Postman input refused");
        Matcher m=POSTMAN.matcher(s);StringBuffer b=new StringBuffer();while(m.find())m.appendReplacement(b,Matcher.quoteReplacement("${"+m.group(1)+"}"));m.appendTail(b);return template(b.toString());
    }
    private static String template(String s){
        require(s!=null&&s.length()<=262144,"Oversized API request value");
        String rest=VARIABLE.matcher(s).replaceAll("");require(!rest.contains("${")&&!rest.contains("{{")&&!rest.contains("}}"),"Unsupported unresolved or executable template");return s;
    }
    private static String literal(String s,String what,int max){
        require(s!=null&&!s.isBlank()&&s.length()<=max&&!s.contains("${")&&!s.contains("{{")&&!s.chars().anyMatch(c->c<32),what+" must be a bounded literal");return s;
    }
    private static String meta(String s){if(s==null||s.isBlank())return "unnamed";return s.length()>128?s.substring(0,128):s.replaceAll("[\\p{Cntrl}]"," ");}
    private static ObjectNode preview(Source s){
        var o=JSON.createObjectNode().put("sourceKind",s.type).put("sourceSha256",s.digest).put("requestCount",s.requests.size()).put("skipped",s.skipped).put("ignoredScriptEvents",s.scripts).put("authDefinitionsOmitted",s.authItems).put("networkAccess",false);
        var arr=o.putArray("requests");int index=0;
        for(var req:s.requests){
            var row=arr.addObject().put("requestIndex",++index).put("name",meta(req.name)).put("operationId",meta(req.id)).put("method",req.method).put("pathTemplate",meta(req.path)).put("bodyMode",req.bodyMode).put("omittedHeaderCount",req.omittedHeaders);
            var q=row.putArray("queryNames");req.query.forEach(x->q.add(meta(x.key)));var f=row.putArray("formNames");req.form.forEach(x->f.add(meta(x.key)));var sc=row.putArray("declaredOrExampleStatusCodes");req.statusCodes.forEach(sc::add);
        }
        return o.put("note","Operation order is not a business flow. Explicitly select steps, named transaction groups, expected statuses, and business assertions; no request payloads or auth values returned.");
    }
    private static boolean sensitive(String key){return key.toLowerCase(Locale.ROOT).matches(".*(authorization|cookie|password|passwd|secret|token|session|api[-_]?key|credential).*");}
    private static String safeValue(String key,String value){
        template(value);if(!sensitive(key)||VARIABLE.matcher(value).matches())return value;
        String label=key.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]","_");if(label.length()>40)label=label.substring(0,40)+"_"+Integer.toUnsignedString(key.hashCode(),16);
        return "${API_SECRET_"+label+"}";
    }
    private static boolean var(String v){return v!=null&&v.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")&&!v.startsWith("__");}
    private static String string(Map<?,?> m,String key){require(m.get(key) instanceof String,"Missing "+key);return(String)m.get(key);}
    private static int index(Object v,int low,int high,String key){require(v instanceof Number,"Missing "+key);Number n=(Number)v;require(n.doubleValue()==n.intValue()&&n.intValue()>=low&&n.intValue()<=high,"Invalid "+key);return n.intValue();}
    private static List<?> list(Object x){if(x==null)return List.of();require(x instanceof List<?>,"Expected array");return(List<?>)x;}
    private static URI target(String input){
        URI u=URI.create(input);require(u.getHost()!=null&&u.getUserInfo()==null&&u.getFragment()==null&&u.getQuery()==null&&Set.of("http","https").contains(u.getScheme())&&(u.getPath().isEmpty()||u.getPath().equals("/"))&&(u.getPort()==-1||u.getPort()>0&&u.getPort()<=65535),"Explicit HTTP(S) origin only; no path, userinfo or query");return u;
    }
    private static void variables(String value,Set<String> prior,Set<String> required){
        Matcher m=VARIABLE.matcher(value);while(m.find())if(!prior.contains(m.group(1)))required.add(m.group(1));
    }
    private static String resolveApiPath(String template,Map<?,?> step){
        template(template);Matcher m=VARIABLE.matcher(template);StringBuffer result=new StringBuffer();Map<?,?> values=step.get("path_values") instanceof Map<?,?> map?map:Map.of();Set<String> used=new HashSet<>();
        while(m.find()){
            String variable=m.group(1);String value=string(values,variable);
            require(value.matches("[A-Za-z0-9._~-]{1,128}")&&!Set.of(".","..").contains(value),"Path bindings must be safe literal segments");m.appendReplacement(result,Matcher.quoteReplacement(value));used.add(variable);
        }
        m.appendTail(result);require(values.size()==used.size(),"Unused path binding");
        String p=result.toString();require(p.startsWith("/")&&!p.startsWith("//")&&!p.contains("://")&&!p.contains("\\")&&!p.contains("#")&&!p.contains("?")&&!p.chars().anyMatch(c->c<32),"Expected literal relative API path");return p;
    }
    private static void mark(TestElement e,String gui){e.setProperty(TestElement.TEST_CLASS,e.getClass().getName());e.setProperty(TestElement.GUI_CLASS,gui);e.setEnabled(true);}
    private static void safeJson(JsonNode node,boolean postman){
        if(node instanceof ObjectNode o){List<String> names=new ArrayList<>();o.fieldNames().forEachRemaining(names::add);for(String name:names){literal(name,"JSON field",128);JsonNode v=o.get(name);if(v.isTextual())o.put(name,safeValue(name,postman?postmanTemplate(v.asText()):template(v.asText())));else if(sensitive(name))o.put(name,safeValue(name,"redacted"));else safeJson(v,postman);}}
        else if(node instanceof ArrayNode array){for(int i=0;i<array.size();i++){var value=array.get(i);if(value.isTextual())array.set(i,JSON.getNodeFactory().textNode(postman?postmanTemplate(value.asText()):template(value.asText())));else safeJson(value,postman);}}
    }
    private static void patchJson(JsonNode body,String pointer,String variable){
        require(pointer.matches("(?:/[A-Za-z_][A-Za-z0-9_]{0,63}|/[0-9]{1,3}){1,12}"),"Only simple JSON string pointers supported");
        int cut=pointer.lastIndexOf('/');String name=pointer.substring(cut+1);var parent=body.at(pointer.substring(0,cut));
        if(parent instanceof ObjectNode obj&&obj.path(name).isTextual())obj.put(name,variable);
        else if(parent instanceof ArrayNode arr&&name.matches("[0-9]{1,3}")&&arr.path(Integer.parseInt(name)).isTextual())arr.set(Integer.parseInt(name),JSON.getNodeFactory().textNode(variable));
        else throw new IllegalArgumentException("Binding must select an existing JSON string");
    }
    private static Map<String,String> bindings(Map<?,?> step){
        var out=new LinkedHashMap<String,String>();for(Object v:list(step.get("bindings"))){require(v instanceof Map<?,?>,"Invalid binding");var m=(Map<?,?>)v;String where=string(m,"location"),field=string(m,"field"),variable=string(m,"variable");require(Set.of("query","form","json").contains(where)&&var(variable)&&out.putIfAbsent(where+"/"+field,"${"+variable+"}")==null,"Invalid or duplicate binding");}return out;
    }
    private static void arguments(HTTPSamplerProxy sampler,List<Pair> pairs,String where,Map<String,String> binds,Set<String> prior,Set<String> required){
        Set<String> names=new HashSet<>();
        for(var pair:pairs){String name=literal(pair.key,"Parameter name",128);require(names.add(name),"Duplicate parameter name needs manual review");String value=binds.remove(where+"/"+name);if(value==null)value=safeValue(name,pair.value);variables(value,prior,required);sampler.addArgument(name,value);}
    }
    private static ObjectNode convert(Map<String,Object>a)throws Exception{
        Source s=read(a);require(s.digest.equals(str(a,"source_sha256")),"API source changed since preview");
        URI target=target(str(a,"target_origin"));Path output=path(a,"output_jmx",".jmx",false);boolean include=Boolean.TRUE.equals(a.get("include_payloads"));
        List<?> steps=list(a.get("steps"));require(!steps.isEmpty()&&steps.size()<=100,"Provide 1..100 explicitly ordered steps");
        HashTree tree=new ListedHashTree();TestPlan plan=new TestPlan("API definition draft — review before execution");mark(plan,"org.apache.jmeter.control.gui.TestPlanGui");HashTree children=tree.add(plan);ThreadGroup users=new ThreadGroup();users.setName("API users (review)");mark(users,"org.apache.jmeter.threads.gui.ThreadGroupGui");users.setNumThreads(1);users.setRampUp(1);LoopController loop=new LoopController();loop.setLoops(1);mark(loop,"org.apache.jmeter.control.gui.LoopControlPanel");users.setSamplerController(loop);HashTree group=children.add(users);
        Set<String> txns=new HashSet<>(),samplerNames=new HashSet<>(),prior=new LinkedHashSet<>(),required=new TreeSet<>();HashTree current=null;String txnName=null;int ordinal=0,omitted=0,assertions=0,extractors=0;
        for(Object entry:steps){
            require(entry instanceof Map<?,?>,"Invalid API test step");var step=(Map<?,?>)entry;
            var req=s.requests.get(index(step.get("request_index"),1,s.requests.size(),"request_index")-1);
            String name=literal(string(step,"transaction_name"),"Transaction name",128);
            if(!name.equals(txnName)){require(txns.add(name),"Transaction groups must be contiguous");var txn=new TransactionController();txn.setName(name);mark(txn,"org.apache.jmeter.control.gui.TransactionControllerGui");txn.setGenerateParentSample(true);txn.setIncludeTimers(false);current=group.add(txn);txnName=name;}
            String label=step.containsKey("sampler_name")?literal(string(step,"sampler_name"),"Sampler name",128):String.format("API_%03d_%s",++ordinal,req.method);
            require(samplerNames.add(label)&&!txns.contains(label),"Unique sampler names required");if(step.containsKey("sampler_name"))ordinal++;
            int expected=index(step.get("expected_status"),100,599,"expected_status");require(METHODS.contains(req.method),"Unsupported HTTP method");
            if(!req.statusCodes.isEmpty())require(req.statusCodes.contains(expected),"Expected status not present in declared/example status codes");
            HTTPSamplerProxy sampler=new HTTPSamplerProxy();sampler.setName(label);mark(sampler,"org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui");
            sampler.setProtocol(target.getScheme());sampler.setDomain(target.getHost());sampler.setPort(target.getPort()>0?target.getPort():0);sampler.setPath(resolveApiPath(req.path,step));sampler.setMethod(req.method);sampler.setFollowRedirects(false);sampler.setUseKeepAlive(true);sampler.setConnectTimeout("3000");sampler.setResponseTimeout("3000");
            Map<String,String> binds=bindings(step);arguments(sampler,req.query,"query",binds,prior,required);
            if(!req.bodyMode.equals("none")){
                if(!include)omitted++;
                else{
                    require(req.query.isEmpty(),"Mixed query/body API import needs explicit manual review");
                    require(Set.of("POST","PUT","PATCH").contains(req.method),"Body on unsupported method");
                    if(req.bodyMode.equals("form"))arguments(sampler,req.form,"form",binds,prior,required);
                    else if(req.bodyMode.equals("json")){
                        var body=JSON.readTree(req.body);require(body!=null&&body.isContainerNode(),"Expected JSON object or array");safeJson(body,s.type.equals("postman"));
                        for(String key:new TreeSet<>(binds.keySet()))if(key.startsWith("json/"))patchJson(body,key.substring(5),binds.remove(key));
                        String text=JSON.writeValueAsString(body);variables(text,prior,required);sampler.addNonEncodedArgument("",text,"");sampler.setPostBodyRaw(true);
                    }else throw new IllegalArgumentException("Unsupported body mode; no draft written");
                }
            }
            require(binds.isEmpty(),"Unused or unavailable API parameter binding");
            var sub=current.add(sampler);HeaderManager headers=new HeaderManager();headers.setName("Reviewed nonsecret content headers");mark(headers,"org.apache.jmeter.protocol.http.gui.HeaderPanel");
            Set<String> headerNames=new HashSet<>();for(var h:req.headers)if(contentHeader(h.key)){
                String key=h.key.toLowerCase(Locale.ROOT);require(headerNames.add(key),"Duplicate content header");String value=literal(h.value,"Content header value",256);headers.add(new Header(h.key,value));
            }
            if(include&&req.bodyMode.equals("json")&&!headerNames.contains("content-type"))headers.add(new Header("Content-Type","application/json"));
            if(include&&req.bodyMode.equals("form")&&!headerNames.contains("content-type"))headers.add(new Header("Content-Type","application/x-www-form-urlencoded"));
            if(headers.size()>0)sub.add(headers);
            ResponseAssertion status=new ResponseAssertion();status.setName("Assert HTTP "+expected);mark(status,"org.apache.jmeter.assertions.gui.AssertionGui");status.setScopeParent();status.setTestFieldResponseCode();status.setToEqualsType();if(expected>=400)status.setAssumeSuccess(true);status.addTestString(Integer.toString(expected));sub.add(status);
            for(Object b:list(step.get("business_assertions"))){require(b instanceof Map<?,?>,"Invalid business assertion");var m=(Map<?,?>)b;String jp=string(m,"json_path"),v=string(m,"expected");require(jp.matches("\\$(?:\\.[A-Za-z_][A-Za-z0-9_]*|\\[[0-9]+\\]){1,12}")&&v.length()<=256&&!v.contains("${"),"Expected simple JSON path and literal expected value");var assertion=new JSONPathAssertion();assertion.setName("Assert business response");mark(assertion,"org.apache.jmeter.assertions.gui.JSONPathAssertionGui");assertion.setJsonPath(jp);assertion.setExpectedValue(v);assertion.setJsonValidationBool(true);assertion.setIsRegex(false);sub.add(assertion);assertions++;}
            for(Object b:list(step.get("extractors"))){require(b instanceof Map<?,?>,"Invalid extractor");var m=(Map<?,?>)b;String jp=string(m,"json_path"),v=string(m,"variable");require(jp.matches("\\$(?:\\.[A-Za-z_][A-Za-z0-9_]*|\\[[0-9]+\\]){1,12}")&&var(v)&&prior.add(v),"Expected unique simple extractor variable and JSON path");var extractor=new JSONPostProcessor();extractor.setName("Correlate "+v);mark(extractor,"org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui");extractor.setScopeParent();extractor.setRefNames(v);extractor.setJsonPathExpressions(jp);extractor.setMatchNumbers("1");extractor.setDefaultValues("MCP_CORRELATION_NOT_FOUND");sub.add(extractor);extractors++;}
        }
        require(Collections.disjoint(txns,samplerNames),"Transaction and sampler labels must differ");
        var stream=new ByteArrayOutputStream();SaveService.saveTree(tree,stream);
        Files.createFile(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));try{Files.write(output,stream.toByteArray());}catch(Exception e){Files.deleteIfExists(output);throw e;}
        var result=JSON.createObjectNode().put("status","draft_created").put("requests",steps.size()).put("transactionCount",txns.size()).put("businessAssertions",assertions).put("explicitJsonExtractors",extractors).put("payloadsOmitted",omitted).put("outputJmx",workspace().relativize(output).toString()).put("sourceSha256",s.digest).put("reviewRequired",true).put("executed",false);
        var vars=result.putArray("requiredInputVariables");required.forEach(vars::add);result.put("note","Source credentials/scripts omitted. Extractors are user-supplied candidates, not proven correlations. Bind required variables with approved CSV or native settings and run only authorized targets.");return result;
    }
}
