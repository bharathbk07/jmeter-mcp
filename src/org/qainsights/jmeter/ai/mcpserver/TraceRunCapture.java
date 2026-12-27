package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.threads.JMeterContextService;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.JSON;

/** Opt-in trace propagation for the bounded native child only. No raw headers or bodies retained. */
final class TraceRunCapture extends AbstractTestElement implements PreProcessor,NoThreadClone {
    private static final Pattern HEADER=Pattern.compile("(?mi)^traceparent:[ \\t]*00-([0-9a-f]{32})-([0-9a-f]{16})-01[ \\t]*\\r?$");
    private final SecureRandom random=new SecureRandom();
    private final Map<String,String> generated=new ConcurrentHashMap<>();
    private final LinkedHashMap<String,ObjectNode> links=new LinkedHashMap<>();
    private int missing;
    @Override public void process(){
        if(!(JMeterContextService.getContext().getCurrentSampler() instanceof HTTPSamplerBase sampler))return;
        String trace,span;
        do{trace=randomId(16);span=randomId(8);}while(generated.putIfAbsent(trace,span)!=null);
        if(generated.size()>2000)throw new IllegalStateException("Trace capture bound exceeded");
        HeaderManager manager=sampler.getHeaderManager();
        if(manager==null){manager=new HeaderManager();sampler.setHeaderManager(manager);}
        // The approved managed profile forbids user-provided traceparent; remove only our prior iteration value.
        manager.removeHeaderNamed("traceparent");
        manager.add(new Header("traceparent","00-"+trace+"-"+span+"-01"));
    }
    private String randomId(int bytes){
        byte[] b=new byte[bytes];String out;do{random.nextBytes(b);out=HexFormat.of().formatHex(b);}while(out.matches("0+"));return out;
    }
    synchronized void observe(SampleResult sample,SampleResult parent){
        String request=sample.getRequestHeaders();var m=HEADER.matcher(request==null?"":request);
        if(!m.find()){missing++;return;}
        String trace=m.group(1),client=m.group(2);if(m.find()||!client.equals(generated.get(trace))||links.containsKey(trace)){missing++;return;}
        String code=sample.getResponseCode();
        var row=JSON.createObjectNode().put("traceId",trace).put("clientSpanId",client).put("label",sample.getSampleLabel()).put("startMs",sample.getStartTime()).put("durationMs",Math.max(0,sample.getTime())).put("success",sample.isSuccessful()).put("responseCode",code!=null&&code.matches("[0-9]{3}")?code:"non_http");
        addParent(row,parent);links.put(trace,row);
    }
    synchronized void associate(SampleResult sample,SampleResult parent){
        if(parent==null)return;String request=sample.getRequestHeaders();var m=HEADER.matcher(request==null?"":request);
        if(m.find()){ObjectNode row=links.get(m.group(1));if(row!=null)addParent(row,parent);}
    }
    private static void addParent(ObjectNode row,SampleResult parent){
        if(parent!=null)row.put("transactionLabel",parent.getSampleLabel()).put("transactionStartMs",parent.getStartTime()).put("transactionDurationMs",Math.max(0,parent.getTime())).put("transactionSuccess",parent.isSuccessful());
    }
    synchronized int linked(){return links.size();}
    synchronized void write(Path dir,String state,int observed)throws Exception{
        var doc=JSON.createObjectNode().put("schema","jmeter-mcp-trace-links-v1").put("runState",state).put("sampledRequested",true).put("traceContextGenerated",generated.size()).put("observedHttpCount",observed).put("linkedHttpCount",links.size()).put("missingTraceHeaders",missing).put("note","Only actual native request results with a matching generated traceparent are linked. Backend tracing and sampling are not guaranteed.");
        var list=doc.putArray("links");links.values().forEach(list::add);
        Path tmp=dir.resolve("trace-links.tmp"),target=dir.resolve("trace-links.json");
        Files.writeString(tmp,doc.toString(),StandardOpenOption.CREATE_NEW);Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
}
