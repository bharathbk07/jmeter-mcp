package org.qainsights.jmeter.ai.mcpserver;

import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.XMLConstants;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.net.URI;
import com.fasterxml.jackson.databind.node.ObjectNode;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Deliberately narrow native HTTP JMX profile. Refuse unsupported plans rather than silently rewriting. */
final class ManagedPlanPolicy {
    record CsvSpec(List<String> variables,int requiredRows) {}
    static final String DATA_FILENAME="${__P(mcp.data.file)}";
    record Plan(String sha256, int users,int maxRequests,int maxTransactions, String origin, Set<String> requests,Set<String> transactions,CsvSpec csv) {
        ObjectNode preview(){
            var o=JSON.createObjectNode().put("planSha256",sha256).put("configuredUsers",users).put("maximumHttpRequests",maxRequests).put("maximumTransactions",maxTransactions).put("origin",origin).put("profile","bounded_loopback_http_parent_transactions").put("reviewRequired",true);
            o.put("csvRequired",csv!=null);if(csv!=null){o.put("requiredDataRowsPerWorker",csv.requiredRows);var vars=o.putArray("csvVariables");csv.variables.forEach(vars::add);}
            var r=o.putArray("requestLabels");requests.stream().sorted().forEach(r::add);var t=o.putArray("transactionLabels");transactions.stream().sorted().forEach(t::add);return o;
        }
    }
    private static final Map<String,Set<String>> PROPS=new HashMap<>(Map.of(
        "TestPlan",Set.of("TestPlan.comments","TestPlan.functional_mode","TestPlan.tearDown_on_shutdown","TestPlan.serialize_threadgroups","TestPlan.user_defined_variables","TestPlan.user_define_classpath"),
        "ThreadGroup",Set.of("ThreadGroup.on_sample_error","ThreadGroup.main_controller","ThreadGroup.num_threads","ThreadGroup.ramp_time","ThreadGroup.scheduler","ThreadGroup.duration","ThreadGroup.delay","ThreadGroup.same_user_on_next_iteration"),
        "TransactionController",Set.of("TransactionController.parent","TransactionController.includeTimers"),
        "HTTPSamplerProxy",Set.of("HTTPsampler.Arguments","HTTPSampler.domain","HTTPSampler.port","HTTPSampler.protocol","HTTPSampler.path","HTTPSampler.method","HTTPSampler.connect_timeout","HTTPSampler.response_timeout","HTTPSampler.implementation","HTTPSampler.follow_redirects","HTTPSampler.auto_redirects","HTTPSampler.use_keepalive","HTTPSampler.postBodyRaw","HTTPSampler.image_parser","HTTPSampler.concurrentDwn","HTTPSampler.contentEncoding","HTTPSampler.DO_MULTIPART_POST","HTTPSampler.BROWSER_COMPATIBLE_MULTIPART"),
        "ResponseAssertion",Set.of("Assertion.test_field","Assertion.test_type","Assertion.assume_success","Assertion.custom_message","Asserion.test_strings","Assertion.scope","Scope.variable"),
        "JSONPostProcessor",Set.of("JSONPostProcessor.referenceNames","JSONPostProcessor.jsonPathExprs","JSONPostProcessor.match_numbers","JSONPostProcessor.defaultValues","JSONPostProcessor.compute_concat","Sample.scope"),
        "JSONPathAssertion",Set.of("JSON_PATH","EXPECTED_VALUE","JSONVALIDATION","EXPECT_NULL","INVERT","ISREGEX"),
        "HeaderManager",Set.of("HeaderManager.headers")));
    static {
        PROPS.put("CSVDataSet",Set.of("filename","fileEncoding","variableNames","delimiter","quotedData","recycle","stopThread","shareMode","ignoreFirstLine"));
        PROPS.put("CookieManager",Set.of("CookieManager.clearEachIteration","CookieManager.cookies","CookieManager.policy","CookieManager.implementation","CookieManager.controlledByThreadGroup"));
        PROPS.put("BoundaryExtractor",Set.of("BoundaryExtractor.refname","BoundaryExtractor.match_number","BoundaryExtractor.lboundary","BoundaryExtractor.rboundary","BoundaryExtractor.default_empty_value","BoundaryExtractor.default","BoundaryExtractor.useHeaders","Sample.scope"));
        PROPS.put("RegexExtractor",Set.of("RegexExtractor.refname","RegexExtractor.regex","RegexExtractor.template","RegexExtractor.default","RegexExtractor.default_empty_value","RegexExtractor.match_number","RegexExtractor.useHeaders","Sample.scope"));
    }
    private static final Set<String> SCALARS=Set.of("stringProp","boolProp","intProp","longProp");
    private static List<Element> children(Element e){List<Element> out=new ArrayList<>();for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element x)out.add(x);return out;}
    private static String prop(Element e,String key,String fallback){for(Element n:children(e))if(n.getAttribute("name").equals(key))return n.getTextContent();return fallback;}
    private static Element property(Element e,String key){for(Element n:children(e))if(n.getAttribute("name").equals(key))return n;return null;}
    private static String name(Element e){return e.getAttribute("testname");}
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    private static int number(String v,int min,int max,String what){require(v.matches("[0-9]{1,6}"),what+" must be literal");int n=Integer.parseInt(v);require(n>=min&&n<=max,what+" outside permitted bounds");return n;}
    static String origin(String value){
        if(value==null||!value.matches("http://127\\.0\\.0\\.1:[0-9]{1,5}"))throw new IllegalArgumentException("Operator must configure exact authorized loopback HTTP origin");
        int port=URI.create(value).getPort();require(port>=1024&&port<=65535,"Authorized local port must be 1024..65535");return "http://127.0.0.1:"+port;
    }
    static byte[] read(Path f)throws IOException{try(var in=Files.newInputStream(f,LinkOption.NOFOLLOW_LINKS)){byte[] b=in.readNBytes(1024*1024+1);require(b.length<=1024*1024,"Managed JMX limit is 1 MiB");return b;}}
    static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
    static Plan inspect(byte[] bytes,String allowed)throws Exception{
        String origin=origin(allowed);int port=URI.create(origin).getPort();
        var f=DocumentBuilderFactory.newDefaultInstance();f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");f.setExpandEntityReferences(false);
        Document doc=f.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        require(doc.getDocumentElement().getTagName().equals("jmeterTestPlan"),"Expected native JMX");
        validateAttributes(doc.getDocumentElement(),0);
        var root=children(doc.getDocumentElement());require(root.size()==1&&root.get(0).getTagName().equals("hashTree"),"Expected one test-plan tree");
        var plan=pair(root.get(0),"TestPlan");require(plan.size()==2,"Expected exactly one TestPlan");validateElement(plan.get(0));
        var groups=pair(plan.get(1),"ThreadGroup");require(groups.size()==2,"Managed profile requires exactly one Thread Group");Element group=groups.get(0);validateElement(group);
        int users=number(prop(group,"ThreadGroup.num_threads","1"),1,20,"Threads");number(prop(group,"ThreadGroup.ramp_time","1"),0,60,"Ramp-up");
        require(!Boolean.parseBoolean(prop(group,"ThreadGroup.scheduler","false")),"Scheduled groups are unsupported in managed profile");
        Element loop=property(group,"ThreadGroup.main_controller");require(loop!=null&&loop.getAttribute("elementType").equals("LoopController"),"Expected native LoopController");
        require(!Boolean.parseBoolean(prop(loop,"LoopController.continue_forever","false")),"Infinite loops are refused");
        int loops=number(prop(loop,"LoopController.loops","1"),1,50,"Loops");
        var txns=pair(groups.get(1),null);CsvSpec csv=null;boolean cookies=false;
        while(!txns.isEmpty()&&Set.of("CookieManager","CSVDataSet").contains(txns.get(0).getTagName())){
            Element config=txns.get(0);validateElement(config);require(children(txns.get(1)).isEmpty(),"Config subtree must be empty");
            if(config.getTagName().equals("CookieManager")){require(!cookies,"Only one Cookie Manager allowed");cookies=true;}
            else{require(csv==null,"Only one CSV Data Set allowed");csv=new CsvSpec(csvVariables(prop(config,"variableNames","")),users*loops);}
            txns=new ArrayList<>(txns.subList(2,txns.size()));
        }
        require(!txns.isEmpty()&&txns.size()<=40,"Expected 1..20 transaction controllers");
        for(int i=0;i<txns.size();i+=2)require(txns.get(i).getTagName().equals("TransactionController"),"Expected parent Transaction Controller");
        Set<String> txnNames=new LinkedHashSet<>(),reqNames=new LinkedHashSet<>();int requestCount=0;
        for(int i=0;i<txns.size();i+=2){
            Element txn=txns.get(i);validateElement(txn);require(Boolean.parseBoolean(prop(txn,"TransactionController.parent","false")),"Generate parent sample must be enabled");label(txn,txnNames,reqNames);
            var requests=pair(txns.get(i+1),"HTTPSamplerProxy");require(!requests.isEmpty()&&requests.size()<=80,"Expected 1..40 HTTP requests in each transaction");
            for(int j=0;j<requests.size();j+=2){
                Element req=requests.get(j);validateElement(req);label(req,reqNames,txnNames);requestCount++;
                require(prop(req,"HTTPSampler.domain","").equals("127.0.0.1")&&prop(req,"HTTPSampler.port","").equals(Integer.toString(port))&&prop(req,"HTTPSampler.protocol","").equals("http"),"Sampler must target the operator-authorized loopback origin");
                String path=prop(req,"HTTPSampler.path","");require(path.startsWith("/")&&!path.startsWith("//")&&!path.contains("\\")&&!path.contains("${")&&!path.contains("://")&&!path.chars().anyMatch(c->c<32),"Require a literal relative HTTP path");
                require(Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS").contains(prop(req,"HTTPSampler.method","GET")),"Unsupported HTTP method");
                require(Set.of("HttpClient4","").contains(prop(req,"HTTPSampler.implementation","")),"Unsupported implementation");
                number(prop(req,"HTTPSampler.connect_timeout",""),1,5000,"Connect timeout");number(prop(req,"HTTPSampler.response_timeout",""),1,5000,"Response timeout");
                for(String k:List.of("HTTPSampler.follow_redirects","HTTPSampler.auto_redirects","HTTPSampler.image_parser","HTTPSampler.concurrentDwn","HTTPSampler.DO_MULTIPART_POST","HTTPSampler.BROWSER_COMPATIBLE_MULTIPART"))require(!Boolean.parseBoolean(prop(req,k,"false")),"Redirects, multipart and embedded downloads are disallowed");
                var sub=pair(requests.get(j+1),null);boolean assertion=false;
                for(int k=0;k<sub.size();k+=2){
                    Element e=sub.get(k);require(Set.of("ResponseAssertion","JSONPathAssertion","JSONPostProcessor","HeaderManager","BoundaryExtractor","RegexExtractor").contains(e.getTagName()),"Unsupported request child");validateElement(e);
                    require(children(sub.get(k+1)).isEmpty(),"Request children must be siblings with empty subtrees");
                    assertion|=e.getTagName().endsWith("Assertion");
                }
                require(assertion,"Each request needs a response or business assertion");
            }
        }
        long http=(long)users*loops*requestCount,txn=(long)users*loops*txnNames.size();require(http<=2000&&txn<=2000,"Managed profile caps each population at 2000 samples");
        return new Plan(hash(bytes),users,(int)http,(int)txn,origin,reqNames,txnNames,csv);
    }
    static List<String> csvVariables(String names){
        List<String> result=Arrays.asList(names.split(",",-1));Set<String> unique=new HashSet<>();
        require(result.size()<=128,"CSV variable limit");
        for(String name:result)require(name.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")&&!name.startsWith("corr_")&&!name.startsWith("HAR_")&&!name.startsWith("__")&&unique.add(name),"CSV variable names must be unique simple names, not reserved correlation/internal names");
        return List.copyOf(result);
    }
    private static void validateAttributes(Element e,int depth){
        require(depth<=20,"XML nesting exceeds managed profile");
        Set<String> allowed=switch(e.getTagName()){case "jmeterTestPlan"->Set.of("version","properties","jmeter");case "hashTree"->Set.of();case "elementProp"->Set.of("name","elementType","testclass","guiclass","testname","enabled");case "collectionProp","stringProp","boolProp","intProp","longProp"->Set.of("name");default->Set.of("testclass","guiclass","testname","enabled");};
        for(int i=0;i<e.getAttributes().getLength();i++){var attr=e.getAttributes().item(i);require(allowed.contains(attr.getNodeName())&&!attr.getNodeValue().contains("${"),"Unexpected or dynamic XML mapping attribute");if(attr.getNodeName().equals("testclass")||attr.getNodeName().equals("guiclass"))require(attr.getNodeValue().matches("(?:org\\.apache\\.jmeter\\.[A-Za-z0-9_.]+|[A-Za-z][A-Za-z0-9_]*)"),"Only native JMeter class attributes allowed");}
        for(Element child:children(e))validateAttributes(child,depth+1);
    }
    static void label(Element e,Set<String> own,Set<String> other){String n=name(e);require(!n.isBlank()&&n.length()<=128&&!n.contains("${")&&!n.chars().anyMatch(c->c<32)&&!other.contains(n)&&own.add(n),"Unique literal request and transaction labels required");}
    private static List<Element> pair(Element tree,String tag){require(tree.getTagName().equals("hashTree"),"Expected JMeter hashTree");var els=children(tree);require(els.size()%2==0,"Malformed hashTree");for(int i=0;i<els.size();i+=2){require(tag==null||els.get(i).getTagName().equals(tag),"Unexpected tree element");require(els.get(i+1).getTagName().equals("hashTree"),"Expected native child tree");}return els;}
    private static void validateElement(Element e){
        String tag=e.getTagName();require(PROPS.containsKey(tag),"Unsupported native test element");
        require(e.getAttribute("testclass").equals(tag)||e.getAttribute("testclass").endsWith("."+tag),"Test class must match native element");
        require(!e.getAttribute("enabled").equalsIgnoreCase("false"),"Disabled elements are not included in this exact-plan profile");
        // Native SaveService uses the XML tag; forbid alternate object mappings and unexpected attributes.
        for(int i=0;i<e.getAttributes().getLength();i++)require(Set.of("testclass","guiclass","testname","enabled").contains(e.getAttributes().item(i).getNodeName()),"Unexpected test element attribute");
        Set<String> seen=new HashSet<>();
        for(Element n:children(e)){
            String key=n.getAttribute("name");require(PROPS.get(tag).contains(key)&&seen.add(key),"Unsupported or duplicate "+tag+" property: "+key);
            if(key.equals("ThreadGroup.main_controller")){require(n.getTagName().equals("elementProp")&&n.getAttribute("elementType").equals("LoopController"),"Unsupported loop controller");Set<String> loopProps=new HashSet<>();for(Element x:children(n)){require(Set.of("LoopController.loops","LoopController.continue_forever").contains(x.getAttribute("name"))&&loopProps.add(x.getAttribute("name")),"Unsupported or duplicate loop property");scalar(x,false);}continue;}
            if(key.equals("TestPlan.user_defined_variables")||key.equals("HTTPsampler.Arguments")){arguments(n,key.equals("TestPlan.user_defined_variables"));continue;}
            if(key.equals("HeaderManager.headers")){headers(n);continue;}
            if(tag.equals("CSVDataSet")&&key.equals("filename")){require(n.getTagName().equals("stringProp")&&children(n).isEmpty()&&n.getAttributes().getLength()==1&&DATA_FILENAME.equals(n.getTextContent()),"CSV filename must use exact managed per-worker data property");continue;}
            if(key.equals("CookieManager.cookies")){require(n.getTagName().equals("collectionProp")&&children(n).isEmpty(),"Recorded/static cookies are not permitted");continue;}
            if(key.equals("Asserion.test_strings")){require(n.getTagName().equals("collectionProp"),"Invalid assertion values");for(Element x:children(n))scalar(x,false);continue;}
            scalar(n,false);
            if(key.equals("TestPlan.user_define_classpath"))require(n.getTextContent().isBlank(),"Custom classpaths are refused");
        }
        if(tag.equals("CSVDataSet")){
            require(DATA_FILENAME.equals(prop(e,"filename",""))&&prop(e,"fileEncoding","").equals("UTF-8")&&prop(e,"delimiter","").equals(",")&&prop(e,"quotedData","").equals("true")&&prop(e,"recycle","").equals("false")&&prop(e,"stopThread","").equals("true")&&prop(e,"shareMode","").equals("shareMode.all")&&prop(e,"ignoreFirstLine","").equals("true"),"CSV must be UTF-8 comma quoted, explicit matching header, all-thread sharing, no recycle and stop on EOF");
            csvVariables(prop(e,"variableNames",""));
        }
        if(tag.equals("CookieManager")){
            require(prop(e,"CookieManager.clearEachIteration","false").equals("true")&&prop(e,"CookieManager.policy","standard").equals("standard")&&Set.of("","org.apache.jmeter.protocol.http.control.HC4CookieHandler").contains(prop(e,"CookieManager.implementation",""))&&!Boolean.parseBoolean(prop(e,"CookieManager.controlledByThreadGroup","false")),"Only empty native per-iteration Cookie Manager allowed");
        }
        if(tag.equals("BoundaryExtractor")){
            require(prop(e,"BoundaryExtractor.refname","").matches("corr_[0-9]{3}")&&prop(e,"BoundaryExtractor.match_number","").equals("1")&&prop(e,"BoundaryExtractor.useHeaders","false").equals("false")&&prop(e,"BoundaryExtractor.lboundary","").matches("name=\"[A-Za-z_][A-Za-z0-9_]{0,63}\" value=\"")&&prop(e,"BoundaryExtractor.rboundary","").equals("\"")&&prop(e,"BoundaryExtractor.default","").equals("MCP_CORRELATION_NOT_FOUND"),"Only exact generated hidden-input boundary extractor allowed");
        }
        if(tag.equals("RegexExtractor")){
            String regex=prop(e,"RegexExtractor.regex","");int delim=regex.indexOf(":",6);String header=regex.startsWith("(?mi)^")&&delim>6?regex.substring(6,delim):"";
            require(HarCorrelation.customHeader(header)&&regex.equals(HarCorrelation.headerRegex(header))&&prop(e,"RegexExtractor.refname","").matches("corr_[0-9]{3}")&&prop(e,"RegexExtractor.match_number","").equals("1")&&prop(e,"RegexExtractor.useHeaders","").equals("true")&&prop(e,"RegexExtractor.template","").equals("$1$")&&prop(e,"RegexExtractor.default","").equals("MCP_CORRELATION_NOT_FOUND"),"Only exact generated custom response-header extractor allowed");
        }
    }
    private static void scalar(Element n,boolean allowVariables){require(SCALARS.contains(n.getTagName())&&children(n).isEmpty(),"Unsupported property type");require(n.getAttributes().getLength()==1&&n.hasAttribute("name"),"Unexpected scalar attributes");String v=n.getTextContent();require(v.length()<=16384,"Property too large");if(n.getTagName().equals("boolProp"))require(Set.of("true","false").contains(v),"Expected literal boolean");if(allowVariables){String stripped=v.replaceAll("\\$\\{[A-Za-z_][A-Za-z0-9_]*\\}","");require(!stripped.contains("${"),"Only simple correlation variables are allowed");}else require(!v.contains("${"),"JMeter functions or dynamic properties are refused");}
    private static void arguments(Element n,boolean empty){
        require(n.getTagName().equals("elementProp")&&n.getAttribute("elementType").equals("Arguments"),"Expected native arguments");
        var c=children(n);require(c.size()==1&&c.get(0).getTagName().equals("collectionProp")&&c.get(0).getAttribute("name").equals("Arguments.arguments"),"Expected arguments collection");
        if(empty)require(children(c.get(0)).isEmpty(),"Global variables must be empty in managed profile");
        for(Element x:children(c.get(0))){require(x.getTagName().equals("elementProp")&&x.getAttribute("elementType").equals("HTTPArgument"),"Only HTTP arguments allowed");for(Element v:children(x)){String k=v.getAttribute("name");require(Set.of("Argument.name","Argument.value","Argument.metadata","HTTPArgument.always_encode","HTTPArgument.use_equals").contains(k),"Unsupported argument property");scalar(v,k.equals("Argument.value"));}}
    }
    private static void headers(Element n){
        require(n.getTagName().equals("collectionProp"),"Expected headers collection");Set<String> names=new HashSet<>();
        for(Element x:children(n)){
            require(x.getTagName().equals("elementProp")&&x.getAttribute("elementType").equals("Header"),"Invalid header");
            String name=prop(x,"Header.name","").toLowerCase(Locale.ROOT),value=prop(x,"Header.value","");
            require(names.add(name),"Duplicate header forbidden");
            boolean correlated=HarCorrelation.customHeader(name)&&value.matches("\\$\\{corr_[0-9]{3}\\}");
            require(correlated||Set.of("accept","content-type").contains(name),"Only accept/content-type and exact custom correlation variables allowed");
            for(Element v:children(x)){require(Set.of("Header.name","Header.value").contains(v.getAttribute("name")),"Unsupported header property");scalar(v,correlated&&v.getAttribute("name").equals("Header.value"));}
        }
    }
}
