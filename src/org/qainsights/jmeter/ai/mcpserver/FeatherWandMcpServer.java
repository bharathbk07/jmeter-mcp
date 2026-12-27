package org.qainsights.jmeter.ai.mcpserver;

import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.SwingToolConfirmationGate;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

/** Starts and stops the one MCP server that runs inside the JMeter GUI. */
public final class FeatherWandMcpServer {

    private static final Logger log = LoggerFactory.getLogger(FeatherWandMcpServer.class);

    public static final String ENABLED_KEY = "jmeter.ai.mcp.server.enabled";
    public static final String PORT_KEY = "jmeter.ai.mcp.server.port";
    public static boolean isPrivateMarketplaceBackend(){
        return FeatherWandMcpServer.class.getClassLoader().getClass().getName()
                .equals("io.github.bharathbk07.jmetermcp.gui.McpMenuCreator$BackendLoader");
    }
    public static final int DEFAULT_PORT = 7397;

    private static McpHttpServer running;
    private static LocalSessionMcpServer localRunning;
    private static AtomicBoolean localLive;
    private static McpServerProtocol activeProtocol;
    private static int readyToolCount;

    private FeatherWandMcpServer() {
    }

    /** Starts the server at JMeter start-up when {@value #ENABLED_KEY} is true. Never throws. */
    public static void startIfEnabled() {
        if (!Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "false"))) {
            return;
        }
        try {
            start();
        } catch (IOException | RuntimeException e) {
            log.warn("Feather Wand MCP server could not start on port {}: {}", configuredPort(), e.toString());
        }
    }

    /** Starts the server if it is not running and returns its URL. */
    public static synchronized String start() throws IOException {
        if (localRunning != null) return url(localRunning.port());
        if (running == null) {
            String token = McpServerToken.loadOrCreate(McpServerToken.defaultPath());
            GuiRevisionGuard guard = new GuiRevisionGuard();
            McpServerProtocol protocol = new McpServerProtocol(guard.wrap(AgentToolRegistry.createDefault()),
                    JMeterAgent.destructiveTools(), destructiveGate(), "4.1.1", "embedded-gui", guard::state);
            try {
                running = McpHttpServer.start(configuredPort(), token, protocol);
                activeProtocol = protocol;
            } catch (IOException | RuntimeException ex) {
                protocol.closeManagedResources();
                throw ex;
            }
            log.info("Feather Wand MCP server listening on {}", url(running.port()));
        }
        return url(running.port());
    }

    /** Manual stock JMeter UI mode: native consent and negotiated sessions, no manually supplied token. */
    public static synchronized String startManually() throws IOException {
        if(running!=null)return url(running.port());
        if(localRunning!=null)return url(localRunning.port());
        // Establish a local artifact workspace only on explicit Start if the operator did not configure one.
        if(System.getProperty("jmeter.mcp.workspace","").isBlank()){
            Path workspace=Path.of(System.getProperty("user.home"),"JMeter-MCP-Workspace");
            if(Files.isSymbolicLink(workspace))throw new IOException("Default workspace cannot be a symbolic link.");
            Files.createDirectories(workspace);
            if(Files.getFileStore(workspace).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(workspace,PosixFilePermissions.fromString("rwx------"));
            System.setProperty("jmeter.mcp.workspace",workspace.toRealPath().toString());
        }
        GuiRevisionGuard guard=new GuiRevisionGuard();
        AtomicBoolean live=new AtomicBoolean(true);
        SwingToolConfirmationGate nativeGate=new SwingToolConfirmationGate(false);
        // Upstream's third parameter is isCancelled, not isLive.
        ToolConfirmationGate gate=(name,args)->live.get()&&nativeGate.confirm(name,args,()->!live.get())&&live.get();
        McpServerProtocol protocol=new McpServerProtocol(guard.wrap(AgentToolRegistry.createDefault()),
                JMeterAgent.destructiveTools(),gate,"4.1.1","embedded-gui",guard::state);
        try{
            localRunning=LocalSessionMcpServer.start(configuredPort(),protocol,live);
            localLive=live;activeProtocol=protocol;
            readyToolCount=localRunning.checkReadiness();
        }catch(IOException|RuntimeException e){
            live.set(false);if(localRunning!=null)localRunning.close();localRunning=null;localLive=null;activeProtocol=null;readyToolCount=0;
            protocol.closeManagedResources();throw e;
        }
        log.info("Manual local JMeter MCP running at {}",url(localRunning.port()));
        return url(localRunning.port());
    }

    public static void stop() {
        McpServerProtocol protocol;
        synchronized(FeatherWandMcpServer.class){
            if(localLive!=null)localLive.set(false);
            if(localRunning!=null){localRunning.close();localRunning=null;localLive=null;}
            if(running!=null){running.close();running=null;}
            protocol=activeProtocol;activeProtocol=null;readyToolCount=0;
        }
        if(protocol!=null)protocol.closeManagedResources();
    }

    public static synchronized int readyToolCount(){return readyToolCount;}
    public static synchronized boolean isRunning(){return running!=null||localRunning!=null;}
    public static synchronized boolean isLocalSessionMode(){return localRunning!=null;}
    public static synchronized String url(){return url(localRunning!=null?localRunning.port():running!=null?running.port():configuredPort());}
    public static synchronized String token()throws IOException{
        if(localRunning!=null)throw new IOException("Manual session mode does not use a pasted bearer token.");
        return running!=null?running.token():McpServerToken.loadOrCreate(McpServerToken.defaultPath());
    }

    /** Whether destructive MCP tools need the existing confirmation dialog. */
    public static boolean confirmsDestructive() {
        return AgentReviewMode.configured().confirmsDestructive();
    }

    /**
     * Replaces the token so old client setups stop working. A running server switches to the new token
     * in place; if the new token cannot be written, the old one and the listener stay as they were.
     */
    public static synchronized String regenerateToken() throws IOException {
        if(localRunning!=null)throw new IOException("Stop and restart manual MCP to revoke all local sessions.");
        String token = McpServerToken.regenerate(McpServerToken.defaultPath());
        if (running != null) {
            running.setToken(token);
        }
        return token;
    }

    static int configuredPort() {
        try {
            int port = Integer.parseInt(AiConfig.getProperty(isPrivateMarketplaceBackend()?"jmeter.mcp.server.port":PORT_KEY, String.valueOf(DEFAULT_PORT)).trim());
            return port > 0 && port <= 65535 ? port : DEFAULT_PORT;
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    static String url(int port) {
        return "http://127.0.0.1:" + port + McpHttpServer.PATH;
    }

    private static ToolConfirmationGate destructiveGate() {
        return new SwingToolConfirmationGate(false); // MCP external actions always retain explicit destructive confirmation.
    }
}
