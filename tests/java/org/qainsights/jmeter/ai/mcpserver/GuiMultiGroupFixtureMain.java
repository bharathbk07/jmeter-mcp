package org.qainsights.jmeter.ai.mcpserver;

import java.nio.file.*;
import org.apache.jmeter.JMeter;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;

/** Fixture-only native JMeter GUI test entry point, excluded from production JAR. */
public final class GuiMultiGroupFixtureMain {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]).toRealPath(),home=root.resolve("jmeter"),plan=root.resolve("fixture/blank.jmx");
        if(args.length!=2||!root.getFileName().toString().startsWith("gui-multi-group-fixture-")
            ||!Files.readString(plan).contains("Multi group fixture")
            ||!Path.of(System.getProperty("user.home")).toRealPath().equals(root.resolve("home").toRealPath())
            ||!Path.of(System.getProperty("jmeter.mcp.workspace")).toRealPath().equals(root.resolve("fixture").toRealPath()))throw new IllegalArgumentException();
        new JMeter().start(new String[]{"-d",home.toString(),"-p",home.resolve("bin/jmeter.properties").toString(),"-t",plan.toString(),"-j",root.resolve("gui.log").toString()});
        var guard=new GuiRevisionGuard();
        var runs=new java.util.concurrent.atomic.AtomicInteger();
        ToolConfirmationGate gate=(name,params)->{
            if(name.equals("run_test"))return runs.incrementAndGet()>1;
            if(name.equals("save_plan"))return java.util.Set.of(root.resolve("fixture/multi.jmx").toString(),root.resolve("fixture/multi-reopen.jmx").toString()).contains(params.get("file_path"));
            return false;
        };
        var protocol=new McpServerProtocol(guard.wrap(AgentToolRegistry.createDefault()),JMeterAgent.destructiveTools(),gate,"4.1.1","embedded-gui",guard::state);
        var server=McpHttpServer.start(Integer.parseInt(args[1]),McpServerToken.loadOrCreate(McpServerToken.defaultPath()),protocol);
        Runtime.getRuntime().addShutdownHook(new Thread(()->{server.close();protocol.closeManagedResources();}));
    }
}
