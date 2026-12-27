package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.*;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.w3c.dom.Element;
import java.nio.file.Path;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Local CSV preflight and explicitly reviewed closed-workload native drafts. */
final class PopulationTools {
    static final Set<String> READ_TOOLS=Set.of("validate_test_data","preview_population_plan");
    private record Group(String id,double weight,double cycle,int transactions,int users){}
    private record Pop(ScriptDoctorTools.Plan plan,byte[] bytes,String digest,ArrayNode allocation,int users,String basis,int duration){}
    static void register(ToolRegistry r){
        add(r,"validate_test_data","Check scoped UTF-8 CSV header mapping, composite uniqueness, required nonempty fields and expected record capacity without returning values.",PopulationTools::data,
            p("csv_file",ParamType.STRING,true,"Scoped header CSV"),p("required_variables",ParamType.STRING_ARRAY,true,"Required nonblank columns"),p("unique_key_columns",ParamType.STRING_ARRAY,false,"Composite unique identity columns"),p("required_records",ParamType.INTEGER,true,"Required distinct consumable records 1..50000"));
        var plan=p("plan_file",ParamType.STRING,true,"Saved scoped JMX");var sha=p("plan_sha256",ParamType.STRING,true,"Exact digest from validate_plan");
        var basis=p("weight_basis",ParamType.STRING,true,"users or tps; VU weights versus transaction rate weights");
        var groups=p("populations",ParamType.OBJECT_ARRAY,true,"Every enabled native ThreadGroup: node_id, weight_pct, iteration_seconds, think_seconds, pacing_seconds, pacing_mode post_delay/min_cycle, transactions_per_iteration");
        var vu=p("total_users",ParamType.INTEGER,false,"Required for users basis");
        var tps=p("target_tps",ParamType.NUMBER,false,"Required for tps basis");
        var ramp=p("ramp_seconds",ParamType.INTEGER,true,"Native ramp-up seconds, included in duration");
        var duration=p("duration_seconds",ParamType.INTEGER,true,"Native group duration including ramp; 1..86400");
        add(r,"preview_population_plan","Preview exact native closed-model group allocations and digest-bound scheduled ThreadGroup draft. Pacing estimates do not add timers.",a->preview(pop(a)),plan,sha,basis,groups,vu,tps,ramp,duration);
        add(r,"apply_population_plan","Write reviewed population configuration to NEW JMX draft only; no execution. Recheck source and preview digests.",a->{
            Pop q=pop(a);require(q.digest.equals(str(a,"preview_sha256")),"Population preview changed; review again");
            Path out=path(a,"output_jmx",".jmx",false);ScriptDoctorTools.writeNew(out,q.bytes);
            return preview(q).put("outputJmx",workspace().relativize(out).toString()).put("draftCreated",true);
        },plan,sha,basis,groups,vu,tps,ramp,duration,p("preview_sha256",ParamType.STRING,true,"Exact preview draft digest"),p("output_jmx",ParamType.STRING,true,"New output JMX"));
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    private static List<String> names(Map<String,Object>a,String key,boolean optional){
        Object raw=a.get(key);if(raw==null&&optional)return List.of();require(raw instanceof List<?> list&&!list.isEmpty()&&list.size()<=128,"Invalid "+key);
        var out=new LinkedHashSet<String>();for(Object o:(List<?>)raw)require(o instanceof String s&&s.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")&&out.add(s),"Invalid or duplicate column name");return List.copyOf(out);
    }
    private static ObjectNode data(Map<String,Object> a)throws Exception{
        var d=WorkerDataTools.parse(WorkerDataTools.readBytes(path(a,"csv_file",".csv",true)),true);
        int required=integer(a,"required_records",1,50000);List<String> need=names(a,"required_variables",false),keys=names(a,"unique_key_columns",true),header=Arrays.asList(d.header());
        List<String> missing=new ArrayList<>();for(String name:need)if(!header.contains(name))missing.add(name);for(String name:keys)if(!header.contains(name)&&!missing.contains(name))missing.add(name);
        int blanks=0,duplicates=0,usable=0;
        if(missing.isEmpty()){
            Set<List<String>> seen=new HashSet<>();
            for(String[] row:d.rows()){
                boolean blank=false;for(String name:need)if(row[header.indexOf(name)].isBlank())blank=true;
                List<String> key=new ArrayList<>();for(String name:keys){String v=row[header.indexOf(name)];if(v.isBlank())blank=true;key.add(v);}
                if(blank){blanks++;continue;}
                if(!keys.isEmpty()&&!seen.add(List.copyOf(key))){duplicates++;continue;}
                usable++;
            }
        }
        var result=JSON.createObjectNode().put("sourceSha256",d.sha()).put("dataRecords",d.rows().size()).put("columns",d.columns()).put("requiredRecords",required).put("usableRecords",usable)
            .put("blankRequiredRows",blanks).put("duplicateIdentityRows",duplicates).put("duplicateFullRows",d.duplicateRows()).put("insufficientRecords",usable<required)
            .put("passed",missing.isEmpty()&&usable>=required&&blanks==0&&duplicates==0).put("identityUniquenessChecked",!keys.isEmpty());
        var m=result.putArray("missingVariables");missing.forEach(m::add);return result;
    }
    private static double decimal(Map<?,?>m,String key,double lo,double hi){Object raw=m.get(key);require(raw instanceof Number,"Expected numeric "+key);double v=((Number)raw).doubleValue();require(Double.isFinite(v)&&v>=lo&&v<=hi,"Invalid "+key);return v;}
    private static int exactInt(Map<?,?>m,String key,int lo,int hi){double d=decimal(m,key,lo,hi);require(d==Math.rint(d),"Expected integral "+key);return (int)d;}
    private static String literal(Map<?,?>m,String key){Object raw=m.get(key);require(raw instanceof String s&&!s.isBlank()&&s.length()<=128,"Invalid "+key);return (String)raw;}
    private static Pop pop(Map<String,Object> a)throws Exception{
        var plan=ScriptDoctorTools.load(a,"plan_file");require(plan.sha().equals(str(a,"plan_sha256")),"Plan changed since review");
        int ramp=integer(a,"ramp_seconds",0,86400),duration=integer(a,"duration_seconds",1,86400);require(ramp<duration,"Duration must exceed ramp; native duration includes ramp");
        String basis=str(a,"weight_basis");require(Set.of("users","tps").contains(basis),"Select users or tps basis");
        double target=0;int total=0;
        if(basis.equals("users")){require(!a.containsKey("target_tps"),"Use only total_users for users basis");total=integer(a,"total_users",1,10000);}
        else{require(!a.containsKey("total_users"),"Use only target_tps for tps basis");target=num(a,"target_tps",0.001,10000);}
        Object raw=a.get("populations");require(raw instanceof List<?> list&&!list.isEmpty()&&list.size()<=100,"Provide 1..100 populations");var list=(List<?>)raw;
        var groups=new ArrayList<Group>();Set<String> active=new LinkedHashSet<>();for(var n:plan.nodes().values())if(n.enabled()&&n.type().endsWith("ThreadGroup")){
            require(n.type().equals("ThreadGroup"),"Only enabled native standard ThreadGroups supported");active.add(n.id());
        }
        Set<String> selected=new LinkedHashSet<>();double sum=0;
        for(Object obj:list){
            require(obj instanceof Map<?,?>,"Population object required");var m=(Map<?,?>)obj;
            require(m.keySet().equals(Set.of("node_id","weight_pct","iteration_seconds","think_seconds","pacing_seconds","pacing_mode","transactions_per_iteration")),"Unexpected or missing population fields");
            String id=literal(m,"node_id");require(active.contains(id)&&selected.add(id),"Unknown, duplicate or disabled group");
            double w=decimal(m,"weight_pct",0.001,100);sum+=w;
            double iter=decimal(m,"iteration_seconds",0.001,3600),think=decimal(m,"think_seconds",0,3600),pace=decimal(m,"pacing_seconds",0,3600);
            String mode=literal(m,"pacing_mode");require(Set.of("post_delay","min_cycle").contains(mode),"Unknown pacing mode");double cycle=mode.equals("post_delay")?iter+think+pace:Math.max(iter+think,pace);
            groups.add(new Group(id,w,cycle,exactInt(m,"transactions_per_iteration",1,1000),0));
        }
        require(selected.equals(active),"Every enabled ThreadGroup must be reviewed exactly once");require(Math.abs(sum-100)<0.00001,"Population weights must sum to 100");
        int[] assigned=new int[groups.size()];
        if(basis.equals("users")){
            record Remainder(int index,double fraction){}
            var remainders=new ArrayList<Remainder>();int allocated=0;
            for(int i=0;i<groups.size();i++){double exact=total*groups.get(i).weight/100;assigned[i]=(int)Math.floor(exact);allocated+=assigned[i];remainders.add(new Remainder(i,exact-assigned[i]));}
            remainders.sort(Comparator.comparingDouble(Remainder::fraction).reversed().thenComparingInt(Remainder::index));
            for(int i=0;i<total-allocated;i++)assigned[remainders.get(i).index]++;
        }else{
            long allocated=0;for(int i=0;i<groups.size();i++){Group g=groups.get(i);double users=Math.ceil(target*g.weight/100*g.cycle/g.transactions);require(users<=10000,"Population exceeds draft safety bound");assigned[i]=(int)users;allocated+=assigned[i];}
            require(allocated<=10000,"Aggregate users exceed draft safety bound");total=(int)allocated;
        }
        var allocation=JSON.createArrayNode();
        for(int i=0;i<groups.size();i++){
            Group g=groups.get(i);int users=assigned[i];require(users>=1,"A group rounded to zero users; use a higher aggregate or adjust weights");
            Element e=plan.nodes().get(g.id).element();Element loop=ScriptDoctorTools.prop(e,"ThreadGroup.main_controller");require(loop!=null&&loop.getAttribute("elementType").equals("LoopController"),"Expected native LoopController configuration");
            ScriptDoctorTools.setProperty(e,"ThreadGroup.num_threads",String.valueOf(users),"intProp");ScriptDoctorTools.setProperty(e,"ThreadGroup.ramp_time",String.valueOf(ramp),"intProp");ScriptDoctorTools.setProperty(e,"ThreadGroup.scheduler","true","boolProp");ScriptDoctorTools.setProperty(e,"ThreadGroup.duration",String.valueOf(duration),"stringProp");ScriptDoctorTools.setProperty(e,"ThreadGroup.delay","0","stringProp");
            ScriptDoctorTools.setProperty(loop,"LoopController.loops","-1","stringProp");ScriptDoctorTools.setProperty(loop,"LoopController.continue_forever","true","boolProp");
            allocation.addObject().put("nodeId",g.id).put("weightPct",g.weight).put("users",users).put("cycleSeconds",g.cycle).put("transactionsPerIteration",g.transactions).put("estimatedSteadyTps",users*g.transactions/g.cycle);
        }
        byte[] bytes=ScriptDoctorTools.serializeNode(plan.document());String digest=ScriptDoctorTools.parse(bytes).sha();
        return new Pop(plan,bytes,digest,allocation,total,basis,duration);
    }
    private static ObjectNode preview(Pop p){var out=JSON.createObjectNode().put("sourceSha256",p.plan.sha()).put("previewSha256",p.digest).put("aggregateUsers",p.users).put("weightBasis",p.basis).put("nativeDurationSeconds",p.duration).put("pacingModel","closed, steady-state estimates only; native duration includes ramp-up; existing timers not modified").put("executionPerformed",false);out.set("populations",p.allocation);return out;}
}
