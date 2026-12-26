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

/** Read-only discovery for an explicitly selected, authenticated JMeter endpoint. */
public final class RuntimeInfoTool implements Tool {
    public static final String NAME = "get_runtime_info";
    public static final String BRIDGE_VERSION = "0.1.0";
    private final String mode;
    private final String version;
    private final String instanceId = UUID.randomUUID().toString();
    private final ToolRegistry registry;
    public RuntimeInfoTool(String mode, String version, ToolRegistry registry) {
        if (!"standalone".equals(mode) && !"embedded-gui".equals(mode)) {
            throw new IllegalArgumentException("Unknown MCP owner mode");
        }
        this.mode = mode;
        this.version = version;
        this.registry = registry;
    }
    @Override public ToolSpec getSpec() {
        return ToolSpec.builder(NAME).description(
            "Read JMeter runtime version, Java version, bridge version, instance ID, mode and tool capabilities. Does not edit or run a plan.").build();
    }
    @Override public ToolResult execute(Map<String,Object> args) {
        if (!args.isEmpty()) return ToolResult.error("invalid_arguments", "No arguments expected");
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.put("bridgeVersion", BRIDGE_VERSION);
        result.put("instanceId", instanceId);
        result.put("ownerMode", mode);
        result.put("pluginVersion", version);
        result.put("jmeterVersion", JMeterUtils.getJMeterVersion());
        result.put("javaVersion", System.getProperty("java.version"));
        result.put("javaFeature", Runtime.version().feature());
        result.put("osName", System.getProperty("os.name"));
        result.put("osArch", System.getProperty("os.arch"));
        result.put("planRevisionAvailable", false);
        result.put("pluginInventoryAvailable", false);
        var caps = result.putArray("tools");
        for (ToolSpec spec : registry.getSpecs()) caps.add(spec.getName());
        return ToolResult.ok(result.toString());
    }
}
