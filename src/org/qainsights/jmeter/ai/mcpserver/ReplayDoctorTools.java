package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.*;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.w3c.dom.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Read-only replay evidence. No requests are made by these tools. */
final class ReplayDoctorTools {
    static final Set<String> READ_TOOLS=Set.of("trace_variable_dependencies","diagnose_replay_failure","validate_correlation_replay");
    private static final Pattern REF=Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]{0,63})}");
    private static final Set<String> EXTRACTORS=Set.of("JSONPostProcessor","RegexExtractor","BoundaryExtractor","XPathExtractor","XPath2Extractor","HtmlExtractor","JSONJMESPathExtractor");
    private record Producer(String variable,String nodeId,String samplerId,String scope,String group,String kind,int order){}
    private record Consumer(String variable,String nodeId,String group,int order,String property){}
    static void register(ToolRegistry r){
        add(r,"trace_variable_dependencies","Identify declared producers, simple variable consumers and candidate ordering/scope relations in a saved JMX. No variable values or execution; dynamic code/conditional paths are uncertain.",a->trace(ScriptDoctorTools.load(a,"plan_file"),Boolean.TRUE.equals(a.get("include_variable_names"))),p("plan_file",ParamType.STRING,true,"Scoped saved JMX"),p("include_variable_names",ParamType.BOOLEAN,false,"Opt in to literal variable identifiers only, not values"));
        add(r,"diagnose_replay_failure","Inspect a completed local CSV JTL without rerunning. Rank first observed failure in each thread and classify HTTP/business failure evidence; no raw response bodies.",a->diagnose(path(a,"jtl_file",".jtl",true),a),p("jtl_file",ParamType.STRING,true,"Completed local CSV JTL"),p("max_failures",ParamType.INTEGER,false,"1..100 first failed-thread rows; default 20"),p("exclude_labels",ParamType.STRING_ARRAY,false,"Exact parent/aggregate labels to exclude"));
        add(r,"validate_correlation_replay","Compare completed baseline and candidate CSV JTL under exact digests and explicit business sample labels. Reports observed matched-label evidence, not causal/fresh-session proof.",a->validateReplay(a),p("baseline_jtl",ParamType.STRING,true,"Baseline completed CSV JTL"),p("baseline_sha256",ParamType.STRING,true,"Exact baseline JTL SHA-256"),p("candidate_jtl",ParamType.STRING,true,"Fresh approved replay CSV JTL"),p("candidate_sha256",ParamType.STRING,true,"Exact candidate JTL SHA-256"),p("required_business_labels",ParamType.STRING_ARRAY,true,"Exact labels of business-asserted requests or transactions"),p("min_samples_per_label",ParamType.INTEGER,true,"1..10000 matched sample minimum per required label"));
    }
    private static void require(boolean condition,String message){if(!condition)throw new IllegalArgumentException(message);}
    private static void names(List<Producer> out,String raw,ScriptDoctorTools.NodeInfo n,String sampler,String group,String type,int order,String delimiter){
        for(String name:raw.split(delimiter))if(name.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")){
            require(out.size()<2000,"Producer limit exceeded");out.add(new Producer(name,n.id(),sampler,n.parent(),group,type,order));
        }
    }
    private static boolean sampler(String type){return type.endsWith("Sampler")||type.equals("HTTPSamplerProxy")||type.endsWith("SamplerProxy");}
    private static boolean inScope(String child,String scope){return scope.isEmpty()||child.equals(scope)||child.startsWith(scope+"/");}
    private static String relation(Producer p,Consumer c){
        if(!p.group.isEmpty()&&!p.group.equals(c.group))return "different_thread_group";
        if(p.kind.equals("config"))return inScope(c.nodeId,p.scope)?"configuration_candidate":"outside_config_scope";
        if(p.samplerId.equals(c.nodeId))return "same_sampler_extractor_after_request";
        if(p.order>=c.order)return "producer_not_before_consumer";
        return "earlier_same_thread_group_candidate";
    }
    private static ObjectNode trace(ScriptDoctorTools.Plan p,boolean reveal){
        var producers=new ArrayList<Producer>();var consumers=new ArrayList<Consumer>();var order=new HashMap<String,Integer>();int i=0;for(String id:p.nodes().keySet())order.put(id,i++);
        int uncertain=0;
        for(var n:p.nodes().values())if(n.enabled()){
            String type=n.type(),g=ScriptDoctorTools.group(p,n);Element e=n.element();
            if(type.startsWith("JSR223")||type.startsWith("BeanShell")||type.equals("IncludeController")||type.equals("ModuleController"))uncertain++;
            if(type.equals("CSVDataSet"))names(producers,ScriptDoctorTools.value(e,"variableNames"),n,"",g,"config",order.get(n.id()),",");
            if(type.equals("Arguments")||type.equals("TestPlan")){
                NodeList a=e.getElementsByTagName("stringProp");for(int k=0;k<a.getLength();k++){Element x=(Element)a.item(k);if(x.getAttribute("name").equals("Argument.name"))names(producers,x.getTextContent(),n,"",g,"config",order.get(n.id()),";");}
            }
            if(EXTRACTORS.contains(type)){
                for(String field:List.of("JSONPostProcessor.referenceNames","RegexExtractor.refname","BoundaryExtractor.refname","XPathExtractor.refname","XPath2Extractor.refname","HtmlExtractor.refname","JSONJMESPathExtractor.referenceName"))
                    names(producers,ScriptDoctorTools.value(e,field),n,n.parent(),g,"extractor",order.get(n.id()),";");
            }
            if(sampler(type)){
                var strings=e.getElementsByTagName("stringProp");
                for(int k=0;k<strings.getLength();k++){
                    Element x=(Element)strings.item(k);var m=REF.matcher(x.getTextContent());
                    while(m.find()){
                        if(m.group(1).startsWith("__")){uncertain++;continue;}
                        require(consumers.size()<500,"Consumer limit exceeded");
                        String key=x.getAttribute("name");consumers.add(new Consumer(m.group(1),n.id(),g,order.get(n.id()),key.matches("[A-Za-z0-9_.-]{1,100}")?key:"redacted_property"));
                    }
                }
            }
        }
        Set<String> vars=new TreeSet<>();producers.forEach(x->vars.add(x.variable));consumers.forEach(x->vars.add(x.variable));require(vars.size()<=512,"Variable cardinality limit exceeded");
        var out=JSON.createObjectNode().put("planSha256",p.sha()).put("variables",vars.size()).put("uncertainDynamicElements",uncertain).put("analysis","static candidates only; loops, functions, conditional paths, inherited config and dynamic scripting require actual replay").put("variableNamesIncluded",reveal);
        var rows=out.putArray("dependencies");int n=0;
        for(String var:vars){
            var row=rows.addObject().put("variableId",String.format("var-%03d",++n));if(reveal)row.put("variableName",var);
            var ps=row.putArray("producers");var match=producers.stream().filter(x->x.variable.equals(var)).toList();for(Producer pr:match)ps.addObject().put("nodeId",pr.nodeId).put("kind",pr.kind).put("threadGroupId",pr.group);
            var cs=row.putArray("consumers");for(Consumer c:consumers.stream().filter(x->x.variable.equals(var)).toList()){
                var consumer=cs.addObject().put("nodeId",c.nodeId).put("property",c.property).put("threadGroupId",c.group);
                var candidates=consumer.putArray("producerCandidates");
                for(Producer pr:match){if(candidates.size()>=10){consumer.put("candidatesTruncated",true);break;}candidates.addObject().put("nodeId",pr.nodeId).put("relation",relation(pr,c));}
                consumer.put("hasPlausibleProducer",match.stream().anyMatch(pr->Set.of("configuration_candidate","earlier_same_thread_group_candidate").contains(relation(pr,c))));
            }
        }
        return out;
    }
    private static String label(String label){return label.matches("[A-Za-z0-9 _.()/-]{1,128}")?label:"redacted_label";}
    private static String failure(Sample s){
        String code=s.code();if(code.equals("401")||code.equals("403"))return "authentication_or_authorization";
        if(code.matches("2[0-9][0-9]"))return "http_success_sample_failed_possible_business_assertion";
        if(code.matches("4[0-9][0-9]"))return "http_client_error";
        if(code.matches("5[0-9][0-9]"))return "http_server_error";return "other_or_non_http_failure";
    }
    private static ObjectNode diagnose(Path file,Map<String,Object> a)throws Exception{
        int cap=a.containsKey("max_failures")?integer(a,"max_failures",1,100):20;Results r=readJtl(file,exclusions(a));
        var failed=r.samples().stream().filter(s->!s.success()).sorted(Comparator.comparingLong(Sample::start)).toList();
        var result=JSON.createObjectNode().put("samples",r.samples().size()).put("failedSamples",failed.size()).put("classification","sample status and HTTP response code only; first observed failure is not proof of root cause");
        var first=result.putArray("firstFailures");Set<String> threads=new HashSet<>();int n=0;
        for(Sample s:failed){
            String thread=s.threadName()==null?"unavailable":s.threadName();
            if(!threads.add(thread))continue;
            if(first.size()<cap)first.addObject().put("threadOrdinal",++n).put("timestampMs",s.start()).put("label",label(s.label())).put("elapsedMs",s.ms()).put("responseCode",s.code()).put("failureClass",failure(s));
        }
        return result.put("failedThreadPopulations",threads.size()).put("threadAttributionAvailable",r.samples().stream().allMatch(s->s.threadName()!=null)).put("truncated",threads.size()>cap);
    }
    private static String digest(Path file)throws Exception{
        var md=java.security.MessageDigest.getInstance("SHA-256");
        try(var in=new java.security.DigestInputStream(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS),md)){long bytes=0;byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))>=0){bytes+=n;require(bytes<=MAX_BYTES,"JTL digest size limit");}}
        return HexFormat.of().formatHex(md.digest());
    }
    private static ObjectNode validateReplay(Map<String,Object> a)throws Exception{
        Path baseline=path(a,"baseline_jtl",".jtl",true),candidate=path(a,"candidate_jtl",".jtl",true);
        require(!baseline.equals(candidate),"Select two independent completed result files");
        String b=digest(baseline),c=digest(candidate);require(b.equals(str(a,"baseline_sha256"))&&c.equals(str(a,"candidate_sha256")),"JTL changed since review");
        Object raw=a.get("required_business_labels");require(raw instanceof List<?> list&&!list.isEmpty()&&list.size()<=100,"Provide 1..100 required business labels");
        Set<String> labels=new LinkedHashSet<>();for(Object obj:(List<?>)raw)require(obj instanceof String s&&!s.isBlank()&&s.length()<=128&&labels.add(s),"Invalid/duplicate business label");
        int min=integer(a,"min_samples_per_label",1,10000);
        Results base=readJtl(baseline,Set.of()),cand=readJtl(candidate,Set.of());
        require(b.equals(digest(baseline))&&c.equals(digest(candidate)),"JTL changed during comparison");
        var out=JSON.createObjectNode().put("baselineSha256",b).put("candidateSha256",c).put("freshnessAndBusinessAssertionCoverage","operator must verify exact approved fresh run, matching inputs and actual business assertions; JTL alone does not prove causation");
        var arr=out.putArray("labels");boolean passed=true,improved=false;
        for(String l:labels){
            var x=base.samples().stream().filter(s->s.label().equals(l)).toList();var y=cand.samples().stream().filter(s->s.label().equals(l)).toList();
            long xf=x.stream().filter(s->!s.success()).count(),yf=y.stream().filter(s->!s.success()).count();
            boolean matched=x.size()==y.size()&&x.size()>=min,pass=matched&&yf==0;passed&=pass;improved|=pass&&xf>0;
            arr.addObject().put("label",label(l)).put("baselineSamples",x.size()).put("candidateSamples",y.size()).put("baselineFailures",xf).put("candidateFailures",yf).put("matchedPopulation",matched).put("candidatePassed",pass);
        }
        return out.put("observedCandidatePassed",passed).put("observedImprovement",passed&&improved).put("candidateOverallFailures",cand.samples().stream().filter(s->!s.success()).count());
    }
}
