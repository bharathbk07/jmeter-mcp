package org.qainsights.jmeter.ai.mcpserver;

import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicReference;
import java.security.MessageDigest;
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
            "delete_element","toggle_element","move_element","duplicate_element","rename_element","reorder_element","save_plan","open_plan","import_plan_content","parameterize_values");
    private final String instance = UUID.randomUUID().toString();
    private long revision=1;
    private byte[] lastDigest;
    private String lastFile;
    private boolean lastDirty;
    private final EdtExecutor edt=EdtExecutor.swing();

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
            if(name.equals("get_tree_state"))output.register(snapshot(t));
            else if(GUARDED.contains(name))output.register(guard(t));
            else if(name.equals("apply_correlation"))output.register(new Tool(){
                public ToolSpec getSpec(){return ToolSpec.builder(name).description("GUI apply is disabled until the native correlation scan is session-bound. Use the reviewable multi-session HAR analyzer or guarded standalone mode.").build();}
                public ToolResult execute(Map<String,Object> args){return ToolResult.error("unsupported_gui_apply","GUI correlation apply is not qualified; no change made.");}
            });
            else output.register(t);
        }
        return output;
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
    private Tool guard(Tool nativeTool){
        ToolSpec original=nativeTool.getSpec();boolean conditional=original.getName().equals("parameterize_values");
        var builder=ToolSpec.builder(original.getName()).description(original.getDescription()+" GUI mutation requires current expected_instance_id and expected_revision from get_runtime_info.");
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
                            if(TestPlanRunner.hasActiveRun()||JMeterContextService.getNumberOfThreads()>0){out.set(ToolResult.error("already_running","Stop the running test before editing."));return;}
                        }
                        var cleaned=new HashMap<>(args);cleaned.remove("expected_instance_id");cleaned.remove("expected_revision");
                        ToolResult result=nativeTool.execute(cleaned);
                        if(writes&&result.isSuccess()){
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
