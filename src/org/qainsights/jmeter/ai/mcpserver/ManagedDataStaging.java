package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jorphan.collections.ListedHashTree;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Exact dataset validation, immutable staging and native CSV plan drafting. */
final class ManagedDataStaging {
    record FileData(String name,byte[] bytes,WorkerDataTools.Data parsed){}
    record Bundle(String sha,List<FileData> files,String uniqueKey){
        ObjectNode preview(){
            var o=JSON.createObjectNode().put("dataManifestSha256",sha).put("workerCount",files.size());
            if(!uniqueKey.isEmpty())o.put("uniqueKeyColumn",uniqueKey);
            var rows=o.putArray("dataShards");for(int i=0;i<files.size();i++){var f=files.get(i);rows.addObject().put("workerId",String.format("worker-%03d",i+1)).put("csvFile",f.name).put("dataSha256",f.parsed.sha()).put("records",f.parsed.rows().size());}
            return o;
        }
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    static void register(ToolRegistry r){
        add(r,"prepare_managed_csv_plan","Create a new native JMX draft with one managed CSV Data Set Config and reviewed header variable names; original JMX unchanged. Existing request values may reference matching variables. No data copied or test run.",ManagedDataStaging::prepare,
            p("plan_file",ParamType.STRING,true,"Saved JMX matching managed local profile without CSV config"),p("output_jmx",ParamType.STRING,true,"New scoped JMX output"),
            p("variable_names",ParamType.STRING_ARRAY,true,"Exact ordered CSV header/variable names"));
    }
    private static ObjectNode prepare(Map<String,Object>a)throws Exception{
        byte[] bytes=ManagedPlanPolicy.read(path(a,"plan_file",".jmx",true));String origin=ManagedPlanPolicy.origin(System.getProperty("jmeter.mcp.run.allowed_origin",""));var plan=ManagedPlanPolicy.inspect(bytes,origin);
        require(plan.csv()==null,"Plan already has a CSV Data Set");
        require(a.get("variable_names") instanceof List<?>,"Provide ordered variable names");
        List<?> raw=(List<?>)a.get("variable_names");require(!raw.isEmpty()&&raw.size()<=128&&raw.stream().allMatch(v->v instanceof String),"Provide 1..128 variable names");
        List<String> vars=new ArrayList<>();for(Object v:raw)vars.add((String)v);require(ManagedPlanPolicy.csvVariables(String.join(",",vars)).equals(vars),"Invalid CSV variables");
        Path out=path(a,"output_jmx",".jmx",false);
        Path temp=Files.createTempFile("jmeter-managed-csv-",".jmx",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try{
            Files.write(temp,bytes);var tree=SaveService.loadTree(temp.toFile());Object root=tree.getArray()[0];var groupParent=tree.getTree(root);Object group=groupParent.getArray()[0];var original=groupParent.getTree(group);var replacement=new ListedHashTree();
            CSVDataSet csv=new CSVDataSet();csv.setName("Managed test data (unique rows)");csv.setEnabled(true);csv.setProperty(TestElement.TEST_CLASS,CSVDataSet.class.getName());csv.setProperty(TestElement.GUI_CLASS,"org.apache.jmeter.testbeans.gui.TestBeanGUI");
            csv.setProperty("filename",ManagedPlanPolicy.DATA_FILENAME);csv.setProperty("fileEncoding","UTF-8");csv.setProperty("variableNames",String.join(",",vars));csv.setProperty("delimiter",",");csv.setProperty("quotedData",true);csv.setProperty("recycle",false);csv.setProperty("stopThread",true);csv.setProperty("shareMode","shareMode.all");csv.setProperty("ignoreFirstLine",true);
            replacement.add(csv);for(Object item:original.getArray())replacement.add(item,original.getTree(item));groupParent.set(group,replacement);
            var stream=new ByteArrayOutputStream();SaveService.saveTree(tree,stream);byte[] generated=stream.toByteArray();var validated=ManagedPlanPolicy.inspect(generated,origin);
            Files.createFile(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));try{Files.write(out,generated);}catch(Exception e){Files.deleteIfExists(out);throw e;}
            return validated.preview().put("outputJmx",workspace().relativize(out).toString()).put("status","draft_created");
        }finally{Files.deleteIfExists(temp);}
    }
    static boolean anyDataArgs(Map<String,Object>a){return a.containsKey("data_file")||a.containsKey("data_sha256")||a.containsKey("data_manifest_file")||a.containsKey("data_manifest_sha256")||a.containsKey("unique_key_column");}
    static String key(Map<String,Object>a){return a.containsKey("unique_key_column")?str(a,"unique_key_column"):"";}
    private static FileData validate(String name,byte[] bytes,ManagedPlanPolicy.CsvSpec spec,Set<List<String>> seen,Set<String> unique,String key)throws Exception{
        var parsed=WorkerDataTools.parse(bytes,true);
        require(parsed.header()!=null&&Arrays.asList(parsed.header()).equals(spec.variables()),"CSV header does not exactly match approved variable names");
        require(parsed.rows().size()>=spec.requiredRows(),"Insufficient data rows for reviewed users times iterations");
        int keyIndex=key.isEmpty()?-1:spec.variables().indexOf(key);require(key.isEmpty()||keyIndex>=0,"Unique key column absent from reviewed CSV header");
        for(String[] row:parsed.rows()){
            for(String value:row)require(!value.contains("${"),"Captured JMeter function-like values are not accepted in managed test data");
            require(seen.add(List.of(row)),"Duplicate dataset record across approved data files");
            if(keyIndex>=0)require(!row[keyIndex].isBlank()&&unique.add(row[keyIndex]),"Duplicate or blank unique key across approved dataset");
        }
        return new FileData(name,bytes,parsed);
    }
    static FileData single(ManagedPlanPolicy.Plan plan,Map<String,Object>a,boolean start)throws Exception{
        if(plan.csv()==null){require(!anyDataArgs(a),"Data arguments require a managed CSV Data Set in the plan");return null;}
        require(!a.containsKey("data_manifest_file")&&!a.containsKey("data_manifest_sha256"),"Single managed execution requires data_file, not worker manifest");
        byte[] bytes=WorkerDataTools.readBytes(path(a,"data_file",".csv",true));
        FileData data=validate("data.csv",bytes,plan.csv(),new HashSet<>(),new HashSet<>(),key(a));
        if(start)require(data.parsed.sha().equals(str(a,"data_sha256")),"Dataset changed since preview; review again");
        return data;
    }
    static Bundle distributed(ManagedPlanPolicy.Plan plan,int workers,Map<String,Object>a,boolean start)throws Exception{
        if(plan.csv()==null){require(!anyDataArgs(a),"Data arguments require a managed CSV Data Set in the plan");return null;}
        require(!a.containsKey("data_file")&&!a.containsKey("data_sha256"),"Distributed data requires worker partition manifest");
        Path manifest=path(a,"data_manifest_file",".json",true);byte[] bytes;
        try(var in=Files.newInputStream(manifest,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(65537);}
        require(bytes.length<=65536,"Worker data manifest too large");String digest=ManagedPlanPolicy.hash(bytes);
        if(start)require(digest.equals(str(a,"data_manifest_sha256")),"Data manifest changed since review");
        JsonNode doc=JSON.readTree(bytes);var rows=doc.path("workers");
        require(doc.path("workerCount").asInt()==workers&&doc.path("hasHeader").asBoolean()&&rows.isArray()&&rows.size()==workers&&"round_robin_by_record_position".equals(doc.path("strategy").asText()),"Expected matching header-bearing worker partition manifest");
        Set<List<String>> seen=new HashSet<>();Set<String> keys=new HashSet<>();String uniqueKey=key(a);List<FileData> shards=new ArrayList<>();int total=0;
        for(int i=0;i<workers;i++){
            var row=rows.get(i);String id=String.format("worker-%03d",i+1),name=id+".csv";require(row.path("workerId").asText().equals(id)&&row.path("csvFile").asText().equals(name),"Unexpected worker/shard name");
            Path file=manifest.getParent().resolve(name);require(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(file),"Worker shard missing or symlink");
            FileData shard=validate(name,WorkerDataTools.readBytes(file),plan.csv(),seen,keys,uniqueKey);
            require(shard.parsed.sha().equals(row.path("dataSha256").asText())&&shard.parsed.rows().size()==row.path("records").asInt(),"Worker shard digest or record count changed");
            total+=shard.parsed.rows().size();shards.add(shard);
        }
        require(total==doc.path("dataRecords").asInt(),"Worker manifest total row count mismatch");
        return new Bundle(digest,List.copyOf(shards),uniqueKey);
    }
    static void write(Path dir,FileData data)throws IOException{
        Path out=dir.resolve(data.name);Files.createFile(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));Files.write(out,data.bytes);
    }
    static void writeBundle(Path run,Bundle bundle)throws IOException{
        Path dir=run.resolve("worker-data");Files.createDirectory(dir,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));for(var data:bundle.files)write(dir,data);
    }
}
