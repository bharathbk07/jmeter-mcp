package org.qainsights.jmeter.ai.mcpserver;

import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicReference;
import java.security.MessageDigest;
import java.nio.file.*;
import java.util.concurrent.*;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.control.TestFragmentController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jorphan.collections.HashTree;
import org.apache.jmeter.JMeter;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.samplers.*;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.testelement.TestStateListener;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonParser;
import org.qainsights.jmeter.ai.correlation.CorrelationCandidate;
import org.qainsights.jmeter.ai.param.ParameterNames;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.threads.JMeterContextService;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementSaver;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;

/** GUI-owned snapshot and guard. Check and mutate on the same Swing EDT turn. */
final class GuiRevisionGuard {
    static final Set<String> GUARDED = Set.of("add_element","update_element_property","set_property_list","set_structured_property_list",
            "delete_element","toggle_element","move_element","duplicate_element","rename_element","reorder_element","save_plan","open_plan","import_plan_content","parameterize_values","run_test");
    private final String instance = UUID.randomUUID().toString();
    private long revision=1;
    private byte[] lastDigest;
    private String lastFile;
    private boolean lastDirty;
    private final EdtExecutor edt=EdtExecutor.swing();
    private record Scan(String id,long revision,List<CorrelationCandidate> candidates) {}
    private volatile Scan lastScan;
    private static final class Probe {
        private Process process;
        private boolean cancelled;
        synchronized void start(ProcessBuilder builder)throws Exception {
            if(cancelled)throw new CancellationException();
            process=builder.start();
        }
        synchronized Process process(){return process;}
        synchronized boolean cancelled(){return cancelled;}
        synchronized void cancel(){cancelled=true;if(process!=null&&process.isAlive())process.destroyForcibly();}
    }
    private final AtomicReference<Probe> activeProbe=new AtomicReference<>();
    private final ObjectMapper json=new ObjectMapper();

