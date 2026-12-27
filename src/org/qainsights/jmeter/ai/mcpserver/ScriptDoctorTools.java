package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.regex.Pattern;

import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Saved-plan diagnostics and digest-bound, exclusive-output draft maintenance.
 * Never loads untrusted classes, opens the GUI plan, runs a script or overwrites an existing file.
 */
final class ScriptDoctorTools {
    static final Set<String> READ_TOOLS=Set.of("validate_plan","diff_test_plans","preview_plan_patch");
    private static final Set<String> HEAVY=Set.of("ViewResultsFullVisualizer","GraphVisualizer","TableVisualizer","StatVisualizer","AssertionVisualizer","RespTimeGraphVisualizer","AggregateGraph");
    private static final Set<String> EXTRACTORS=Set.of("JSONPostProcessor","RegexExtractor","BoundaryExtractor","XPathExtractor","XPath2Extractor","HtmlExtractor","JSONJMESPathExtractor");
    private static final Set<String> DYNAMIC=Set.of("JSR223Sampler","JSR223PreProcessor","JSR223PostProcessor","JSR223Assertion","BeanShellSampler","BeanShellPreProcessor","BeanShellPostProcessor","BeanShellAssertion");
    private static final Set<String> SAMPLERS=Set.of("HTTPSamplerProxy","JDBCSampler","JavaSampler","JSR223Sampler","TCPSampler","JMSSampler","JMSPublisher","JMSSubscriber","FTPSampler","LDAPSampler","MailReaderSampler","SMTPSampler","DebugSampler");
    private static final Pattern VARIABLE=Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]{0,63})}");
    private record NodeInfo(String id,Element element,String type,String parent,boolean enabled){}
    private record Plan(byte[] bytes,String sha,Document document,LinkedHashMap<String,NodeInfo> nodes){}
    private record Patch(Plan plan,byte[] result,String resultSha,ArrayNode changes){}
    static void register(ToolRegistry r){
        add(r,"validate_plan","Inspect a scoped saved JMX without loading or executing it; report structural, variable, listener and maintenance findings. Static candidates are not proof of failure.",a->validate(load(a,"plan_file")),p("plan_file",ParamType.STRING,true,"Saved JMX within workspace"));
        add(r,"diff_test_plans","Compare two saved JMX plans by digest-bound structural paths, reporting changed property names only, not credentials or bodies.",a->diff(load(a,"baseline_jmx"),load(a,"candidate_jmx")),p("baseline_jmx",ParamType.STRING,true,"Scoped baseline JMX"),p("candidate_jmx",ParamType.STRING,true,"Scoped candidate JMX"));
        add(r,"preview_plan_patch","Review a bounded multi-operation maintenance patch to a saved JMX; no write, execution or GUI change.",a->preview(patch(a)),p("plan_file",ParamType.STRING,true,"Saved JMX within workspace"),p("plan_sha256",ParamType.STRING,true,"Exact digest from validate_plan"),p("operations",ParamType.OBJECT_ARRAY,true,"Up to 50 {node_id, operation, value}; rename, disable, parent_sample, threads, ramp_seconds, connect_timeout_ms, response_timeout_ms"));
        add(r,"apply_plan_patch","Create a NEW JMX draft only when original digest and reviewed preview output digest match; all operations succeed or no output is created.",a->{
            Patch patch=patch(a);require(patch.resultSha.equals(str(a,"preview_sha256")),"Patch preview changed; review again");
            Path out=path(a,"output_jmx",".jmx",false);writeNew(out,patch.result);
            return preview(patch).put("outputJmx",workspace().relativize(out).toString()).put("draftCreated",true).put("guiChanged",false);
        },p("plan_file",ParamType.STRING,true,"Saved JMX"),p("plan_sha256",ParamType.STRING,true,"Exact reviewed source digest"),p("operations",ParamType.OBJECT_ARRAY,true,"Same ordered reviewed operations"),p("preview_sha256",ParamType.STRING,true,"Exact preview result digest"),p("output_jmx",ParamType.STRING,true,"New output JMX; never overwrite"));
        add(r,"checkpoint_plan","Create a private, exact-byte checkpoint of a reviewed saved JMX; no GUI change.",a->copy(a,"plan_file","plan_sha256","checkpoint_jmx","checkpoint"),p("plan_file",ParamType.STRING,true,"Saved JMX"),p("plan_sha256",ParamType.STRING,true,"Exact source digest"),p("checkpoint_jmx",ParamType.STRING,true,"New checkpoint JMX path"));
        add(r,"rollback_plan","Restore a reviewed checkpoint into a NEW JMX draft; never replaces a live or saved plan. Open it separately with normal GUI approval.",a->copy(a,"checkpoint_jmx","checkpoint_sha256","output_jmx","rollback"),p("checkpoint_jmx",ParamType.STRING,true,"Existing checkpoint JMX"),p("checkpoint_sha256",ParamType.STRING,true,"Exact checkpoint digest"),p("output_jmx",ParamType.STRING,true,"New restored JMX path"));
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    private static List<Element> children(Element e){var out=new ArrayList<Element>();for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element x)out.add(x);return out;}
    private static Element prop(Element e,String key){for(Element n:children(e))if(n.getAttribute("name").equals(key))return n;return null;}
    private static String value(Element e,String key){Element p=prop(e,key);return p==null?"":p.getTextContent();}
    private static Plan load(Map<String,Object> a,String key)throws Exception{
        Path p=path(a,key,".jmx",true);byte[] bytes;
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(4*1024*1024+1);}
        require(bytes.length<=4*1024*1024,"Script Doctor JMX limit 4 MiB");return parse(bytes);
    }
    private static Plan parse(byte[] b)throws Exception{
        var factory=DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        factory.setXIncludeAware(false);factory.setExpandEntityReferences(false);
        Document d=factory.newDocumentBuilder().parse(new ByteArrayInputStream(b));
        var root=d.getDocumentElement();require(root.getTagName().equals("jmeterTestPlan"),"Expected native JMX root");
        var c=children(root);require(c.size()==1&&c.get(0).getTagName().equals("hashTree"),"Expected one native hashTree");
        var nodes=new LinkedHashMap<String,NodeInfo>();walk(c.get(0),"","",true,0,nodes);
        require(nodes.size()>0&&nodes.get("0")!=null&&nodes.get("0").type.equals("TestPlan")&&children(c.get(0)).size()==2,"Expected one TestPlan root");
        return new Plan(b,ManagedPlanPolicy.hash(b),d,nodes);
    }
    private static void walk(Element tree,String prefix,String parent,boolean ancestor,int depth,LinkedHashMap<String,NodeInfo> nodes){
        require(depth<=40&&tree.getTagName().equals("hashTree"),"Malformed/excessively nested hashTree");
        var c=children(tree);require(c.size()%2==0,"Malformed test element/hashTree pairing");
        for(int i=0;i<c.size();i+=2){
            Element e=c.get(i),sub=c.get(i+1);require(!e.getTagName().equals("hashTree")&&sub.getTagName().equals("hashTree"),"Malformed test element/hashTree pairing");
            require(nodes.size()<5000,"Script Doctor node limit 5000");
            String id=prefix.isEmpty()?Integer.toString(i/2):prefix+"/"+(i/2);
            boolean enabled=ancestor&&!"false".equalsIgnoreCase(e.getAttribute("enabled"));
            nodes.put(id,new NodeInfo(id,e,e.getTagName(),parent,enabled));walk(sub,id,id,enabled,depth+1,nodes);
        }
    }
    private static void finding(ArrayNode f,String code,String level,NodeInfo n,String detail){
        if(f.size()<1000)f.addObject().put("code",code).put("severity",level).put("nodeId",n.id).put("type",safeType(n.type)).put("detail",detail);
    }
    private static String safeType(String s){return s.matches("[A-Za-z_][A-Za-z0-9_.$-]{0,160}")?s:"unknown";}
    private static boolean ancestorType(Plan p,NodeInfo n,String type){String id=n.parent;while(!id.isEmpty()){NodeInfo a=p.nodes.get(id);if(a.type.equals(type))return true;id=a.parent;}return false;}
    private static String group(Plan p,NodeInfo n){String id=n.id;while(!id.isEmpty()){var a=p.nodes.get(id);if(a.type.endsWith("ThreadGroup"))return id;id=a.parent;}return "";}
    private static void addNames(Set<String> target,String text,String separator){for(String v:text.split(separator))if(v.matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))target.add(v);}
    private static ObjectNode validate(Plan p){
        var findings=JSON.createArrayNode();var globals=new HashSet<String>();var scoped=new HashMap<String,Set<String>>();
        var labels=new HashMap<String,Set<String>>();
        int requests=0,transactions=0,groups=0;
        // Configs and extraction variable declarations are candidates only; runtime ordering/scope varies.
        for(NodeInfo n:p.nodes.values())if(n.enabled){
            Element e=n.element;String g=group(p,n);Set<String> scope=g.isEmpty()?globals:scoped.computeIfAbsent(g,x->new HashSet<>());
            if(n.type.equals("CSVDataSet"))addNames(scope,value(e,"variableNames"),",");
            if(EXTRACTORS.contains(n.type)){
                for(String k:List.of("JSONPostProcessor.referenceNames","RegexExtractor.refname","BoundaryExtractor.refname","XPathExtractor.refname","XPath2Extractor.refname","HtmlExtractor.refname","JSONJMESPathExtractor.referenceName"))addNames(scope,value(e,k),";");
            }
            // Explicit JMeter Argument declarations (not HTTP query arguments).
            if(n.type.equals("Arguments")||n.type.equals("TestPlan")){
                NodeList list=e.getElementsByTagName("stringProp");for(int i=0;i<list.getLength();i++){
                    Element arg=(Element)list.item(i);if(arg.getAttribute("name").equals("Argument.name"))addNames(scope,arg.getTextContent(),";");
                }
            }
        }
        for(NodeInfo n:p.nodes.values())if(n.enabled){
            Element e=n.element;String g=group(p,n);String kind=n.type;String label=e.getAttribute("testname");
            if(!label.isBlank()&&!labels.computeIfAbsent(n.parent,x->new HashSet<>()).add(label))finding(findings,"duplicate_sibling_label","warning",n,"Duplicate sibling label can make name-based maintenance ambiguous.");
            if(kind.endsWith("ThreadGroup"))groups++;
            if(kind.equals("TransactionController")){transactions++;if(!"true".equals(value(e,"TransactionController.parent")))finding(findings,"parent_sample_disabled","warning",n,"Enable Generate parent sample for business TPS.");}
            if(kind.equals("HTTPSamplerProxy")){
                requests++;if(!ancestorType(p,n,"TransactionController"))finding(findings,"request_outside_transaction","warning",n,"HTTP request has no Transaction Controller ancestor.");
                boolean assertion=p.nodes.values().stream().anyMatch(a->a.enabled&&a.parent.equals(n.id)&&a.type.endsWith("Assertion"));
                if(!assertion)finding(findings,"no_request_assertion","warning",n,"No explicit request-scoped assertion; inherited assertions may exist.");
                for(String key:List.of("HTTPSampler.connect_timeout","HTTPSampler.response_timeout"))if(value(e,key).isBlank())finding(findings,"timeout_not_explicit","info",n,"Request has no explicit "+key+"; defaults/inherited values may apply.");
            }
            if(kind.equals("ResultCollector")&&HEAVY.contains(e.getAttribute("guiclass")))finding(findings,"heavy_listener","warning",n,"Heavy result visualizer is enabled; use lightweight listeners for load.");
            if(kind.equals("CSVDataSet")&&value(e,"filename").isBlank())finding(findings,"csv_filename_missing","error",n,"CSV data source path is empty.");
            if(DYNAMIC.contains(kind))finding(findings,"custom_code_review","info",n,"Custom script requires human review; static analysis cannot prove its behavior.");
            if(kind.contains(".")&&!kind.startsWith("org.apache.jmeter."))finding(findings,"plugin_element_review","info",n,"Non-native element class: verify installed compatible plugin before replay.");
            if(SAMPLERS.contains(kind)){
                var visible=new HashSet<>(globals);visible.addAll(scoped.getOrDefault(g,Set.of()));
                int unresolved=0;Set<String> missing=new HashSet<>();NodeList strings=e.getElementsByTagName("stringProp");
                for(int i=0;i<strings.getLength();i++){var m=VARIABLE.matcher(strings.item(i).getTextContent());while(m.find())if(!visible.contains(m.group(1)))missing.add(m.group(1));}
                unresolved=missing.size();
                if(unresolved>0)finding(findings,"unresolved_variable_candidate","warning",n,unresolved+" simple variable reference(s) have no known declaration in this scan; runtime producers/functions, inherited configs and scope may resolve them.");
            }
        }
        var out=JSON.createObjectNode().put("planSha256",p.sha).put("nodes",p.nodes.size()).put("enabledThreadGroups",groups).put("enabledTransactions",transactions).put("enabledHttpRequests",requests).put("findingsTruncated",findings.size()>=1000).put("analysis","static structural candidates; no file data, raw property values, labels, or runtime proof; inherited assertions, dynamic producers, variable ordering and plugin compatibility require replay");
        out.set("findings",findings);var nodes=out.putArray("nodeIndex");for(NodeInfo n:p.nodes.values())nodes.addObject().put("nodeId",n.id).put("type",safeType(n.type)).put("enabled",n.enabled);return out;
    }
    private static String fingerprint(Element e)throws Exception{
        return ManagedPlanPolicy.hash(serializeNode(e));
    }
    private static byte[] serializeNode(Node node)throws Exception{
        TransformerFactory factory=TransformerFactory.newDefaultInstance();factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");
        var tr=factory.newTransformer();tr.setOutputProperty(OutputKeys.ENCODING,"UTF-8");tr.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"yes");var buffer=new ByteArrayOutputStream();tr.transform(new DOMSource(node),new StreamResult(buffer));return buffer.toByteArray();
    }
    private static Map<String,String> properties(Element e)throws Exception{
        Map<String,String> out=new TreeMap<>();int i=0;for(Element c:children(e)){String key=c.getAttribute("name");out.put(key+"#"+i++,fingerprint(c));}return out;
    }
    private static ObjectNode diff(Plan a,Plan b)throws Exception{
        var result=JSON.createObjectNode().put("baselineSha256",a.sha).put("candidateSha256",b.sha).put("alignment","digest-bound structural paths; moves and insertions can shift later paths; no identity inference");var changes=result.putArray("changes");
        var ids=new LinkedHashSet<>(a.nodes.keySet());ids.addAll(b.nodes.keySet());
        for(String id:ids){NodeInfo x=a.nodes.get(id),y=b.nodes.get(id);
            if(x==null||y==null||!x.type.equals(y.type)){changes.addObject().put("nodeId",id).put("change",x==null?"added":y==null?"removed":"type_changed").put("beforeType",x==null?"":safeType(x.type)).put("afterType",y==null?"":safeType(y.type));continue;}
            var px=properties(x.element);var py=properties(y.element);var keys=new TreeSet<>(px.keySet());keys.addAll(py.keySet());var changed=new ArrayList<String>();for(String k:keys)if(!Objects.equals(px.get(k),py.get(k)))changed.add(k.matches("[A-Za-z_][A-Za-z0-9_.#-]{0,160}")?k:"redacted_property");
            boolean renamed=!x.element.getAttribute("testname").equals(y.element.getAttribute("testname")),enabled=x.enabled!=y.enabled;
            if(!changed.isEmpty()||renamed||enabled){var out=changes.addObject().put("nodeId",id).put("type",safeType(x.type)).put("change","modified").put("renamed",renamed).put("effectiveEnabledChanged",enabled);var names=out.putArray("changedProperties");changed.forEach(names::add);}
        }
        result.put("changedNodes",changes.size());return result;
    }
    private static int literalInt(Object v,int lo,int hi){
        require(v instanceof Number,"Expected numeric patch value");double n=((Number)v).doubleValue();require(Double.isFinite(n)&&Math.rint(n)==n&&n>=lo&&n<=hi,"Patch value outside allowed bounds");return (int)n;
    }
    private static void setProperty(Element e,String key,String value,String kind){
        Element old=prop(e,key);if(old==null){old=e.getOwnerDocument().createElement(kind);old.setAttribute("name",key);e.appendChild(old);}
        require(Set.of("stringProp","boolProp","intProp","longProp").contains(old.getTagName())&&children(old).isEmpty(),"Patch targets an unsupported property shape");old.setTextContent(value);
    }
    private static Patch patch(Map<String,Object> a)throws Exception{
        Plan p=load(a,"plan_file");require(p.sha.equals(str(a,"plan_sha256")),"Plan changed since review; validate again");
        Object raw=a.get("operations");require(raw instanceof List<?> list&&!list.isEmpty()&&list.size()<=50,"Provide 1..50 patch operations");var operations=(List<?>)raw;var changes=JSON.createArrayNode();Set<String> used=new HashSet<>();
        for(Object item:operations){
            require(item instanceof Map<?,?>,"Patch operation must be an object");var m=(Map<?,?>)item;require(m.keySet().equals(Set.of("node_id","operation","value")),"Unknown or missing patch fields");
            Object id=m.get("node_id"),op=m.get("operation"),v=m.get("value");require(id instanceof String&&op instanceof String,"Expected node_id and operation");NodeInfo n=p.nodes.get(id);require(n!=null,"Unknown digest-bound node_id");require(used.add(id+":"+op),"Duplicate operation for node");
            Element e=n.element;String action=(String)op;
            switch(action){
                case "rename"->{require(v instanceof String s&&s.matches("[A-Za-z0-9][A-Za-z0-9 _.-]{0,99}"),"Use a literal safe name up to 100 characters");e.setAttribute("testname",(String)v);}
                case "disable"->{require(Boolean.TRUE.equals(v)&&!n.type.equals("TestPlan"),"Disable only non-root elements; value true");e.setAttribute("enabled","false");}
                case "parent_sample"->{require(n.type.equals("TransactionController")&&Boolean.TRUE.equals(v),"Parent sample true only for native Transaction Controller");setProperty(e,"TransactionController.parent","true","boolProp");}
                case "threads"->{require(n.type.equals("ThreadGroup"),"Only native ThreadGroup");setProperty(e,"ThreadGroup.num_threads",String.valueOf(literalInt(v,1,10000)),"intProp");}
                case "ramp_seconds"->{require(n.type.equals("ThreadGroup"),"Only native ThreadGroup");setProperty(e,"ThreadGroup.ramp_time",String.valueOf(literalInt(v,0,86400)),"intProp");}
                case "connect_timeout_ms","response_timeout_ms"->{require(n.type.equals("HTTPSamplerProxy"),"Only native HTTP sampler");setProperty(e,action.startsWith("connect")?"HTTPSampler.connect_timeout":"HTTPSampler.response_timeout",String.valueOf(literalInt(v,1,180000)),"stringProp");}
                default->throw new IllegalArgumentException("Unsupported maintenance operation");
            }
            changes.addObject().put("nodeId",n.id).put("type",safeType(n.type)).put("operation",action);
        }
        byte[] result=serializeNode(p.document);Plan reviewed=parse(result);
        return new Patch(p,result,reviewed.sha,changes);
    }
    private static ObjectNode preview(Patch p){var out=JSON.createObjectNode().put("sourceSha256",p.plan.sha).put("previewSha256",p.resultSha).put("operations",p.changes.size()).put("outputIsDraft",true).put("executionPerformed",false);out.set("changes",p.changes);return out;}
    private static void writeNew(Path path,byte[] bytes)throws Exception{
        var perms=Files.getFileStore(path.getParent()).supportsFileAttributeView("posix");
        if(perms)Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        else Files.createFile(path);
        try{Files.write(path,bytes,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);}
        catch(Exception e){Files.deleteIfExists(path);throw e;}
    }
    private static ObjectNode copy(Map<String,Object> a,String source,String sha,String output,String action)throws Exception{
        Plan p=load(a,source);require(p.sha.equals(str(a,sha)),"Source digest changed; review again");
        Path out=path(a,output,".jmx",false);writeNew(out,p.bytes);
        return JSON.createObjectNode().put("operation",action).put("sha256",p.sha).put("outputJmx",workspace().relativize(out).toString()).put("guiChanged",false);
    }
}
