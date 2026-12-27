package org.qainsights.jmeter.ai.mcpserver;

import java.nio.file.*;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.jmeter.JMeter;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;

/** Test-only harness: native Swing model and MCP HTTP endpoint; deliberately exercises
 * denial and approval using a synthetic fixture. Never packaged in the plugin. */
public final class GuiCorrelationFixtureMain {
    public static void main(String[] args)throws Exception{
        if(args.length!=4)throw new IllegalArgumentException();
        Path root=Path.of(args[0]).toRealPath(), home=root.resolve("jmeter"), plan=root.resolve("fixture/correlation-fixture.jmx");
        if(!root.getFileName().toString().startsWith("gui-correlation-fixture-")
            ||!Files.isDirectory(home)||!Files.isRegularFile(plan)
            ||!Files.readString(plan).contains("Correlation fixture")
            ||!Path.of(System.getProperty("user.home")).toRealPath().equals(root.resolve("home").toRealPath())
            ||!System.getProperty("jmeter.mcp.run.allowed_origin","").equals(args[3]))
            throw new IllegalArgumentException("Only isolated synthetic fixture supported");
        new JMeter().start(new String[]{"-d",home.toString(),"-p",home.resolve("bin/jmeter.properties").toString(),"-t",plan.toString(),"-j",root.resolve("gui.log").toString()});
        var guard=new GuiRevisionGuard();
        AtomicInteger probes=new AtomicInteger(), applies=new AtomicInteger();
        ToolConfirmationGate gate=(name,params)->{
            if(name.equals("find_correlation_candidates"))return probes.incrementAndGet()>1;
            if(name.equals("apply_correlation"))return applies.incrementAndGet()>1;
            if(name.equals("save_plan"))return root.resolve("fixture/gui-correlated.jmx").toString().equals(params.get("file_path"));
            return false;
        };
        var protocol=new McpServerProtocol(guard.wrap(AgentToolRegistry.createDefault()),JMeterAgent.destructiveTools(),gate,"4.1.1","embedded-gui",guard::state);
        var server=McpHttpServer.start(Integer.parseInt(args[1]),McpServerToken.loadOrCreate(McpServerToken.defaultPath()),protocol);
        Runtime.getRuntime().addShutdownHook(new Thread(()->{server.close();protocol.closeManagedResources();}));
    }
}
