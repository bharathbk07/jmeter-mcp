package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.w3c.dom.Element;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Reviewed native controller/worker templates and offline inventory verification.
 * Actual execution uses the existing single controller-owned local TLS DistributedTools.
 * No arbitrary host scan, login, SSH, remote operation, or certificate/password creation here.
 */
final class ClusterConfigurationTools {
    static final Set<String> READ_TOOLS=Set.of("preview_cluster_configuration","verify_cluster_workers","preview_cluster_run");
    private record Worker(String id,String host,int registry,int engine,String inventory,String data){}
    private record Group(String nodeId,String key,int total){}
    private record Reviewed(ObjectNode manifest,String digest,byte[] plan){}
    static void register(ToolRegistry r){
        var plan=p("plan_file",ParamType.STRING,true,"Saved scoped JMX containing enabled standard native Thread Groups");
        var sha=p("plan_sha256",ParamType.STRING,true,"Exact source JMX digest");
        var controller=p("controller_host",ParamType.STRING,true,"Explicit advertised private controller hostname or IPv4 (template only)");
        var callback=p("callback_base_port",ParamType.INTEGER,true,"Controller callback base port; reserves 3 consecutive ports");
        var workers=p("workers",ParamType.OBJECT_ARRAY,true,"1..20 individually declared worker objects: worker_id, host, registry_port, engine_port, plugin_sha256, optional data_sha256");
        var groups=p("populations",ParamType.OBJECT_ARRAY,true,"All enabled native groups: node_id, group_id (safe simple identifier), aggregate_users");
        add(r,"preview_cluster_configuration","Review exact saved JMX, native RMI controller/worker TLS topology and aggregate per-group allocation; no network scan or files written.",a->review(a).manifest,plan,sha,controller,callback,workers,groups);
        add(r,"generate_cluster_configuration","Create a new private native controller/worker configuration template bundle and parameterized JMX from exact reviewed cluster digest. No keys, passwords, remote connections or execution.",a->generate(a),plan,sha,controller,callback,workers,groups,p("configuration_sha256",ParamType.STRING,true,"Exact preview configuration digest"),p("output_dir",ParamType.STRING,true,"New workspace-relative directory"));
        add(r,"verify_cluster_workers","Compare a generated cluster manifest with measured local inventories exported by each authorized worker; offline only, not TLS/network verification.",ClusterConfigurationTools::verify,p("cluster_manifest",ParamType.STRING,true,"Scoped generated cluster-manifest.json"),p("observed_inventory",ParamType.STRING,true,"Scoped JSON with workers array of measured inventory objects"),p("configuration_sha256",ParamType.STRING,true,"Exact reviewed configuration digest"));
    }
    private static void require(boolean yes,String message){if(!yes)throw new IllegalArgumentException(message);}
    private static String text(Map<?,?>m,String k){Object x=m.get(k);require(x instanceof String s&&!s.isBlank()&&s.length()<=253,"Invalid "+k);return (String)x;}
    private static int num(Map<?,?>m,String key,int min,int max){Object x=m.get(key);require(x instanceof Number,"Missing numeric "+key);double d=((Number)x).doubleValue();require(Double.isFinite(d)&&d==Math.rint(d)&&d>=min&&d<=max,"Invalid "+key);return (int)d;}
    private static String identifier(String s){require(s.matches("[A-Za-z][A-Za-z0-9_-]{0,31}"),"Use a simple identifier");return s;}
    private static String host(String s){require(s.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")&&!s.contains("..")&&!s.equals("0.0.0.0")&&!s.endsWith("."),"Use explicit IPv4 or DNS hostname, not wildcard or URL");return s.toLowerCase(Locale.ROOT);}
    private static String digest(String s){require(s.matches("[0-9a-f]{64}"),"Expected SHA-256 fingerprint");return s;}
    private static List<?> list(Map<String,Object>a,String key,int max){Object o=a.get(key);require(o instanceof List<?> l&&!l.isEmpty()&&l.size()<=max,"Invalid "+key);return (List<?>)o;}
    private static Reviewed review(Map<String,Object>a)throws Exception{
        var plan=ScriptDoctorTools.load(a,"plan_file");require(plan.sha().equals(str(a,"plan_sha256")),"Plan changed since review");
        String ch=host(str(a,"controller_host"));int callback=integer(a,"callback_base_port",1024,65533);
        var workers=new ArrayList<Worker>();Set<String> ids=new HashSet<>(),endpoints=new HashSet<>();
        for(int port=callback;port<=callback+2;port++)endpoints.add(ch+":"+port);
        for(Object row:list(a,"workers",20)){
            require(row instanceof Map<?,?>,"Worker object required");var m=(Map<?,?>)row;
            require(Set.of("worker_id","host","registry_port","engine_port","plugin_sha256","data_sha256").containsAll(m.keySet()),"Unknown worker field");
            String id=identifier(text(m,"worker_id")),h=host(text(m,"host"));
            int registry=num(m,"registry_port",1024,65535),engine=num(m,"engine_port",1024,65535);
            require(ids.add(id)&&!id.equalsIgnoreCase("controller")&&endpoints.add(h+":"+registry)&&endpoints.add(h+":"+engine),"Duplicate worker ID or colliding declared endpoint");
            workers.add(new Worker(id,h,registry,engine,digest(text(m,"plugin_sha256")),m.containsKey("data_sha256")?digest(text(m,"data_sha256")):""));
        }
        Set<String> seen=new HashSet<>(),keys=new HashSet<>(),enabled=new LinkedHashSet<>();
        for(var n:plan.nodes().values())if(n.enabled()&&n.type().endsWith("ThreadGroup")){require(n.type().equals("ThreadGroup"),"Only standard native ThreadGroups are supported");enabled.add(n.id());}
        var groups=new ArrayList<Group>();int aggregate=0;
        for(Object row:list(a,"populations",100)){
            require(row instanceof Map<?,?>,"Population object required");var m=(Map<?,?>)row;require(m.keySet().equals(Set.of("node_id","group_id","aggregate_users")),"Unexpected population field");
            String id=text(m,"node_id"),key=identifier(text(m,"group_id"));int total=num(m,"aggregate_users",workers.size(),100000);
            require(enabled.contains(id)&&seen.add(id)&&keys.add(key),"Unknown/duplicate/disabled group");aggregate=Math.addExact(aggregate,total);require(aggregate<=100000,"Aggregate template bound 100,000 users");
            groups.add(new Group(id,key,total));
            // Native RMI sends the entire same JMX to each worker. Each worker must define its own group count.
            Element e=plan.nodes().get(id).element();ScriptDoctorTools.setProperty(e,"ThreadGroup.num_threads","$"+"{__P(mcp.population."+key+".threads,0)}","stringProp");
        }
        require(seen.equals(enabled),"Review every enabled standard group exactly once");
        byte[] drafted=ScriptDoctorTools.serializeNode(plan.document());String planDigest=ScriptDoctorTools.parse(drafted).sha();
        var manifest=JSON.createObjectNode().put("schema","mcp-cluster-config-v1").put("sourcePlanSha256",plan.sha()).put("parameterizedPlanSha256",planDigest).put("aggregateUsers",aggregate).put("mode","reviewed_templates_only").put("tlsRequired",true).put("networkVerified",false);
        manifest.putObject("controller").put("host",ch).put("callbackBasePort",callback);
        var grp=manifest.putArray("populations");for(Group g:groups)grp.addObject().put("nodeId",g.nodeId).put("groupId",g.key).put("aggregateUsers",g.total);
        var arr=manifest.putArray("workers");
        for(int i=0;i<workers.size();i++){
            Worker w=workers.get(i);var o=arr.addObject().put("workerId",w.id).put("host",w.host).put("registryPort",w.registry).put("enginePort",w.engine).put("expectedPluginInventorySha256",w.inventory);if(!w.data.isEmpty())o.put("expectedDataSha256",w.data);
            int workerTotal=0;var counts=o.putObject("populationThreads");for(Group g:groups){int count=g.total/workers.size()+(i<g.total%workers.size()?1:0);counts.put(g.key,count);workerTotal+=count;}
            o.put("aggregateWorkerUsers",workerTotal);
        }
        manifest.put("note","Topology/configuration only. Verify advertised host routing and mutual TLS on authorized machines before native remote start. No network or credentials touched. Per-worker group counts replace full-plan multiplication.");
        String configDigest=ManagedPlanPolicy.hash(JSON.writeValueAsBytes(manifest));manifest.put("configurationSha256",configDigest);
        return new Reviewed(manifest,configDigest,drafted);
    }
    private static String tls(){
        return "# TEMPLATE ONLY: set owner-private per-machine keystore/truststore passwords in local protected properties before use.\nserver.rmi.ssl.disable=false\nserver.rmi.ssl.keystore.type=PKCS12\nserver.rmi.ssl.keystore.file=rmi-keystore.p12\nserver.rmi.ssl.keystore.alias=rmi\nserver.rmi.ssl.truststore.type=PKCS12\nserver.rmi.ssl.truststore.file=rmi-truststore.p12\n";
    }
    private static void write(Path p,String s)throws Exception{ScriptDoctorTools.writeNew(p,s.getBytes(StandardCharsets.UTF_8));}
    private static ObjectNode generate(Map<String,Object>a)throws Exception{
        Reviewed r=review(a);require(r.digest.equals(str(a,"configuration_sha256")),"Configuration preview changed");
        Path dir=path(a,"output_dir","",false);
        if(Files.getFileStore(dir.getParent()).supportsFileAttributeView("posix"))Files.createDirectory(dir,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));else Files.createDirectory(dir);
        StringJoiner remote=new StringJoiner(",");for(JsonNode w:r.manifest.path("workers"))remote.add(w.path("host").asText()+":"+w.path("registryPort").asInt());
        String ch=r.manifest.path("controller").path("host").asText();int base=r.manifest.path("controller").path("callbackBasePort").asInt();
        write(dir.resolve("controller.properties"),tls()+"remote_hosts="+remote+"\nclient.rmi.localport="+base+"\nclient.continue_on_fail=false\nclient.tries=1\nmode=StrippedBatch\n");
        write(dir.resolve("controller-jvm.txt"),"-Djava.rmi.server.hostname="+ch+"\n");
        for(JsonNode w:r.manifest.path("workers")){
            String id=w.path("workerId").asText();StringBuilder props=new StringBuilder(tls()).append("server_port=").append(w.path("registryPort").asInt()).append("\nserver.rmi.localport=").append(w.path("enginePort").asInt()).append("\n");
            w.path("populationThreads").fields().forEachRemaining(e->props.append("mcp.population.").append(e.getKey()).append(".threads=").append(e.getValue().asInt()).append("\n"));
            write(dir.resolve(id+".properties"),props.toString());write(dir.resolve(id+"-jvm.txt"),"-Djava.rmi.server.hostname="+w.path("host").asText()+"\n");
        }
        ScriptDoctorTools.writeNew(dir.resolve("cluster-plan.jmx"),r.plan);write(dir.resolve("cluster-manifest.json"),r.manifest.toPrettyString()+"\n");
        write(dir.resolve("README.txt"),"Native JMeter controller + workers TEMPLATE only. No worker MCP required. Install stock JMeter 5.6.3 and Java 21 on each authorized worker. Configure mutual TLS with operator-owned private keystores/truststores and passwords outside this bundle; verify advertised hostname, registry/engine ports and 3 controller callbacks. Keep passwords out of source control. Apply only that worker's properties and JVM hostname. The same cluster-plan.jmx reads worker-local mcp.population.*.threads; review local CSV staging and exact inventories. Do not run on a public network or against an unauthorized target. Generated bundle is not confirmation of actual host reachability. Current live MCP execution is bounded local TLS, remote independent orchestration remains unqualified.\n");
        return r.manifest.put("outputDir",workspace().relativize(dir).toString()).put("bundleCreated",true);
    }
    private static ObjectNode verify(Map<String,Object>a)throws Exception{
        JsonNode raw=jsonFile(a,"cluster_manifest",".json"),observed=jsonFile(a,"observed_inventory",".json");require(raw.isObject()&&"mcp-cluster-config-v1".equals(raw.path("schema").asText()),"Expected generated manifest");
        ObjectNode manifest=((ObjectNode)raw).deepCopy();String expected=manifest.remove("configurationSha256").asText();require(expected.equals(str(a,"configuration_sha256"))&&expected.equals(ManagedPlanPolicy.hash(JSON.writeValueAsBytes(manifest))),"Configuration manifest changed");
        var workers=manifest.path("workers");var obs=observed.path("workers");require(workers.isArray()&&obs.isArray()&&workers.size()<=20&&obs.size()<=20,"Invalid worker inventory array");
        Map<String,JsonNode> actual=new HashMap<>();for(JsonNode w:obs)require(actual.put(identifier(w.path("workerId").asText()),w)==null,"Duplicate observed worker");
        var out=JSON.createObjectNode().put("configurationSha256",expected).put("networkVerified",false).put("liveRmiVerified",false);var rows=out.putArray("workers");boolean all=true;
        for(JsonNode w:workers){
            String id=w.path("workerId").asText();JsonNode o=actual.remove(id);
            boolean version=o!=null&&"5.6.3".equals(o.path("jmeterVersion").asText())&&o.path("javaFeature").asInt()==21;
            boolean plugins=o!=null&&w.path("expectedPluginInventorySha256").asText().equals(o.path("pluginInventorySha256").asText());
            boolean data=!w.has("expectedDataSha256")||(o!=null&&w.path("expectedDataSha256").asText().equals(o.path("dataSha256").asText()));
            boolean total=o!=null&&w.path("aggregateWorkerUsers").asInt()==o.path("threads").asInt(-1);
            all&=version&&plugins&&data&&total;rows.addObject().put("workerId",id).put("inventoryPresent",o!=null).put("versionMatches",version).put("pluginMatches",plugins).put("dataMatches",data).put("aggregateUsersMatch",total);
        }
        return out.put("unexpectedWorkers",actual.size()).put("inventoryConsistent",all&&actual.isEmpty()).put("note","Offline inventory evidence only; no authenticated remote connection or TLS verification.");
    }
}
