package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.samplers.*;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.*;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.util.JMeterUtils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.JSON;

/** Child JVM: stock native engine, plan snapshot, native JTL, and distinct observed sample populations. */
public final class ManagedNativeRun {
    private ManagedNativeRun(){}
    public static void main(String[] args)throws Exception{
        if(args.length!=7)throw new IllegalArgumentException("Expected managed runner arguments");
        Path home=Path.of(args[0]),dir=Path.of(args[1]),planPath=dir.resolve("approved.jmx");
        int duration=Integer.parseInt(args[4]);boolean trace=Boolean.parseBoolean(args[5]);
        byte[] bytes=ManagedPlanPolicy.read(planPath);var review=ManagedPlanPolicy.inspect(bytes,args[2]);
        if(!review.sha256().equals(args[3])||duration<5||duration>120)throw new IllegalArgumentException("Plan digest or run duration rejected");
        JMeterUtils.setJMeterHome(home.toString());JMeterUtils.loadJMeterProperties(home.resolve("bin/jmeter.properties").toString());JMeterUtils.initLocale();
        if(review.csv()!=null){
            Path staged=dir.resolve("data.csv");var parsed=WorkerDataTools.parse(WorkerDataTools.readBytes(staged),true);
            if(!parsed.sha().equals(args[6])||parsed.rows().size()<review.csv().requiredRows()||!Arrays.asList(parsed.header()).equals(review.csv().variables()))throw new IllegalArgumentException("Staged dataset mismatch");
            JMeterUtils.setProperty("mcp.data.file",staged.toString());
        }else if(!args[6].isEmpty())throw new IllegalArgumentException("Unexpected staged dataset");
        JMeterUtils.setProperty("jmeter.save.saveservice.autoflush","true");
        JMeterUtils.setProperty("jmeter.save.saveservice.output_format","csv");
        JMeterUtils.setProperty("jmeter.save.saveservice.print_field_names","true");
        FileServer.getFileServer().setBaseForScript(planPath.toFile());
        var tree=SaveService.loadTree(planPath.toFile());Object root=tree.getArray()[0];
        var collector=new ResultCollector();collector.setName("Managed native results");collector.setFilename(dir.resolve("native.jtl").toString());
        TraceRunCapture capture=trace?new TraceRunCapture():null;if(capture!=null){capture.setName("Managed trace context (opt-in)");tree.getTree(root).add(capture);}
        var listener=new Metrics(review,capture);listener.setName("Managed local population metrics");
        tree.getTree(root).add(collector);tree.getTree(root).add(listener);
        StandardJMeterEngine engine=new StandardJMeterEngine();engine.configure(tree);
        long started=System.nanoTime(),deadline=started+TimeUnit.SECONDS.toNanos(duration);
        boolean cancelled=false,timedOut=false,forced=false;long stopAt=0;
        snapshot(dir,listener.report("starting",started));
        if(Files.exists(dir.resolve("stop"),LinkOption.NOFOLLOW_LINKS)){snapshot(dir,listener.report("cancelled",started));if(capture!=null)capture.write(dir,"cancelled",0);System.exit(0);}
        engine.runTest();
        while(!listener.ended.await(250,TimeUnit.MILLISECONDS)){
            long now=System.nanoTime();
            if(stopAt==0&&(Files.exists(dir.resolve("stop"),LinkOption.NOFOLLOW_LINKS)||now>=deadline)){
                cancelled=Files.exists(dir.resolve("stop"),LinkOption.NOFOLLOW_LINKS);timedOut=!cancelled;stopAt=now;engine.stopTest(false);
            }
            if(stopAt>0&&now-stopAt>TimeUnit.SECONDS.toNanos(5)&&!forced){forced=true;engine.stopTest(true);}
            if(stopAt>0&&now-stopAt>TimeUnit.SECONDS.toNanos(12)){snapshot(dir,listener.report("failed_to_stop",started));if(capture!=null)capture.write(dir,"failed_to_stop",listener.httpCount());System.exit(2);}
            snapshot(dir,listener.report(stopAt>0?"stopping":"running",started));
        }
        // The ResultCollector receives the same native test-ended event. Wait briefly for its close.
        long waitUntil=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(engine.isActive()&&System.nanoTime()<waitUntil)Thread.sleep(50);
        String finalState=cancelled?"cancelled":timedOut?"timed_out":"completed";
        if(!cancelled&&!timedOut&&!listener.complete())finalState="incomplete";
        snapshot(dir,listener.report(finalState,started));if(capture!=null)capture.write(dir,finalState,listener.httpCount());
        System.exit(finalState.equals("incomplete")?3:0);
    }
    private static void snapshot(Path dir,ObjectNode data)throws Exception{
        Path temp=dir.resolve("status.tmp"),current=dir.resolve("status.json");
        Files.writeString(temp,data.toString());Files.move(temp,current,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static final class Metrics extends AbstractTestElement implements SampleListener,TestStateListener,NoThreadClone {
        private record Row(long observedAt,long elapsed,boolean failed) {}
        private final ManagedPlanPolicy.Plan plan;
        private final Set<SampleResult> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        private final List<Row> http=new ArrayList<>(),txns=new ArrayList<>();
        private final CountDownLatch ended=new CountDownLatch(1);
        private int unknown;
        private final TraceRunCapture capture;
        Metrics(ManagedPlanPolicy.Plan plan,TraceRunCapture capture){this.plan=plan;this.capture=capture;}
        synchronized int httpCount(){return http.size();}
        @Override public void sampleStarted(SampleEvent e){}
        @Override public void sampleStopped(SampleEvent e){}
        @Override public synchronized void sampleOccurred(SampleEvent e){observe(e.getResult(),null);}
        private void observe(SampleResult r,SampleResult parent){
            if(r==null)return;
            if(!seen.add(r)){if(capture!=null&&plan.requests().contains(r.getSampleLabel()))capture.associate(r,parent);return;}
            if(seen.size()>5000){unknown++;return;}
            String label=r.getSampleLabel();List<Row> target=plan.requests().contains(label)?http:plan.transactions().contains(label)?txns:null;
            if(target!=null)target.add(new Row(System.nanoTime(),Math.max(0,r.getTime()),!r.isSuccessful()));else unknown++;
            if(capture!=null&&plan.requests().contains(label))capture.observe(r,parent);
            for(SampleResult child:r.getSubResults())observe(child,plan.transactions().contains(label)?r:parent);
        }
        @Override public void testStarted(){}
        @Override public void testStarted(String host){testStarted();}
        @Override public void testEnded(){ended.countDown();}
        @Override public void testEnded(String host){testEnded();}
        synchronized boolean complete(){return unknown==0&&http.size()==plan.maxRequests()&&txns.size()==plan.maxTransactions();}
        synchronized ObjectNode report(String state,long start){
            long now=System.nanoTime();double seconds=Math.max(.001,(now-start)/1e9);
            var counts=JMeterContextService.getThreadCounts();
            var out=JSON.createObjectNode().put("state",state).put("elapsedSeconds",seconds).put("activeThreads",counts.activeThreads).put("startedThreads",counts.startedThreads).put("finishedThreads",counts.finishedThreads).put("unknownSampleEvents",unknown).put("expectedMaxRequests",plan.maxRequests()).put("expectedMaxTransactions",plan.maxTransactions());
            out.set("generatorHealth",RunInvestigationTools.snapshot());out.put("traceCaptureEnabled",capture!=null);if(capture!=null)out.put("traceLinkedHttp",capture.linked());
            out.set("http",population(http,now,seconds));out.set("transactions",population(txns,now,seconds));
            if(state.equals("completed"))out.put("businessPassed",http.stream().noneMatch(Row::failed)&&txns.stream().noneMatch(Row::failed));
            out.put("note","Counts distinct native sample results (including child results emitted with parent transactions). Child observations may lag until a parent finishes; rolling rates use the last five seconds of observed completions, not arrival rate.");
            return out;
        }
        private static ObjectNode population(List<Row> rows,long now,double seconds){
            long recent=rows.stream().filter(x->now-x.observedAt<=TimeUnit.SECONDS.toNanos(5)).count(),errors=rows.stream().filter(Row::failed).count();
            var o=JSON.createObjectNode().put("count",rows.size()).put("errors",errors).put("ratePerSecond",rows.size()/seconds).put("rolling5sPerSecond",recent/Math.min(seconds,5));
            if(rows.isEmpty())return o.putNull("errorPct").putNull("p95Ms").putNull("averageMs");
            long[] sorted=rows.stream().mapToLong(Row::elapsed).sorted().toArray();
            return o.put("errorPct",100.0*errors/rows.size()).put("p95Ms",sorted[(int)Math.ceil(.95*sorted.length)-1]).put("averageMs",Arrays.stream(sorted).average().orElse(0));
        }
    }
}
