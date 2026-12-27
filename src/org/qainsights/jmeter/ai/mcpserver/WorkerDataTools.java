package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import org.apache.jmeter.save.CSVSaveService;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;

/** Local test-data inspection and consistent worker partitioning, without sending values to MCP. */
final class WorkerDataTools {
    record Data(String sha,List<String[]> rows,String[] header,int columns,int duplicateRows){}
    static void register(ToolRegistry r){
        var file=p("csv_file",ParamType.STRING,true,"Scoped UTF-8 comma-delimited test-data CSV");
        var workers=p("worker_count",ParamType.INTEGER,true,"2..100 intended worker shards");
        var header=p("has_header",ParamType.BOOLEAN,true,"Whether first record is the header");
        add(r,"preview_worker_csv_partition","Read local CSV metadata only; no row values returned. Preview deterministic balanced non-overlapping record allocation and duplicate-row count.",a->{
            var d=read(a);return preview(d,integer(a,"worker_count",2,100));
        },file,workers,header);
        add(r,"partition_worker_csv","Create private local round-robin worker CSV shards and a checksum manifest after exact reviewed source digest. No files overwritten or transmitted.",a->split(a),file,workers,header,
            p("source_sha256",ParamType.STRING,true,"Exact preview SHA-256"),p("output_dir",ParamType.STRING,true,"New scoped private directory"));
        ManagedDataStaging.register(r);
    }
    private static Data read(Map<String,Object>a)throws Exception{
        if(!(a.get("has_header") instanceof Boolean hasHeader))throw new IllegalArgumentException("Specify whether CSV has header");
        return parse(readBytes(path(a,"csv_file",".csv",true)),hasHeader);
    }
    static byte[] readBytes(Path input)throws IOException{
        byte[] bytes;try(var in=Files.newInputStream(input,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(8*1024*1024+1);}
        if(bytes.length==0||bytes.length>8*1024*1024)throw new IllegalArgumentException("CSV must be 1 byte..8 MiB");
        return bytes;
    }
    static Data parse(byte[] bytes,boolean hasHeader)throws Exception{
        String s=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        if(s.startsWith("\uFEFF")||s.indexOf(0)>=0)throw new IllegalArgumentException("CSV must be UTF-8 without BOM or NUL");
        List<String[]> rows=new ArrayList<>();Set<List<String>> distinct=new HashSet<>();int duplicates=0,width=0;String[] header=null;
        try(var reader=new BufferedReader(new StringReader(s))){
            while(true){
                reader.mark(1);int next=reader.read();reader.reset();if(next<0)break;
                String[] fields=CSVSaveService.csvReadFile(reader,',');if(fields==null||fields.length==0)throw new IllegalArgumentException("Empty or malformed CSV record");
                if(width==0){width=fields.length;if(width>128)throw new IllegalArgumentException("CSV exceeds 128 columns");}
                if(fields.length!=width)throw new IllegalArgumentException("CSV records have inconsistent column counts");
                if(hasHeader&&header==null){header=fields;Set<String> names=new HashSet<>();for(String n:fields)if(n.isBlank()||!names.add(n))throw new IllegalArgumentException("Header names must be nonempty and unique");continue;}
                if(rows.size()>=50000)throw new IllegalArgumentException("CSV exceeds 50,000 records");
                if(!distinct.add(List.of(fields)))duplicates++;
                rows.add(fields);
            }
        }
        if(rows.isEmpty())throw new IllegalArgumentException("No CSV data records");
        return new Data(ManagedPlanPolicy.hash(bytes),rows,header,width,duplicates);
    }
    private static ObjectNode preview(Data d,int workers){
        if(d.rows.size()<workers)throw new IllegalArgumentException("Need at least one data record per worker");
        var o=JSON.createObjectNode().put("sourceSha256",d.sha).put("dataRecords",d.rows.size()).put("columns",d.columns).put("hasHeader",d.header!=null).put("duplicateInputRecords",d.duplicateRows).put("workerCount",workers).put("strategy","round_robin_by_record_position");
        var parts=o.putArray("workers");for(int i=0;i<workers;i++)parts.addObject().put("workerId",String.format("worker-%03d",i+1)).put("records",(d.rows.size()+workers-1-i)/workers);
        o.put("note","Each source record position appears in exactly one shard; preexisting duplicate values remain duplicates. Enable quoted CSV data in JMeter if values contain delimiters or line breaks.");
        return o;
    }
    private static String csv(String[] row){
        StringJoiner joiner=new StringJoiner(",");
        for(String value:row){if(value.contains(",")||value.contains("\"")||value.contains("\r")||value.contains("\n"))joiner.add("\""+value.replace("\"","\"\"")+"\"");else joiner.add(value);}
        return joiner+"\n";
    }
    private static ObjectNode split(Map<String,Object>a)throws Exception{
        int workers=integer(a,"worker_count",2,100);var d=read(a);var result=preview(d,workers);
        if(!d.sha.equals(str(a,"source_sha256")))throw new IllegalArgumentException("CSV changed since preview; inspect again");
        Path output=path(a,"output_dir","",false);Files.createDirectory(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        var parts=result.path("workers");for(int i=0;i<workers;i++){
            String name=String.format("worker-%03d.csv",i+1);Path shard=output.resolve(name);
            Files.createFile(shard,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            try(var writer=Files.newBufferedWriter(shard,StandardCharsets.UTF_8,StandardOpenOption.WRITE)){
                if(d.header!=null)writer.write(csv(d.header));
                for(int j=i;j<d.rows.size();j+=workers)writer.write(csv(d.rows.get(j)));
            }
            ((ObjectNode)parts.get(i)).put("csvFile",name).put("dataSha256",ManagedPlanPolicy.hash(Files.readAllBytes(shard)));
        }
        Path manifest=output.resolve("worker-data-manifest.json");Files.writeString(manifest,result.toString(),StandardOpenOption.CREATE_NEW);
        return result.put("outputDir",workspace().relativize(output).toString()).put("manifestFile",workspace().relativize(manifest).toString());
    }
}
