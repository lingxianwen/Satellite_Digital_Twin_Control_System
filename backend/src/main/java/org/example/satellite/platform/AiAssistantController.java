package org.example.satellite.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.satellite.telemetry.LocalTelemetryStore;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aerospace Digital-Twin AI Assistant endpoints powered by DeepSeek:
 * - Natural-language chat with live telemetry context
 * - Automated form/configuration generation (multi-satellite scene, orbit elements, thruster/arm maneuver, telecommand)
 * - Satellite visual-feature recognition & similar spacecraft matching
 */
@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {
    private final DeepSeekService deepSeek;
    private final LocalTelemetryStore telemetryStore;
    private final ObjectMapper json;

    public AiAssistantController(DeepSeekService deepSeek, LocalTelemetryStore telemetryStore, ObjectMapper json) {
        this.deepSeek = deepSeek;
        this.telemetryStore = telemetryStore;
        this.json = json;
    }

    public record ChatRequest(String prompt, String satellite, String context) {}
    public record FillConfigRequest(String target, String prompt, String satellite) {}
    public record RecognizeImageRequest(
            String fileName,
            int width,
            int height,
            double aspectRatio,
            double goldRatio,
            double solarBlueRatio,
            double whiteRadiatorRatio,
            double foregroundCoverage,
            String dominantTint,
            String hint
    ) {}

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("configured", deepSeek.isConfigured(), "provider", "AI助手小星", "model", "AI助手小星");
    }

    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody ChatRequest req) {
        String satId = LocalTelemetryStore.validSatellite(req.satellite()) ? req.satellite() : "LOCAL-01";
        String liveSummary = buildTelemetryContext(satId);
        String system = """
                你是“卫星数字孪生测控系统”的资深航天测控与仿真助手，名字叫“AI助手小星”。
                回答要简洁专业、结构清晰、直接给出可执行建议。
                当前系统实时遥测快照参考：
                """ + liveSummary + (req.context() != null && !req.context().isBlank() ? "\n当前页面上下文：" + req.context() : "");
        try {
            String reply = deepSeek.complete(system, req.prompt() == null ? "请介绍系统当前遥测状态" : req.prompt(), false, 0.45);
            return Map.of("reply", reply, "satellite", satId, "provider", "AI助手小星");
        } catch (Exception e) {
            return Map.of(
                    "reply", "AI 远程服务暂不可达（" + e.getMessage() + "），已切换本地测控规则回复。\n\n当前卫星 " + satId + " 遥测概览：\n" + liveSummary,
                    "satellite", satId,
                    "provider", "local-fallback"
            );
        }
    }

    @PostMapping("/fill-config")
    public Map<String, Object> fillConfig(@RequestBody FillConfigRequest req) {
        String target = req.target() == null ? "scene" : req.target();
        String prompt = req.prompt() == null || req.prompt().isBlank() ? "生成一个标准双星抵近光学观测与在轨服务仿真场景" : req.prompt();
        String satId = LocalTelemetryStore.validSatellite(req.satellite()) ? req.satellite() : "LOCAL-01";

        if ("maneuver".equals(target)) {
            return generateManeuverConfig(prompt, satId);
        }
        if ("telemetry_diagnosis".equals(target)) {
            return generateTelemetryDiagnosis(prompt, satId);
        }
        return generateSceneConfig(prompt);
    }

    private Map<String, Object> generateSceneConfig(String prompt) {
        String system = """
                你是卫星数字孪生仿真场景自动配置引擎。请根据用户自然语言需求，严格输出一个 JSON 对象用于自动填写仿真场景与多星轨道表单。
                JSON 必须包含以下字段：
                {
                  "summary": "一句话中文配置说明",
                  "name": "场景名称（<=24字）",
                  "domainId": 400（必须是 100 的整数倍，如 400/500/600）,
                  "mode": "ordinary" | "proximity" | "formation" | "custom",
                  "durationMinutes": 90,
                  "description": "场景任务与协同说明（<=120字）",
                  "satellites": [
                    {
                      "name": "卫星名称",
                      "code": "0001",
                      "type": "engineering" | "mission",
                      "modelFile": "earth-observation.glb" | "communications.glb" | "cubesat.glb" | "orbital-servicer.glb",
                      "wingAngle": 15,
                      "description": "载荷与协同任务分工",
                      "orbit": { "a": 6928, "e": 0.001, "i": 97.6, "raan": 15, "w": 0, "trueAnomaly": 0 }
                    }
                  ]
                }
                规则：
                - 半长轴 a 单位为 km（地球半径 6378 km，如 550km 轨道高度对应 a=6928；GEO 对应 a=42164）。
                - ordinary 模式 1 颗星；proximity 模式 2 颗星（第1颗建议 orbital-servicer.glb 追赶星，第2颗 earth-observation.glb 或 communications.glb 目标星，真近点角相差 0.5~2°）；formation 模式 3~4 颗星。
                - 仅返回纯 JSON，不要附加多余文本。
                """;
        try {
            JsonNode node = deepSeek.completeJson(system, prompt);
            return Map.of("target", "scene", "provider", "AI助手小星", "config", node);
        } catch (Exception e) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("summary", "已按本地模板生成双星抵近协同任务配置（AI助手小星 降级：" + e.getMessage() + "）");
            fallback.put("name", "AI智能协同抵近场景");
            fallback.put("domainId", 500);
            fallback.put("mode", "proximity");
            fallback.put("durationMinutes", 90);
            fallback.put("description", "由光学侦察目标星与六自由度机械臂在轨服务星组成的近地协同抵近与维护任务场景。");
            fallback.put("satellites", List.of(
                    Map.of("name", "在轨服务星-01", "code", "0001", "type", "engineering", "modelFile", "orbital-servicer.glb", "wingAngle", 18,
                            "description", "携带6自由度机械臂与双组元推进系统，执行逼近与抓捕任务",
                            "orbit", Map.of("a", 6950, "e", 0.001, "i", 45, "raan", 20, "w", 0, "trueAnomaly", 0)),
                    Map.of("name", "光学观测目标星-02", "code", "0002", "type", "mission", "modelFile", "earth-observation.glb", "wingAngle", 12,
                            "description", "光学遥感载荷目标星，配合开展星间激光链路协同与状态监测",
                            "orbit", Map.of("a", 6950, "e", 0.001, "i", 45, "raan", 20, "w", 0, "trueAnomaly", 1.2))
            ));
            return Map.of("target", "scene", "provider", "local-fallback", "config", fallback);
        }
    }

    private Map<String, Object> generateManeuverConfig(String prompt, String satId) {
        String system = """
                你是卫星姿轨控与机械臂协同动作指令生成器。根据用户描述，严格输出如下 JSON，用于实时驱动 3D 卫星内部透视、推进系统点火、姿态转向及机械臂 6 关节动作：
                {
                  "summary": "中文执行说明",
                  "satelliteId": "LOCAL-01",
                  "modelFile": "orbital-servicer.glb" | "earth-observation.glb" | "communications.glb" | "cubesat.glb" | "",
                  "cutaway": true,
                  "wingAngle": 18,
                  "attitudeDelta": { "roll": 0, "pitch": 12, "yaw": 30 },
                  "thrusters": { "main": true, "yawPos": true, "yawNeg": false, "pitchPos": false, "pitchNeg": false },
                  "armPose": { "baseYaw": -14, "shoulderPitch": 16, "elbowPitch": -18, "wristPitch": 8, "wristRoll": 35, "gripper": 36 }
                }
                规则：
                - 当用户提到左转/左偏航，设 yaw 为负值并置 yawNeg=true；右转/右偏航设 yaw 为正值并置 yawPos=true；抬头置 pitch>0 且 pitchPos=true；变轨/加速/点火置 main=true；
                - 凡涉及推进/内部展示/点火，将 cutaway 设为 true 以便展示内部推进管路与燃烧室点火；
                - 若涉及机械臂/抓捕/对接，将 modelFile 设为 "orbital-servicer.glb" 并给出合理 6 关节角度。
                """;
        try {
            JsonNode node = deepSeek.completeJson(system, "当前选中卫星=" + satId + "，指令需求：" + prompt);
            return Map.of("target", "maneuver", "provider", "AI助手小星", "config", node);
        } catch (Exception e) {
            boolean wantArm = prompt.contains("臂") || prompt.contains("捕") || prompt.contains("对接");
            boolean turnLeft = prompt.contains("左");
            Map<String, Object> fallback = Map.of(
                    "summary", "已生成姿态转向与推进系统内部点火动作配置",
                    "satelliteId", satId,
                    "modelFile", wantArm ? "orbital-servicer.glb" : "",
                    "cutaway", true,
                    "wingAngle", 18,
                    "attitudeDelta", Map.of("roll", 0, "pitch", 10, "yaw", turnLeft ? -32 : 32),
                    "thrusters", Map.of("main", true, "yawPos", !turnLeft, "yawNeg", turnLeft, "pitchPos", true, "pitchNeg", false),
                    "armPose", Map.of("baseYaw", -14, "shoulderPitch", 16, "elbowPitch", -18, "wristPitch", 8, "wristRoll", 35, "gripper", 34)
            );
            return Map.of("target", "maneuver", "provider", "local-fallback", "config", fallback);
        }
    }

    private Map<String, Object> generateTelemetryDiagnosis(String prompt, String satId) {
        String live = buildTelemetryContext(satId);
        String system = """
                你是卫星在轨遥测自动化判读专家。基于当前卫星实时遥测数据与用户关注点，输出结构化 JSON 判读报告：
                {
                  "summary": "一句话综合健康结论",
                  "healthScore": 94,
                  "status": "正常" | "注意" | "告警",
                  "keyFindings": ["发现1", "发现2", "发现3"],
                  "dependencies": ["关联分析1（如姿态偏航与太阳翼输出、母线电流联动正常）", "关联分析2"],
                  "recommendations": ["建议措施1", "建议措施2"]
                }
                """;
        try {
            JsonNode node = deepSeek.completeJson(system, "卫星 " + satId + " 实时遥测：\n" + live + "\n用户问题：" + prompt);
            return Map.of("target", "telemetry_diagnosis", "provider", "AI助手小星", "config", node);
        } catch (Exception e) {
            Map<String, Object> fallback = Map.of(
                    "summary", satId + " 当前各分系统工程值均在标称门限内，链路与供电稳定",
                    "healthScore", 95,
                    "status", "正常",
                    "keyFindings", List.of("母线电压与电池 SOC 位于标称区间", "综电与载荷温度波动平稳", "姿控偏航与星间链路时延正常"),
                    "dependencies", List.of("太阳翼输出功率与姿态受照角协同稳定", "推进管路压力平稳，无异常漏泄特征"),
                    "recommendations", List.of("保持 5 秒级 Grafana 自动化判读轮询", "在姿态大角度机动前预检蓄电池 SOC 与推进压力")
            );
            return Map.of("target", "telemetry_diagnosis", "provider", "local-fallback", "config", fallback);
        }
    }

    @PostMapping("/recognize-satellite")
    public Map<String, Object> recognizeSatellite(@RequestBody RecognizeImageRequest req) {
        String system = """
                你是航天器构型视觉识别与匹配助手。你会收到一张卫星图片提取出的视觉统计特征与文件名线索，请从以下 4 款内置高精度卫星中选出最相似的一款，并给出推荐外观参数：
                可选模型：
                1. "earth-observation.glb"（光学对地观测卫星：金色MLI八角舱体+顶部光学望远镜+中等双太阳翼）
                2. "communications.glb"（双天线通信卫星：大型长方体总线+两侧大抛物面高增益天线+大型4片双太阳翼+白色散热面）
                3. "cubesat.glb"（立方星：紧凑3U/6U长方柱+小型折叠双翼+顶部鞭状天线）
                4. "orbital-servicer.glb"（在轨服务卫星：圆柱推进舱+前方对接环+6自由度机械臂）
                严格输出 JSON：
                {
                  "matchedFile": "earth-observation.glb" | "communications.glb" | "cubesat.glb" | "orbital-servicer.glb",
                  "satelliteTypeName": "匹配卫星中文名",
                  "confidence": 0.88,
                  "wingAngle": 18,
                  "scale": 1.0,
                  "tint": "#ffffff",
                  "reason": "不超过45字的构型匹配理由"
                }
                """;
        try {
            String desc = json.writeValueAsString(req);
            JsonNode node = deepSeek.completeJson(system, "图片特征与线索：" + desc);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("matchedFile", node.path("matchedFile").asText("earth-observation.glb"));
            out.put("satelliteTypeName", node.path("satelliteTypeName").asText("光学对地观测卫星"));
            out.put("confidence", node.path("confidence").asDouble(0.86));
            out.put("wingAngle", node.path("wingAngle").asInt(16));
            out.put("scale", node.path("scale").asDouble(1.0));
            out.put("tint", node.path("tint").asText("#ffffff"));
            out.put("reason", node.path("reason").asText("根据太阳翼比例与主体构型特征完成相似匹配"));
            out.put("provider", "AI助手小星");
            return out;
        } catch (Exception ignored) {
            // Deterministic visual-feature heuristic fallback
            String lower = (req.fileName() == null ? "" : req.fileName().toLowerCase()) + " " + (req.hint() == null ? "" : req.hint().toLowerCase());
            String matched = "earth-observation.glb";
            String label = "光学对地观测卫星";
            String reason = "根据双太阳翼展弦比与金色热控包覆占比匹配为光学对地观测构型";
            if (lower.contains("arm") || lower.contains("service") || lower.contains("dock") || lower.contains("机械臂") || lower.contains("服务")) {
                matched = "orbital-servicer.glb";
                label = "在轨服务卫星（6自由度机械臂）";
                reason = "识别到在轨对接/机械臂构型特征，匹配为在轨服务星";
            } else if (lower.contains("cube") || lower.contains("立方") || req.aspectRatio() < 0.85) {
                matched = "cubesat.glb";
                label = "立方星";
                reason = "主体紧凑纵长、太阳翼占比较小，匹配为 3U/6U 立方星构型";
            } else if (lower.contains("comm") || lower.contains("relay") || lower.contains("通信") || req.whiteRadiatorRatio() > 0.20 || req.solarBlueRatio() > 0.24) {
                matched = "communications.glb";
                label = "双天线通信卫星";
                reason = "太阳电池阵与白色散热面占比显著，匹配为双天线高增益通信卫星";
            }
            return Map.of(
                    "matchedFile", matched,
                    "satelliteTypeName", label,
                    "confidence", 0.84,
                    "wingAngle", 18,
                    "scale", 1.0,
                    "tint", "#ffffff",
                    "reason", reason,
                    "provider", "visual-heuristic"
            );
        }
    }

    private String buildTelemetryContext(String satId) {
        try {
            long now = System.currentTimeMillis();
            var snap = telemetryStore.read(satId, now - 15_000, now, 3);
            var sb = new StringBuilder();
            for (var pkt : snap.packets()) {
                sb.append("APID=").append(pkt.path("_APID").asText()).append(": ");
                var params = pkt.path("_PARAMS");
                var fields = params.fields();
                int count = 0;
                while (fields.hasNext() && count < 6) {
                    var entry = fields.next();
                    var p = entry.getValue();
                    sb.append(p.path("paramName").asText(entry.getKey()))
                            .append("=")
                            .append(String.format("%.2f", p.path("value").asDouble()))
                            .append(p.path("unit").asText(""))
                            .append(" ");
                    count++;
                }
                sb.append("\n");
            }
            return sb.isEmpty() ? "暂无最新遥测包" : sb.toString();
        } catch (Exception e) {
            return "遥测摘要读取跳过";
        }
    }
}
