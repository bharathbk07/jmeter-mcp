/*
 * Native desktop entry point for the JMeter MCP experimental distribution.
 * No service, network download, system proxy, or system JDK installation.
 */
import javax.swing.JOptionPane;
import java.io.*;
import java.net.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

public final class Launcher {
    private static final String VERSION = "0.14.0";
    private static final int DEFAULT_PORT = 7414;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final boolean MAC = System.getProperty("os.name").startsWith("Mac");

    static Path defaultData() {
        Path home = Path.of(System.getProperty("user.home"));
        if (MAC) return home.resolve("Library/Application Support/JMeter MCP");
        String local = System.getenv("LOCALAPPDATA");
        return WINDOWS && local != null && !local.isBlank() ? Path.of(local).resolve("JMeter MCP") : home.resolve(".jmeter-mcp");
    }

    static void privateDirectory(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) throw new IOException("Data directory cannot be a symbolic link");
        Files.createDirectories(path);
        if (!WINDOWS) Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
    }

    static void privateText(Path path, String text) throws IOException {
        if (Files.isSymbolicLink(path)) throw new IOException("Refusing symbolic link: " + path.getFileName());
        Path tmp = Files.createTempFile(path.getParent(), ".connection-", ".tmp");
        try {
            if (!WINDOWS) Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            Files.writeString(tmp, text);
            try { Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }

    static String config(Properties props, String name, String fallback) {
        return props.getProperty(name, fallback).trim();
    }
    static void requireLoopbackPortFree(int port) throws IOException {
        if (port < 1024 || port > 65535) throw new IOException("MCP port must be in 1024–65535");
        try (ServerSocket s = new ServerSocket()) { s.bind(new InetSocketAddress("127.0.0.1", port)); }
        catch (IOException e) { throw new IOException("MCP port " + port + " is already in use. Close the conflicting instance or change port in settings.properties; no process was stopped."); }
    }

    static void run(String[] args) throws Exception {
        Path data = defaultData(); boolean smoke = false;
        // Only a CLI smoke test can select a new isolated directory and disable the error UI.
        if (args.length != 0) {
            if (args.length != 2 || !args[0].equals("--smoke-data-dir")) throw new IOException("Unsupported launcher option");
            data = Path.of(args[1]).toAbsolutePath().normalize(); smoke = true;
        }
        Path app = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        // The application and mutable workspace must never share an install tree.
        // In an older Windows EXE the default jpackage path could coincide with the data directory.
        Path normalizedApp = app.toAbsolutePath().normalize();
        Path normalizedData = data.toAbsolutePath().normalize();
        if (normalizedApp.startsWith(normalizedData) || normalizedData.startsWith(normalizedApp))
            throw new IOException("Application and data paths overlap. Back up your workspace and reinstall into the separate JMeter MCP Program directory.");
        privateDirectory(data);
        Path home = data.resolve("private-home"), workspace = data.resolve("workspace"), logs = data.resolve("logs");
        for (Path p : List.of(home, workspace, logs)) privateDirectory(p);
        Path lockFile = data.resolve("launch.lock");
        if (Files.isSymbolicLink(lockFile)) throw new IOException("Refusing symbolic-link lock");
        try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = ch.tryLock()) {
            if (lock == null) throw new IOException("JMeter MCP is already running for this data directory.");
            String launchId=UUID.randomUUID().toString();
            privateText(data.resolve("launch.identity"),launchId+"\n");
            Path settings = data.resolve("settings.properties");
            if (!Files.exists(settings)) privateText(settings,
                "# JMeter MCP local settings (restart after changing)\nport=7414\n" +
                "# Optional approved local HTTP origin for managed tests:\n# run.origin=http://127.0.0.1:8080\n" +
                "# Optional browser / distribution helpers (absolute executable paths):\n" +
                "# browser.node=\n# browser.playwright=\n# browser.executable=\n# distributed.python=\n");
            if (Files.isSymbolicLink(settings)) throw new IOException("Refusing symbolic-link settings");
            Properties props = new Properties();
            try (Reader reader = Files.newBufferedReader(settings)) { props.load(reader); }
            int port = Integer.parseInt(config(props,"port",Integer.toString(DEFAULT_PORT)));
            if (smoke) { try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { port = socket.getLocalPort(); } }
            requireLoopbackPortFree(port);
            Path jm = app.resolve("jmeter"), jar = jm.resolve("bin/ApacheJMeter.jar");
            Path java = Path.of(System.getProperty("java.home"),"bin",WINDOWS?"java.exe":"java");
            if (!Files.isRegularFile(jar) || !Files.isRegularFile(java)) throw new IOException("Bundled JMeter or Java runtime is missing; reinstall the package.");
            Path token = home.resolve(".jmeter-ai/mcp-token");
            privateText(data.resolve("connection.txt"), "JMeter MCP " + VERSION + "\n" +
                    "Endpoint: http://127.0.0.1:" + port + "/mcp\n" +
                    "Launch ID: " + launchId + "\n" +
                    "Bearer token file (created by JMeter): " + token + "\n" +
                    "Workspace: " + workspace + "\n" +
                    "MCP client command (no arguments or token needed): " + McpBridge.executable(true) + "\n" +
                    "The endpoint becomes available after JMeter starts. Keep the token file private.\n");
            // Log and workspace are outside the read-only application bundle.
            ArrayList<String> cmd = new ArrayList<>(List.of(java.toString(), "-Xms256m", "-Xmx1g",
                "-Duser.home="+home, "-Djmeter.mcp.workspace="+workspace,
                "-Djmeter.home="+jm, "-Djava.awt.headless=false"));
            if (MAC) cmd.addAll(List.of("-Xdock:name=JMeter MCP","-Dapple.laf.useScreenMenuBar=true","-Dapple.eawt.quitStrategy=CLOSE_ALL_WINDOWS"));
            String origin = config(props,"run.origin","");
            if (!origin.isEmpty()) {
                URI u=URI.create(origin);
                if (!"http".equals(u.getScheme()) || !"127.0.0.1".equals(u.getHost()) || u.getPort()<1 ||
                    u.getRawUserInfo()!=null || u.getRawQuery()!=null || u.getRawFragment()!=null ||
                    !(u.getRawPath()==null || u.getRawPath().isEmpty())) throw new IOException("run.origin must be an exact http://127.0.0.1:PORT origin.");
                cmd.add("-Djmeter.mcp.run.allowed_origin="+origin);
            }
            for (String k : List.of("browser.node","browser.playwright","browser.executable","distributed.python")) {
                String value=config(props,k,"");
                if (!value.isEmpty()) {
                    Path p=Path.of(value); if (!p.isAbsolute() || !Files.exists(p)) throw new IOException("Invalid helper path: "+k);
                    cmd.add("-Djmeter.mcp."+k+"="+p);
                }
            }
            if (!config(props,"browser.node","").isEmpty()) cmd.add("-Djmeter.mcp.browser.script="+app.resolve("helpers/record-har.cjs"));
            if (!config(props,"distributed.python","").isEmpty()) {
                if (WINDOWS) throw new IOException("The local TLS worker helper is not yet qualified on Windows; remove distributed.python from settings.");
                cmd.add("-Djmeter.mcp.distributed.script="+app.resolve("helpers/distributed_lab.py"));
                // Local worker JVMs use the packaged stock JMeter libs (no overlay on workers).
                cmd.add("-Djmeter.mcp.distributed.jmeter_home="+app.resolve("stock-jmeter"));
            }
            cmd.addAll(List.of("-jar",jar.toString(),"-j",logs.resolve("jmeter.log").toString(),
                "-Jjmeter.ai.mcp.server.enabled=true","-Jjmeter.ai.mcp.server.port="+port,
                "-Jjmeter.ai.telemetry.enabled=false","-Jjmeter.ai.embeddings.local.download=false",
                "-Jjmeter.ai.agent.review.mode=review","-Jonload.expandtree=true"));
            ProcessBuilder pb=new ProcessBuilder(cmd).directory(workspace.toFile());
            pb.environment().put("FEATHER_WAND_TELEMETRY","0");
            // Do not inherit user-provided JVM injection or JMeter classpath configuration.
            for(String k:List.of("JAVA_TOOL_OPTIONS","JDK_JAVA_OPTIONS","_JAVA_OPTIONS","CLASSPATH","JMETER_HOME")) pb.environment().remove(k);
            pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logs.resolve("launcher.log").toFile()));
            Process child = pb.start();
            Thread cleanup = new Thread(()->{if(child.isAlive()) child.destroy();});
            Runtime.getRuntime().addShutdownHook(cleanup);
            int exit;
            try { exit = child.waitFor(); }
            finally { Runtime.getRuntime().removeShutdownHook(cleanup); if(child.isAlive()) child.destroy(); }
            if(exit != 0) throw new IOException("JMeter exited with code "+exit+". See local logs.");
        }
    }

    public static void main(String[] args) {
        try {
            if(args.length==1&&args[0].equals("--print-mcp-config")){System.out.println(McpBridge.configJson());return;}
            if(args.length==1&&args[0].equals("--print-codex-config")){System.out.print(McpBridge.configToml());return;}
            if(args.length==1&&args[0].equals("--mcp")){McpBridge.run(defaultData(),false);return;}
            if(args.length==2&&args[0].equals("--mcp-smoke-data-dir")){McpBridge.run(Path.of(args[1]).toAbsolutePath().normalize(),true);return;}
            run(args);
        }
        catch(Exception e) {
            System.err.println("JMeter MCP setup: "+(args.length>0&&args[0].startsWith("--mcp")?"Unable to connect to packaged native JMeter. Open JMeter MCP and review local logs.":e.getMessage()));
            if(args.length==0) try { JOptionPane.showMessageDialog(null,e.getMessage(),"JMeter MCP",JOptionPane.ERROR_MESSAGE); } catch(Exception ignored) {}
            System.exit(1);
        }
    }
}
