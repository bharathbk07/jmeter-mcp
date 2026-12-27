package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.io.InputStream;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** Read-only discovery for an explicitly selected, authenticated JMeter endpoint. */
public final class RuntimeInfoTool implements Tool {
    public static final String NAME = "get_runtime_info";
    public static final String BRIDGE_VERSION = "0.14.1";
    /** Single registry/handshake source of truth, qualified in standalone mode only. */
    public static final java.util.Set<String> STANDALONE_GUARDED_TOOLS = java.util.Set.of(
        "update_element_property", "save_plan", "add_element", "set_property_list", "set_structured_property_list",
        "delete_element", "toggle_element", "move_element", "duplicate_element", "rename_element", "reorder_element",
        "open_plan", "import_plan_content", "apply_correlation", "parameterize_values");
    private final String mode;
    private final String version;
    private final String instanceId = UUID.randomUUID().toString();
    private final ToolRegistry registry;
    public record PlanState(String instanceId, long revision, boolean dirty, boolean associatedFile) {}
    private final Supplier<PlanState> planState;
    public RuntimeInfoTool(String mode, String version, ToolRegistry registry, Supplier<PlanState> planState) {
        if (!"standalone".equals(mode) && !"embedded-gui".equals(mode)) {
            throw new IllegalArgumentException("Unknown MCP owner mode");
        }
        this.mode = mode;
        this.version = version;
        this.registry = registry;
        this.planState = planState;
    }
    @Override public ToolSpec getSpec() {
        return ToolSpec.builder(NAME).description(
            "Read JMeter runtime version, Java version, bridge version, instance ID, mode and tool capabilities. Does not edit or run a plan.").build();
    }
    @Override public ToolResult execute(Map<String,Object> args) {
        if (!args.isEmpty()) return ToolResult.error("invalid_arguments", "No arguments expected");
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.put("bridgeVersion", BRIDGE_VERSION);
        PlanState state = planState == null ? null : planState.get();
        result.put("instanceId", state == null ? instanceId : state.instanceId());
        result.put("ownerMode", mode);
        result.put("pluginVersion", version);
        result.put("jmeterVersion", JMeterUtils.getJMeterVersion());
        result.put("javaVersion", System.getProperty("java.version"));
        result.put("javaFeature", Runtime.version().feature());
        result.put("osName", System.getProperty("os.name"));
        result.put("osArch", System.getProperty("os.arch"));
        result.put("planRevisionAvailable", state != null);
        var guarded = result.putArray("revisionGuardedTools");
        if ("standalone".equals(mode) && state != null) {
            STANDALONE_GUARDED_TOOLS.stream().sorted().forEach(guarded::add);
            result.put("externalDestructiveApprovalRequired", true);
            result.put("correlationScanIdRequired", true);
            result.put("parameterizationPreviewNeedsRevision", false);
            result.put("approvalTimeoutSeconds", org.qainsights.jmeter.ai.daemon.DaemonAgentRunner.mcpApprovalTimeoutSeconds());
        }
        if ("embedded-gui".equals(mode) && state != null) {
            GuiRevisionGuard.GUARDED.stream().sorted().forEach(guarded::add);
            result.put("guiCorrelationApplySupported", true);
            result.put("guiCorrelationProfile", "approved_loopback_native_json_argument");
            result.put("guiCorrelationSessions", 2);
            result.put("guiManualLocalSessionMode", FeatherWandMcpServer.isLocalSessionMode());
            result.put("guiSharedTransactionModulesSupported", true);
            result.put("guiScopedCsvListenerSupported", true);
            result.put("guiCorrelationIsolatedJvm", true);
            result.put("correlationScanIdRequired", true);
            result.put("externalDestructiveApprovalRequired", true);
            result.put("atomicGuiTreeSnapshotSupported", true);
            result.put("revisionScope", "native_gui_serialized_tree_and_dirty_state");
        }
        if (state != null) {
            result.put("planRevision", state.revision());
            result.put("planDirty", state.dirty());
            result.put("associatedFile", state.associatedFile());
        }
        describeInstalledExtensions(result);
        var caps = result.putArray("tools");
        for (ToolSpec spec : registry.getSpecs()) caps.add(spec.getName());
        return ToolResult.ok(result.toString());
    }

    /** Installed lib/ext inventory, not proof of which classes are loaded. No paths returned. */
    private void describeInstalledExtensions(ObjectNode result) {
        try {
            String home = JMeterUtils.getJMeterHome();
            if (home == null || home.isBlank()) throw new IllegalStateException("Missing home");
            Path ext = Path.of(home).resolve("lib").resolve("ext");
            if (!Files.isDirectory(ext, LinkOption.NOFOLLOW_LINKS)) throw new IllegalStateException("Missing extension directory");
            java.util.List<Path> jars;
            try (var files = Files.list(ext)) {
                jars = files.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .sorted(java.util.Comparator.comparing(p -> p.getFileName().toString())).limit(513).toList();
            }
            if (jars.size() > 512) throw new IllegalStateException("Too many extensions");
            MessageDigest inventory = MessageDigest.getInstance("SHA-256");
            var listed = new ObjectMapper().createArrayNode();
            for (Path path : jars) {
                var before = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!before.isRegularFile() || before.size() > 512L*1024*1024) throw new IllegalStateException("Unsupported extension entry");
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] buffer = new byte[65536]; int n;
                    while ((n = stream.read(buffer)) != -1) digest.update(buffer, 0, n);
                }
                var after = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime()) || !java.util.Objects.equals(before.fileKey(), after.fileKey())) throw new IllegalStateException("Extensions changed during inspection");
                String name = path.getFileName().toString();
                String sha = HexFormat.of().formatHex(digest.digest());
                ObjectNode entry = listed.addObject(); entry.put("name", name); entry.put("sha256", sha);
                inventory.update((name+"\u0000"+sha+"\n").getBytes(StandardCharsets.UTF_8));
            }
            result.put("pluginInventoryAvailable", true);
            result.put("pluginInventoryScope", "installed-lib-ext-only");
            result.put("pluginInventorySha256", HexFormat.of().formatHex(inventory.digest()));
            result.set("installedExtensions", listed);
        } catch (Exception e) {
            result.put("pluginInventoryAvailable", false);
            result.put("pluginInventoryReason", "Extension inventory unavailable or changed during inspection");
        }
    }
}