    private RuntimeInfoTool.PlanState capture() throws Exception {
        GuiPackage gui=GuiPackage.getInstance();
        if(gui==null||gui.getTreeModel()==null)return null;
        gui.updateCurrentGui();
        byte[] nativePlan=ElementSaver.serializeTree(gui.getTreeModel().getTestPlan());
        if(nativePlan.length>16*1024*1024)throw new IllegalStateException("GUI plan exceeds revision snapshot bound");
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(nativePlan);
        String file=gui.getTestPlanFile();boolean dirty=gui.isDirty();
        if(lastDigest!=null&&(!Arrays.equals(lastDigest,digest)||!Objects.equals(lastFile,file)||lastDirty!=dirty))revision++;
        lastDigest=digest;lastFile=file;lastDirty=dirty;
        return new RuntimeInfoTool.PlanState(instance,revision,dirty,file!=null&&!file.isBlank());
    }
    RuntimeInfoTool.PlanState state(){
        AtomicReference<RuntimeInfoTool.PlanState> state=new AtomicReference<>();
        edt.run(()->{try{state.set(capture());}catch(Exception ignored){}});
        return state.get();
    }
    ToolRegistry wrap(ToolRegistry input){
        ToolRegistry output=new ToolRegistry();
        for(Tool t:input.getAll()){
            String name=t.getSpec().getName();
            if(name.equals("get_element_schema"))output.register(moduleSchema(t));
            else if(name.equals("get_tree_state"))output.register(snapshot(t));
            else if(GUARDED.contains(name))output.register(guard(t));
            else if(name.equals("find_correlation_candidates"))output.register(correlationScan());
            else if(name.equals("apply_correlation"))output.register(correlationApply());
            else if(name.equals("stop_test"))output.register(stopProbe(t));
            else output.register(t);
        }
        return output;
    }
    private ToolResult requireRevision(Map<String,Object> args,RuntimeInfoTool.PlanState state){
        if(state==null)return ToolResult.error("gui_unavailable","No live GUI plan available.");
        if(!instance.equals(args.get("expected_instance_id")))return ToolResult.error("instance_mismatch","Select the GUI instance again.");
        Object expected=args.get("expected_revision");
        if(!(expected instanceof Integer||expected instanceof Long))return ToolResult.error("invalid_revision","Expected integer revision.");
        if(((Number)expected).longValue()!=state.revision())return ToolResult.error("stale_revision","Refresh and review the current GUI plan.");
        if(activeProbe.get()!=null||TestPlanRunner.hasActiveRun()||JMeterContextService.getNumberOfThreads()>0)
            return ToolResult.error("already_running","Stop the active test or probe first.");
        return null;
    }
    private static ToolSpec.Builder revisionParameters(ToolSpec.Builder builder){
        return builder.addParameter(ToolParameter.builder("expected_instance_id",ParamType.STRING).description("Observed GUI instance ID").required(true).build())
            .addParameter(ToolParameter.builder("expected_revision",ParamType.INTEGER).description("Observed GUI plan revision").required(true).build());
    }
    /** A native JMeter model detached from the GUI; never modify actual parent-sample settings. */
    private static JMeterTreeModel detached(byte[] jmx)throws Exception{
        Path tmp=Files.createTempFile("mcp-gui-probe-", ".jmx");
        try{
            Files.write(tmp,jmx);
            HashTree tree=SaveService.loadTree(tmp.toFile());
            JMeterTreeModel model=new JMeterTreeModel(new Object());
            JMeterTreeNode root=(JMeterTreeNode)model.getRoot();
            root.removeAllChildren();
            addDetached(model,root,tree);
            return model;
        }finally{Files.deleteIfExists(tmp);}
    }
    private static void addDetached(JMeterTreeModel model,JMeterTreeNode parent,HashTree tree){
        for(Object key:tree.list()){
            if(!(key instanceof TestElement element))throw new IllegalArgumentException("Unexpected native test element");
            // The native probe observes individual response samples, not aggregate parent results.
            if(element instanceof TransactionController txn)txn.setGenerateParentSample(false);
            JMeterTreeNode child=new JMeterTreeNode(element,model);
            model.insertNodeInto(child,parent,parent.getChildCount());
            addDetached(model,child,tree.getTree(key));
        }
    }
    private static JMeterTreeNode uniqueHttp(JMeterTreeModel model,String name){
        if(name==null||name.isBlank()||name.contains("/"))return null;
        JMeterTreeNode found=null;
        var nodes=((JMeterTreeNode)model.getRoot()).preorderEnumeration();
        while(nodes.hasMoreElements()){
            JMeterTreeNode node=(JMeterTreeNode)nodes.nextElement();
            if(name.equals(node.getName())){
                if(found!=null||!(node.getTestElement() instanceof HTTPSamplerProxy))return null;
                found=node;
            }
        }
        return found;
    }
    private static Argument exactArgument(JMeterTreeNode node,String key){
        if(node==null)return null;
        HTTPSamplerProxy http=(HTTPSamplerProxy)node.getTestElement();
        if(http.getPostBodyRaw())return null;
        Argument found=null;
        var args=http.getArguments();
        for(int i=0;i<args.getArgumentCount();i++){
            Argument a=args.getArgument(i);
            if(key.equals(a.getName())){
                if(found!=null||a.getValue()==null||a.getValue().isBlank()||a.getValue().contains("${"))return null;
                found=a;
            }
        }
        return found;
    }
    private static String ineligible(JMeterTreeModel model,CorrelationCandidate c){
        if(!"Response Body (JSON)".equals(c.getSourceLocation()))return "notTopLevelJson";
        if(c.getParameterName()==null||!c.getParameterName().matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))return "invalidParameter";
        if(c.getTargetSamplerNames().size()!=1)return "notSingleConsumer";
        var source=uniqueHttp(model,c.getSourceSamplerName());var target=uniqueHttp(model,c.getTargetSamplerNames().get(0));
        if(source==null||target==null||source==target)return "ambiguousSampler";
        if(exactArgument(target,c.getParameterName())==null)return "missingExactArgument";
        if(c.getVariableName()==null||!c.getVariableName().matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))return "invalidVariable";
        if(ParameterNames.used((JMeterTreeNode)model.getRoot()).contains(c.getVariableName()))return "variableAlreadyUsed";
        return null;
    }
    private static boolean eligible(JMeterTreeModel model,CorrelationCandidate c){return ineligible(model,c)==null;}
    private Tool correlationScan(){
        ToolSpec spec=revisionParameters(ToolSpec.builder("find_correlation_candidates").description(
            "Run two approved bounded loopback probes in an isolated JVM on a detached copy of the exact live GUI revision. " +
            "Only native HTTP parent-transaction plans with assertions, configured operator-authorized origin and no CSV/scripts are supported. " +
            "Returns heuristic top-level JSON field to unique query/form argument candidates, without raw captured values.")).build();
        return new Tool(){
            public ToolSpec getSpec(){return spec;}
            public ToolResult execute(Map<String,Object> args){
                lastScan=null;
                AtomicReference<ToolResult> error=new AtomicReference<>();
                AtomicReference<byte[]> source=new AtomicReference<>();
                AtomicReference<RuntimeInfoTool.PlanState> before=new AtomicReference<>();
                Probe probe=new Probe();
                edt.run(()->{
                    try{
                        var current=capture();var invalid=requireRevision(args,current);
                        if(invalid!=null){error.set(invalid);return;}
                        byte[] bytes=ElementSaver.serializeTree(GuiPackage.getInstance().getTreeModel().getTestPlan());
                        // Strict existing managed profile: exact local origin, native-only, literal paths,
                        // bounded timeouts, no scripts, no redirects or embedded downloads.
                        var policy=ManagedPlanPolicy.inspect(bytes,System.getProperty("jmeter.mcp.run.allowed_origin",""));
                        if(policy.csv()!=null||policy.maxRequests()>30)throw new IllegalArgumentException("Probe profile permits at most 30 requests and no CSV.");
                        before.set(current);source.set(bytes);activeProbe.set(probe);
                    }catch(Exception e){error.set(ToolResult.error("probe_policy","GUI probe rejected: review the authorized local native plan. "+(e instanceof IllegalArgumentException?e.getMessage():"Snapshot unavailable.")));}
                });
                if(error.get()!=null)return error.get();
                if(source.get()==null)return ToolResult.error("gui_unavailable","No verified GUI snapshot.");
                Path dir=null;
                try{
                    dir=Files.createTempDirectory("mcp-gui-probe-");
                    Path snapshot=dir.resolve("approved.jmx"), output=dir.resolve("candidates.json");
                    Files.write(snapshot,source.get(),StandardOpenOption.CREATE_NEW);
                    Path home=Path.of(JMeterUtils.getJMeterHome()).toRealPath();
                    Path plugin=Path.of(GuiRevisionGuard.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                    String cp=String.join(System.getProperty("path.separator"),home.resolve("bin/ApacheJMeter.jar").toString(),plugin.toString(),home.resolve("lib/*").toString(),home.resolve("lib/ext/*").toString());
                    Path java=Path.of(System.getProperty("java.home"),"bin","java");
                    if(!Files.isExecutable(java))java=java.resolveSibling("java.exe");
                    String origin=ManagedPlanPolicy.origin(System.getProperty("jmeter.mcp.run.allowed_origin",""));
                    probe.start(new ProcessBuilder(java.toString(),"-Djava.awt.headless=true","-Xms64m","-Xmx384m","-cp",cp,ProbeMain.class.getName(),home.toString(),dir.toString(),origin,ManagedPlanPolicy.hash(source.get()))
                        .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD));
                    Process process=probe.process();
                    if(!process.waitFor(35,TimeUnit.SECONDS)||process.exitValue()!=0||probe.cancelled())throw new IllegalStateException("Probe failed or timed out");
                    if(!Files.isRegularFile(output)||Files.size(output)>131072)throw new IllegalStateException("Probe output unavailable");
                    var report=json.readTree(Files.readString(output));
                    List<CorrelationCandidate> selected=new ArrayList<>();
                    for(var item:report.path("candidates")){
                        CorrelationCandidate c=new CorrelationCandidate();
                        c.setParameterName(item.path("parameter").asText());c.setVariableName(item.path("variable").asText());
                        c.setSourceSamplerName(item.path("sourceSampler").asText());c.setSourceLocation(item.path("sourceLocation").asText());
                        c.addTargetSamplerName(item.path("targetSampler").asText());
                        selected.add(c);
                    }
                    int filtered=report.path("filteredUnsupported").asInt();
                    var diagnostics=report.path("diagnostics");
                    var result=new AtomicReference<ToolResult>();
                    edt.run(()->{
                        try{
                            var after=capture();
                            synchronized(probe){
                            if(probe.cancelled()||after==null||after.revision()!=before.get().revision()){
                                result.set(ToolResult.error("stale_scan","GUI changed during probe; no candidates retained."));return;
                            }
                            String id=UUID.randomUUID().toString();lastScan=new Scan(id,after.revision(),selected);
                            var o=json.createObjectNode().put("scanId",id).put("planRevision",after.revision()).put("instanceId",instance)
                                .put("classification","two_session_differential_requires_fresh_business_replay").put("filteredUnsupported",filtered);
                            o.set("diagnostics",diagnostics);
                            var cs=o.putArray("candidates");
                            for(int i=0;i<selected.size();i++){
                                var c=selected.get(i);var entry=cs.addObject().put("id",Integer.toString(i+1)).put("parameter",c.getParameterName())
                                    .put("variable",c.getVariableName()).put("sourceSampler",c.getSourceSamplerName()).put("sourceLocation",c.getSourceLocation());
                                var targets=entry.putArray("targetSamplers");c.getTargetSamplerNames().forEach(targets::add);
                            }
                            result.set(ToolResult.ok(o.toString()));
                            }
                        }catch(Exception e){result.set(ToolResult.error("gui_state_unavailable","Probe finished but GUI revision could not be verified."));}
                    });
                    return result.get()==null?ToolResult.error("gui_state_unavailable","Probe snapshot unavailable."):result.get();
                }catch(Exception e){return ToolResult.error("probe_failed","Correlation probe failed or was cancelled; no selection retained.");}
                finally{
                    probe.cancel();
                    Process p=probe.process();if(p!=null)try{p.waitFor(5,TimeUnit.SECONDS);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
                    if(dir!=null)try(var paths=Files.walk(dir)){for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}catch(Exception ignored){}
                    activeProbe.compareAndSet(probe,null);
                }
            }
        };
    }
    /** Isolated native engine: compare two sessions and emit metadata only. */
    public static final class ProbeMain {
        public static void main(String[] args)throws Exception{
            if(args.length!=4)throw new IllegalArgumentException("Expected probe arguments");
            var watchdog=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r);t.setDaemon(true);return t;});
            watchdog.schedule(()->System.exit(4),30,TimeUnit.SECONDS);
            Path home=Path.of(args[0]),dir=Path.of(args[1]),plan=dir.resolve("approved.jmx");
            byte[] bytes=ManagedPlanPolicy.read(plan);var review=ManagedPlanPolicy.inspect(bytes,args[2]);
            if(!review.sha256().equals(args[3])||review.csv()!=null||review.maxRequests()>30)throw new IllegalArgumentException("Probe policy mismatch");
            JMeterUtils.setJMeterHome(home.toString());JMeterUtils.loadJMeterProperties(home.resolve("bin/jmeter.properties").toString());JMeterUtils.initLocale();
            FileServer.getFileServer().setBaseForScript(plan.toFile());
            var model1=detached(bytes);var first=replay(model1,review.requests());
            var model2=detached(bytes);var second=replay(model2,review.requests());
            var result=new ObjectMapper().createObjectNode();var candidates=result.putArray("candidates");
            int unchanged=0,ambiguous=0,unmatched=0;
            Set<String> variables=new HashSet<>(ParameterNames.used((JMeterTreeNode)model2.getRoot()));
            for(int i=0;i<second.size();i++){
                Observation consumer=second.get(i);
                var target=uniqueHttp(model2,consumer.label());
                if(target==null)continue;
                HTTPSamplerProxy http=(HTTPSamplerProxy)target.getTestElement();
                var argsList=http.getArguments();
                for(int j=0;j<argsList.getArgumentCount();j++){
                    String key=argsList.getArgument(j).getName();
                    if(key==null||!key.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")||exactArgument(target,key)==null)continue;
                    List<Integer> producers=new ArrayList<>();
                    for(int k=0;k<i;k++)if(second.get(k).fields().containsKey(key))producers.add(k);
                    if(producers.size()!=1){if(producers.size()>1)ambiguous++;continue;}
                    int k=producers.get(0);Observation source=second.get(k),previous=first.get(k);
                    if(!previous.label().equals(source.label())||!first.get(i).label().equals(consumer.label())||!previous.fields().containsKey(key)){unmatched++;continue;}
                    if(Objects.equals(previous.fields().get(key),source.fields().get(key))){unchanged++;continue;}
                    int consumers=0;
                    for(int l=k+1;l<second.size();l++)if(exactArgument(uniqueHttp(model2,second.get(l).label()),key)!=null)consumers++;
                    if(consumers!=1){ambiguous++;continue;}
                    String variable="corr_"+key;
                    if(variable.length()>64||!variables.add(variable)||candidates.size()>=30){ambiguous++;continue;}
                    var c=new CorrelationCandidate();c.setParameterName(key);c.setVariableName(variable);c.setSourceSamplerName(source.label());c.setSourceLocation("Response Body (JSON)");c.addTargetSamplerName(consumer.label());
                    if(!eligible(model2,c)){ambiguous++;continue;}
                    candidates.addObject().put("parameter",key).put("variable",variable).put("sourceSampler",source.label()).put("sourceLocation",c.getSourceLocation()).put("targetSampler",consumer.label());
                }
            }
            result.put("filteredUnsupported",unchanged+ambiguous+unmatched);
            result.putObject("diagnostics").put("firstHttpSamples",first.size()).put("secondHttpSamples",second.size()).put("unchangedValue",unchanged).put("ambiguousOrUnsupported",ambiguous).put("unmatchedAcrossSessions",unmatched);
            Files.writeString(dir.resolve("candidates.json"),result.toString(),StandardOpenOption.CREATE_NEW);
            System.exit(0);
        }
        private record Observation(String label,Map<String,String> fields){}
        private static List<Observation> replay(JMeterTreeModel model,Set<String> expected)throws Exception{
            HashTree tree=JMeter.convertSubTree((org.apache.jorphan.collections.ListedHashTree)model.getTestPlan().clone(),true);
            TestPlanRunner.forceSingleIteration(tree);
            Collector listener=new Collector(expected);
            tree.getTree(tree.getArray()[0]).add(listener);
            StandardJMeterEngine engine=new StandardJMeterEngine();engine.configure(tree);engine.runTest();
            if(!listener.ended.await(13,TimeUnit.SECONDS)){engine.stopTest(true);throw new IllegalStateException("Probe timeout");}
            engine.awaitTermination(java.time.Duration.ofSeconds(2));
            if(listener.observations.size()!=expected.size()||!listener.seen.equals(expected)||listener.invalid)
                throw new IllegalStateException("Incomplete or ambiguous native replay");
            return List.copyOf(listener.observations);
        }
        private static final class Collector extends AbstractTestElement implements SampleListener,TestStateListener,NoThreadClone{
            final Set<String> expected,seen=new HashSet<>();
            final List<Observation> observations=new ArrayList<>();
            final CountDownLatch ended=new CountDownLatch(1);
            final ObjectMapper parser=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            boolean invalid;
            Collector(Set<String> expected){this.expected=expected;setName("Isolated correlation sample collector");}
            public void sampleStarted(SampleEvent e){}
            public void sampleStopped(SampleEvent e){}
            public synchronized void sampleOccurred(SampleEvent e){
                SampleResult sample=e.getResult();String label=sample.getSampleLabel();
                if(!expected.contains(label))return;
                if(!seen.add(label)){invalid=true;return;}
                Map<String,String> fields=new HashMap<>();
                byte[] data=sample.getResponseData();
                if(sample.getResponseCode()!=null&&sample.getContentType()!=null&&sample.getResponseCode().matches("2[0-9][0-9]")&&sample.getContentType().toLowerCase(Locale.ROOT).contains("json")&&data.length<=131072){
                    try{
                        JsonNode body=parser.readTree(data);
                        if(body!=null&&body.isObject())body.fields().forEachRemaining(entry->{
                            String key=entry.getKey();JsonNode val=entry.getValue();
                            if(key.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")&&val.isTextual()&&val.asText().length()>=6&&val.asText().length()<=4096&&!val.asText().contains("${"))fields.put(key,val.asText());
                        });
                    }catch(Exception ignored){}
                }
                observations.add(new Observation(label,Map.copyOf(fields)));
            }
            public void testStarted(){}
            public void testStarted(String host){}
            public void testEnded(){ended.countDown();}
            public void testEnded(String host){testEnded();}
        }
    }
    private Tool correlationApply(){
        ToolSpec spec=revisionParameters(ToolSpec.builder("apply_correlation").description(
            "After native user confirmation, apply one reviewed candidate from the exact latest GUI probe. Creates a native top-level JSON extractor and replaces one unique HTTP argument. No save or replay; fresh business validation required.")
            .addParameter(ToolParameter.builder("scan_id",ParamType.STRING).description("Exact scanId from latest GUI probe").required(true).build())
            .addParameter(ToolParameter.builder("candidate_ids",ParamType.STRING_ARRAY).description("Exactly one reviewed candidate ID").required(true).build())).build();
        return new Tool(){
            public ToolSpec getSpec(){return spec;}
            public ToolResult execute(Map<String,Object> args){
                AtomicReference<ToolResult> result=new AtomicReference<>();
                edt.run(()->{
                    try{
                        var before=capture();var invalid=requireRevision(args,before);
                        if(invalid!=null){result.set(invalid);return;}
                        Scan scan=lastScan;
                        if(scan==null||scan.revision()!=before.revision()||!scan.id().equals(args.get("scan_id"))){
                            result.set(ToolResult.error("stale_scan","Use the exact latest GUI probe and revision; no edit made."));return;
                        }
                        var selected=ApplyCorrelationHandler.selectCandidates(scan.candidates(),false,args.get("candidate_ids"));
                        if(selected.size()!=1){result.set(ToolResult.error("no_selection","Select exactly one reviewed candidate."));return;}
                        var c=selected.get(0);GuiPackage gui=GuiPackage.getInstance();var model=gui.getTreeModel();
                        if(!eligible(model,c)){result.set(ToolResult.error("ambiguous_correlation","Candidate no longer maps to a unique native argument."));return;}
                        var source=uniqueHttp(model,c.getSourceSamplerName());var target=uniqueHttp(model,c.getTargetSamplerNames().get(0));
                        var arg=exactArgument(target,c.getParameterName());String old=arg.getValue();
                        JSONPostProcessor extractor=new JSONPostProcessor();
                        extractor.setName("Correlate "+c.getVariableName());extractor.setProperty(TestElement.TEST_CLASS,JSONPostProcessor.class.getName());
                        extractor.setProperty(TestElement.GUI_CLASS,"org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui");
                        extractor.setScopeParent();extractor.setRefNames(c.getVariableName());extractor.setJsonPathExpressions("$."+c.getParameterName());
                        extractor.setMatchNumbers("1");extractor.setDefaultValues("MCP_CORRELATION_NOT_FOUND");
                        JMeterTreeNode inserted=null;boolean oldDirty=gui.isDirty();
                        lastScan=null; // A selection is single-use, including a failed mutation.
                        try{
                            inserted=model.addComponent(extractor,source);
                            arg.setValue("${"+c.getVariableName()+"}");model.nodeChanged(target);
                            gui.setDirty(true);gui.refreshCurrentGui();
                            var after=capture();
                            if(after==null||after.revision()<=before.revision())throw new IllegalStateException("Native revision not advanced");
                            result.set(ToolResult.ok(json.createObjectNode().put("applied",1).put("validationRequired",true).put("planRevision",after.revision()).toString()));
                        }catch(Exception failure){
                            arg.setValue(old);model.nodeChanged(target);
                            if(inserted!=null)model.removeNodeFromParent(inserted);
                            gui.setDirty(oldDirty);gui.refreshCurrentGui();capture();
                            result.set(ToolResult.error("apply_failed","Native apply failed; original argument restored. Reinspect the plan."));
                        }
                    }catch(IllegalArgumentException e){result.set(ToolResult.error("invalid_candidate_id","Select one valid candidate."));}
                    catch(Exception e){result.set(ToolResult.error("gui_state_unavailable","Could not verify GUI correlation state; reinspect before retry."));}
                });
                return result.get()==null?ToolResult.error("gui_unavailable","No native GUI state."):result.get();
            }
        };
    }
    private Tool stopProbe(Tool original){
        return new Tool(){
            public ToolSpec getSpec(){return original.getSpec();}
            public ToolResult execute(Map<String,Object> args){
                Probe current=activeProbe.get();if(current==null)return original.execute(args);
                synchronized(current){current.cancel();lastScan=null;}return ToolResult.ok("GUI correlation probe cancellation requested.");
            }
        };
    }

    /** Atomically bind the visible tree paths to the revision used to authorize the next edit. */
    private Tool snapshot(Tool nativeTool){
        ToolSpec original=nativeTool.getSpec();
        var builder=ToolSpec.builder(original.getName()).description(original.getDescription()
                +" Set include_revision=true in embedded GUI mode for a JSON snapshot containing tree, instanceId, planRevision, planDirty and associatedFile from the same EDT turn.");
        original.getParameters().forEach(builder::addParameter);
        original.getPreconditions().forEach(builder::addPrecondition);
        builder.addParameter(ToolParameter.builder("include_revision",ParamType.BOOLEAN)
                .description("Return atomic GUI tree and revision as JSON (default false: original text tree).").required(false).build());
        ToolSpec spec=builder.build();
        return new Tool(){
            public ToolSpec getSpec(){return spec;}
            public ToolResult execute(Map<String,Object> args){
                Object requested=args.get("include_revision");
                var cleaned=new HashMap<>(args); cleaned.remove("include_revision");
                if(requested!=null&&!(requested instanceof Boolean))
                    return ToolResult.error("invalid_arguments","include_revision must be boolean.");
                if(!Boolean.TRUE.equals(requested))return nativeTool.execute(cleaned);
                AtomicReference<ToolResult> out=new AtomicReference<>();
                edt.run(()->{
                    try{
                        RuntimeInfoTool.PlanState before=capture();
                        if(before==null){out.set(ToolResult.error("gui_unavailable","No live GUI plan available."));return;}
                        ToolResult tree=nativeTool.execute(cleaned);
                        if(!tree.isSuccess()){out.set(tree);return;}
                        RuntimeInfoTool.PlanState after=capture();
                        if(after==null||after.revision()!=before.revision()){
                            out.set(ToolResult.error("snapshot_changed","GUI changed during snapshot. Refresh before editing."));return;
                        }
                        var json=new ObjectMapper().createObjectNode();
                        json.put("instanceId",after.instanceId());
                        json.put("planRevision",after.revision());
                        json.put("planDirty",after.dirty());
                        json.put("associatedFile",after.associatedFile());
                        json.put("tree",tree.getData());
                        out.set(ToolResult.ok(json.toString()));
                    }catch(Exception e){
                        out.set(ToolResult.error("gui_state_unavailable","GUI tree and revision could not be verified."));
                    }
                });
                return out.get()==null?ToolResult.error("gui_state_unavailable","GUI snapshot unavailable."):out.get();
            }
        };
    }
    private Tool moduleSchema(Tool original){
        return new Tool(){
            public ToolSpec getSpec(){return original.getSpec();}
            public ToolResult execute(Map<String,Object> args){
                Object type=args.get("element_type");
                if("TestFragmentController".equals(type))return ToolResult.ok("TestFragmentController (Test Fragment): parent TestPlan only; name required, no config. Place shared native Transaction Controllers under this fragment.");
                if("SimpleDataWriter".equals(type))return ToolResult.ok("SimpleDataWriter: parent TestPlan or ThreadGroup; config.filename required, a new scoped .jtl file. Native CSV listener records timing/status/label/threadName plus response and assertion messages for native reports; no raw request/response bodies or headers.");
                ToolResult r=original.execute(args);
                if("TransactionController".equals(type)&&r.isSuccess())return ToolResult.ok(r.getData()+"\nGUI also accepts a direct Test Fragment parent for shared Transaction Controllers.");
                if("ModuleController".equals(type)&&r.isSuccess())return ToolResult.ok(r.getData()+"\nGUI native reference: place directly under a ThreadGroup; config.ModuleController.target_id must be an exact Transaction Controller path inside a top-level Test Fragment. No raw node_path, no nested module cycles.");
                return r;
            }
        };
    }
    /** Path matches the native tree's slash-separated display IDs, not an arbitrary search. */
    private static JMeterTreeNode uniquePath(JMeterTreeModel model,String id){
        if(id==null||id.isBlank()||id.length()>512)return null;
        JMeterTreeNode found=null;var nodes=((JMeterTreeNode)model.getRoot()).preorderEnumeration();
        while(nodes.hasMoreElements()){
            JMeterTreeNode node=(JMeterTreeNode)nodes.nextElement();
            var path=node.getPath();if(path.length<2)continue;
            StringJoiner joined=new StringJoiner("/");boolean safe=true;
            for(int i=1;i<path.length;i++){
                String name=((JMeterTreeNode)path[i]).getName();
                if(name.contains("/")){safe=false;break;}
                joined.add(name);
            }
            if(safe&&id.equals(joined.toString())){if(found!=null)return null;found=node;}
        }
        return found;
    }
    private static void configureNative(TestElement element,String name,Class<?> type,String guiClass){
        element.setName(name);element.setProperty(TestElement.TEST_CLASS,type.getName());
        element.setProperty(TestElement.GUI_CLASS,guiClass);element.setEnabled(true);
    }
    private ToolResult addNativeModule(Map<String,Object> args,RuntimeInfoTool.PlanState before)throws Exception{
        String type=Objects.toString(args.get("element_type"),"");
        if(!Set.of("TestFragmentController","ModuleController","SimpleDataWriter","TransactionController").contains(type))return null;
        String name=Objects.toString(args.get("name"),"");if(name.isBlank()||name.length()>128||name.contains("/")||name.chars().anyMatch(c->c<32))return ToolResult.error("invalid_name","Use a unique simple native element name.");
        Object config=args.getOrDefault("config",Map.of());if(!(config instanceof Map<?,?> cfg))return ToolResult.error("invalid_config","Expected config object.");
        GuiPackage gui=GuiPackage.getInstance();var model=gui.getTreeModel();
        var parent=uniquePath(model,Objects.toString(args.get("parent_id"),""));
        if(parent==null)return ToolResult.error("invalid_parent","Choose an exact unique current parent ID.");
        if(type.equals("TransactionController")&&!(parent.getTestElement() instanceof TestFragmentController))return null;
        for(int i=0;i<parent.getChildCount();i++)if(name.equals(((JMeterTreeNode)parent.getChildAt(i)).getName()))return ToolResult.error("duplicate_name","Choose a unique sibling name.");
        TestElement element;JMeterTreeNode reference=null;
        if(type.equals("TestFragmentController")){
            if(!(parent.getTestElement() instanceof TestPlan)||!cfg.isEmpty())return ToolResult.error("invalid_parent","Test Fragment belongs directly under Test Plan with empty config.");
            element=new TestFragmentController();configureNative(element,name,TestFragmentController.class,"org.apache.jmeter.control.gui.TestFragmentControllerGui");
        }else if(type.equals("TransactionController")){
            if(cfg.size()!=1||!Boolean.TRUE.equals(cfg.get("TransactionController.parent")))return ToolResult.error("invalid_shared_transaction","Shared Transaction Controller requires Generate parent sample enabled.");
            var tx=new TransactionController();configureNative(tx,name,TransactionController.class,"org.apache.jmeter.control.gui.TransactionControllerGui");tx.setGenerateParentSample(true);element=tx;
        }else if(type.equals("ModuleController")){
            if(!(parent.getTestElement() instanceof ThreadGroup)||cfg.size()!=1||!(cfg.get("ModuleController.target_id") instanceof String id))return ToolResult.error("invalid_module","Select one exact shared transaction path under a Test Fragment.");
            reference=uniquePath(model,id);
            if(reference==null||!(reference.getTestElement() instanceof TransactionController)
                ||!(reference.getParent() instanceof JMeterTreeNode fragment)||!(fragment.getTestElement() instanceof TestFragmentController)
                ||!(fragment.getParent() instanceof JMeterTreeNode plan)||!(plan.getTestElement() instanceof TestPlan)
                ||!reference.getTestElement().isEnabled())return ToolResult.error("invalid_module","Target must be one enabled direct Transaction Controller under a native Test Fragment.");
            var children=reference.preorderEnumeration();
            while(children.hasMoreElements())if(((JMeterTreeNode)children.nextElement()).getTestElement() instanceof ModuleController)return ToolResult.error("invalid_module","Nested module references are not accepted.");
            element=new ModuleController();configureNative(element,name,ModuleController.class,"org.apache.jmeter.control.gui.ModuleControllerGui");
        }else{
            if(!(parent.getTestElement() instanceof TestPlan||parent.getTestElement() instanceof ThreadGroup)||cfg.size()!=1||!(cfg.get("filename") instanceof String f))return ToolResult.error("invalid_listener","Use filename for a new .jtl within test workspace and a Test Plan/Thread Group parent.");
            Path file=EngineeringTools.path(Map.of("file",f),"file",".jtl",false);
            var nodes=((JMeterTreeNode)model.getRoot()).preorderEnumeration();
            while(nodes.hasMoreElements())if(((JMeterTreeNode)nodes.nextElement()).getTestElement() instanceof ResultCollector rc&&file.toString().equals(rc.getFilename()))return ToolResult.error("duplicate_listener_file","Each listener needs a distinct output file.");
            var collector=new ResultCollector();configureNative(collector,name,ResultCollector.class,"org.apache.jmeter.visualizers.SimpleDataWriter");collector.setFilename(file.toString());
            var sample=new SampleSaveConfiguration(false);sample.setTimestamp(true);sample.setTime(true);sample.setLabel(true);sample.setCode(true);sample.setMessage(true);sample.setDataType(true);sample.setAssertionResultsFailureMessage(true);sample.setSuccess(true);sample.setThreadName(true);sample.setSubresults(true);
            sample.setLatency(true);sample.setConnectTime(true);sample.setBytes(true);sample.setSentBytes(true);sample.setThreadCounts(true);sample.setIdleTime(true);sample.setFieldNames(true);sample.setAsXml(false);sample.setDefaultDelimiter();sample.setDefaultTimeStampFormat();
            collector.setSaveConfig(sample);element=collector;
        }
        JMeterTreeNode added=null;boolean dirty=gui.isDirty();
        try{
            added=model.addComponent(element,parent);
            if(reference!=null){((ModuleController)added.getTestElement()).setSelectedNode(reference);model.nodeChanged(added);}
            gui.setDirty(true);gui.refreshCurrentGui();
            var after=capture();
            if(after==null||after.revision()<=before.revision())throw new IllegalStateException("Revision unchanged");
            return ToolResult.ok("Added native "+type+" "+name+" under "+parent.getName()+"; review and save explicitly.");
        }catch(Exception e){
            if(added!=null)model.removeNodeFromParent(added);
            gui.setDirty(dirty);gui.refreshCurrentGui();capture();
            return ToolResult.error("native_add_failed","Could not add native shared element; reinspect plan.");
        }
    }

    private ToolResult changeScopedWriter(Map<String,Object> args,RuntimeInfoTool.PlanState before)throws Exception{
        if(!"filename".equals(args.get("property")))return null;
        GuiPackage gui=GuiPackage.getInstance();var model=gui.getTreeModel();
        var node=uniquePath(model,Objects.toString(args.get("element_id"),""));
        if(node==null||!(node.getTestElement() instanceof ResultCollector rc)||!"org.apache.jmeter.visualizers.SimpleDataWriter".equals(rc.getPropertyAsString(TestElement.GUI_CLASS)))return null;
        if(!(args.get("value") instanceof String value))return ToolResult.error("invalid_listener","Supply a new scoped .jtl filename.");
        Path target=EngineeringTools.path(Map.of("file",value),"file",".jtl",false);
        var nodes=((JMeterTreeNode)model.getRoot()).preorderEnumeration();
        while(nodes.hasMoreElements()){
            var other=(JMeterTreeNode)nodes.nextElement();
            if(other!=node&&other.getTestElement() instanceof ResultCollector collector&&target.toString().equals(collector.getFilename()))return ToolResult.error("duplicate_listener_file","Each listener needs a distinct output file.");
        }
        String old=rc.getFilename();boolean dirty=gui.isDirty();
        try{
            rc.setFilename(target.toString());model.nodeChanged(node);gui.setDirty(true);gui.refreshCurrentGui();
            var after=capture();if(after==null||after.revision()<=before.revision())throw new IllegalStateException();
            return ToolResult.ok("Scoped CSV filename changed; save explicitly. Previous result files untouched.");
        }catch(Exception ex){
            rc.setFilename(old);model.nodeChanged(node);gui.setDirty(dirty);gui.refreshCurrentGui();capture();
            return ToolResult.error("listener_update_failed","Native listener edit failed; reinspect the plan.");
        }
    }

    private Tool guard(Tool nativeTool){
        ToolSpec original=nativeTool.getSpec();boolean conditional=original.getName().equals("parameterize_values");
        var builder=ToolSpec.builder(original.getName()).description(original.getDescription()+(original.getName().equals("add_element")?" GUI also supports TestFragmentController, ModuleController with config.ModuleController.target_id, and SimpleDataWriter with scoped filename.":"")+" GUI mutation requires current expected_instance_id and expected_revision from get_runtime_info.");
        original.getParameters().forEach(builder::addParameter);original.getPreconditions().forEach(builder::addPrecondition);
        builder.addParameter(ToolParameter.builder("expected_instance_id",ParamType.STRING).description("GUI instance ID").required(!conditional).build());
        builder.addParameter(ToolParameter.builder("expected_revision",ParamType.INTEGER).description("Observed GUI plan revision").required(!conditional).build());
        ToolSpec spec=builder.build();
        return new Tool(){
            public ToolSpec getSpec(){return spec;}
            public ToolResult execute(Map<String,Object> args){
                boolean writes=!conditional||ParameterizeValuesHandler.writesFile(args);
                AtomicReference<ToolResult> out=new AtomicReference<>();
                edt.run(()->{
                    try{
                        RuntimeInfoTool.PlanState before=capture();
                        if(before==null){out.set(ToolResult.error("gui_unavailable","No live GUI plan available."));return;}
                        if(writes){
                            if(!instance.equals(args.get("expected_instance_id"))){out.set(ToolResult.error("instance_mismatch","Select the live GUI instance again."));return;}
                            Object expected=args.get("expected_revision");
                            if(!(expected instanceof Integer||expected instanceof Long)){out.set(ToolResult.error("invalid_revision","Expected integer revision."));return;}
                            if(((Number)expected).longValue()!=before.revision()){out.set(ToolResult.error("stale_revision","GUI plan changed: current revision "+before.revision()+", requested "+expected+". Refresh and review; no edit made."));return;}
                            if(activeProbe.get()!=null||TestPlanRunner.hasActiveRun()||JMeterContextService.getNumberOfThreads()>0){out.set(ToolResult.error("already_running","Stop the running test before editing."));return;}
                        }
                        var cleaned=new HashMap<>(args);cleaned.remove("expected_instance_id");cleaned.remove("expected_revision");
                        ToolResult result=original.getName().equals("add_element")?addNativeModule(cleaned,before):original.getName().equals("update_element_property")?changeScopedWriter(cleaned,before):null;
                        if(result==null&&original.getName().equals("run_test")){
                            var nodes=((JMeterTreeNode)GuiPackage.getInstance().getTreeModel().getRoot()).preorderEnumeration();
                            while(nodes.hasMoreElements()){
                                JMeterTreeNode node=(JMeterTreeNode)nodes.nextElement();TestElement e=node.getTestElement();
                                if(e instanceof ModuleController module&&module.isEnabled()){
                                    List<?> path=module.getNodePath();
                                    if(path==null||path.size()<3){out.set(ToolResult.error("invalid_module","Module target missing; review the shared reference."));return;}
                                    StringJoiner id=new StringJoiner("/");for(int i=1;i<path.size();i++)id.add(path.get(i).toString());
                                    JMeterTreeNode selected=uniquePath(GuiPackage.getInstance().getTreeModel(),id.toString());
                                    if(selected==null||!selected.getTestElement().isEnabled()||selected.getTestElement() instanceof ModuleController){
                                        out.set(ToolResult.error("invalid_module","Module target stale or ambiguous; review the shared reference."));return;
                                    }
                                }
                                if(e instanceof ResultCollector rc && rc.isEnabled() && "org.apache.jmeter.visualizers.SimpleDataWriter".equals(e.getPropertyAsString(TestElement.GUI_CLASS))&&!rc.getFilename().isBlank()){
                                    Path f=Path.of(rc.getFilename());
                                    if(f.isAbsolute()&&Files.exists(f)){out.set(ToolResult.error("listener_output_exists","Choose new CSV listener output filenames before running; do not mix runs."));return;}
                                }
                            }
                        }
                        if(result==null)result=nativeTool.execute(cleaned);
                        if(writes&&result.isSuccess()&&!original.getName().equals("run_test")){
                            RuntimeInfoTool.PlanState after=capture();
                            if(after!=null&&after.revision()==before.revision())revision++;
                        }
                        out.set(result);
                    }catch(Exception e){out.set(ToolResult.error("gui_state_unavailable","GUI state could not be verified. Reinspect the native plan before retrying."));}
                });
                return out.get();
            }
        };
    }
}
