package org.qainsights.jmeter.ai.mcpserver;
import com.fasterxml.jackson.databind.JsonNode;
import org.qainsights.jmeter.ai.agent.tool.*;
import static org.qainsights.jmeter.ai.mcpserver.EngineeringTools.*;
import java.util.List;
/** Local bounded browser timing sidecar; measured lab signals, not field Core Web Vitals percentile. */
final class BrowserExperienceTools {
    static void register(ToolRegistry r){
        add(r,"analyze_browser_experience","Analyze numeric timing sidecar from approved isolated browser recording. Final document lab signals, no URL, HTML or raw event content.",a->{
            JsonNode input=jsonFile(a,"experience_file",".json");
            if(!input.isObject()||!"jmeter-mcp-browser-experience-v1".equals(input.path("schema").asText())||!input.path("available").isBoolean())throw new IllegalArgumentException("Expected isolated browser timing sidecar");
            var out=JSON.createObjectNode().put("available",input.path("available").asBoolean()).put("scope","final_document_only").put("classification","synthetic_browser_measurement_not_field_CWV");
            for(String key:List.of("lcpMs","cls","interactionLatencyMaxMs","interactionCount","longTaskCount","ttfbMs","domContentLoadedMs","loadMs")){
                JsonNode n=input.path(key);if(n.isNumber()&&Double.isFinite(n.asDouble())&&n.asDouble()>=0&&n.asDouble()<=3600000)out.set(key,n);else out.putNull(key);
            }
            return out.put("note","LCP and CLS from supported PerformanceObserver events, observed maximum interaction duration is not official INP; unsupported/unobserved metrics are null. One browser probe is not protocol load or field percentile.");
        },p("experience_file",ParamType.STRING,true,"Scoped numeric JSON capture produced by isolated browser recorder"));
    }
}
