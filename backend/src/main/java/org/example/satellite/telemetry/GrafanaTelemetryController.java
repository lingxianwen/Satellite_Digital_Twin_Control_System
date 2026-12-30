package org.example.satellite.telemetry;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.*;

@RestController
public class GrafanaTelemetryController {

    private static final Map<String, String> FIELDS = Map.ofEntries(
            Map.entry("TMEZD01002", "busVoltage"),
            Map.entry("POWER_BUS_CURRENT", "busCurrent"),
            Map.entry("TMEZD01005", "processorLoad"),
            Map.entry("TMEZD01140", "telemetryRate"),
            Map.entry("ORBIT_ALTITUDE", "altitude"),
            Map.entry("TMEZD01088", "electronicsTemperature"),
            Map.entry("TMEZD01071", "batteryTemperature"),
            Map.entry("TMEZD01085", "payloadTemperature"),
            Map.entry("TMEZD01076", "propellantTemperature"),
            Map.entry("TMEZD01077", "propellant"),
            Map.entry("POWER_BATTERY_SOC", "batterySoc"),
            Map.entry("POWER_SOLAR_OUTPUT", "solarPower"),
            Map.entry("LINK_RSSI", "rssi"),
            Map.entry("LINK_DELAY", "delay"),
            Map.entry("TMEZD01247", "linkUtil"),
            Map.entry("TMEZD01093", "storageUtil"),
            Map.entry("ATT_ROLL", "roll"),
            Map.entry("ATT_PITCH", "pitch"),
            Map.entry("ATT_YAW", "yaw"),
            Map.entry("TMEGNC2049", "qW"),
            Map.entry("TMEGNC2050", "qX"),
            Map.entry("TMEGNC2051", "qY"),
            Map.entry("TMEGNC2052", "qZ"),
            Map.entry("TMEGNC2053", "omegaRoll"),
            Map.entry("TMEGNC2054", "omegaPitch"),
            Map.entry("TMEGNC2055", "omegaYaw"),
            Map.entry("TMEGNC1076", "pressure1"),
            Map.entry("TMEGNC1077", "pressure2"),
            Map.entry("TMEGNC1078", "pressure3")
    );

    private record RuleSpec(String code, String name, String unit, String subsystem,
                            double minNominal, double maxNominal, double minAlarm, double maxAlarm,
                            String hint) {}

    private record DepLink(String code, String relation, String reason) {}

    private static final Map<String, RuleSpec> RULES = Map.ofEntries(
            Map.entry("ATT_YAW", new RuleSpec("ATT_YAW", "偏航姿态角", "°", "GNC姿控", -180, 180, -185, 185, "检查偏航飞轮卸载与推进姿态控制律")),
            Map.entry("ATT_ROLL", new RuleSpec("ATT_ROLL", "滚转姿态角", "°", "GNC姿控", -2.5, 2.5, -5.0, 5.0, "核查滚转通道星敏定姿精度与反作用轮力矩")),
            Map.entry("ATT_PITCH", new RuleSpec("ATT_PITCH", "俯仰姿态角", "°", "GNC姿控", -2.0, 2.0, -4.5, 4.5, "核查俯仰轴扰动力矩及地平仪基准")),
            Map.entry("TMEGNC2055", new RuleSpec("TMEGNC2055", "偏航角速度", "°/s", "GNC姿控", -0.15, 0.15, -0.5, 0.5, "确认是否处于大角度机动或推进点火阶段")),
            Map.entry("TMEGNC1076", new RuleSpec("TMEGNC1076", "推进系统压力 1", "MPa", "推进系统", 2.55, 3.05, 2.2, 3.4, "检查氦气增压阀状态与管路压降")),
            Map.entry("TMEGNC1077", new RuleSpec("TMEGNC1077", "推进系统压力 2", "MPa", "推进系统", 2.45, 2.95, 2.1, 3.3, "对比压力1/2差值排查单路传感器漂移")),
            Map.entry("TMEGNC1078", new RuleSpec("TMEGNC1078", "推进系统压力 3", "MPa", "推进系统", 2.35, 2.85, 2.0, 3.2, "核查下游推力室前阀密封性")),
            Map.entry("TMEZD01077", new RuleSpec("TMEZD01077", "推进剂余量", "%", "推进系统", 25, 100, 12, 100, "评估后续变轨ΔV预算与推进剂剩余寿命")),
            Map.entry("TMEZD01076", new RuleSpec("TMEZD01076", "推进剂温度", "°C", "热控/推进", 15, 30, 8, 38, "调整推进管路电加热器控温门限")),
            Map.entry("TMEZD01002", new RuleSpec("TMEZD01002", "母线电压", "V", "供配电", 27.0, 29.2, 25.5, 30.5, "检查太阳翼分流调节器与蓄电池充放电开关")),
            Map.entry("POWER_BATTERY_SOC", new RuleSpec("POWER_BATTERY_SOC", "蓄电池荷电状态", "%", "供配电", 65, 96, 45, 100, "地影期降低大功率载荷占空比防止过放")),
            Map.entry("POWER_BUS_CURRENT", new RuleSpec("POWER_BUS_CURRENT", "母线电流", "A", "供配电", 1.5, 3.4, 0.5, 4.5, "排查星载载荷短路或瞬态峰值功耗")),
            Map.entry("POWER_SOLAR_OUTPUT", new RuleSpec("POWER_SOLAR_OUTPUT", "太阳翼输出功率", "W", "供配电", 68, 108, 45, 125, "核查太阳翼对日定向角及姿态偏航遮挡")),
            Map.entry("TMEZD01085", new RuleSpec("TMEZD01085", "载荷温度", "°C", "热控系统", 12, 40, 0, 48, "载荷温度接近门限，建议开启辐射散热或降频")),
            Map.entry("TMEZD01088", new RuleSpec("TMEZD01088", "综合电子温度", "°C", "热控系统", 15, 38, 5, 45, "核查星务机箱热管导热与CPU功耗")),
            Map.entry("TMEZD01071", new RuleSpec("TMEZD01071", "蓄电池温度", "°C", "热控系统", 15, 35, 5, 42, "调节蓄电池控温回路保持最佳化学活性")),
            Map.entry("TMEZD01005", new RuleSpec("TMEZD01005", "星务处理器负载", "%", "星务系统", 10, 65, 0, 85, "检查星载容器算力切片与遥测解包队列")),
            Map.entry("TMEZD01140", new RuleSpec("TMEZD01140", "遥测数据速率", "kb/s", "数传系统", 260, 500, 120, 620, "排查数传缓存拥塞或编码调制模式切换")),
            Map.entry("LINK_RSSI", new RuleSpec("LINK_RSSI", "接收信号强度", "dBm", "通信链路", -72, -58, -82, -48, "核查星间天线指向与姿态角偏差")),
            Map.entry("LINK_DELAY", new RuleSpec("LINK_DELAY", "链路时延", "ms", "通信链路", 10, 24, 5, 35, "检查星间激光链路由跳数与距离变化")),
            Map.entry("TMEZD01247", new RuleSpec("TMEZD01247", "链路利用率", "", "通信链路", 0.20, 0.80, 0.05, 0.95, "动态调整下行优先队列避免遥测丢包"))
    );

    private static final Map<String, List<DepLink>> DEPENDENCIES = Map.of(
            "ATT_YAW", List.of(
                    new DepLink("ATT_ROLL", "同源耦合", "三轴姿态耦合通道，交叉检验定姿一致性"),
                    new DepLink("ATT_PITCH", "同源耦合", "俯仰扰动会直接引起载荷指向偏移"),
                    new DepLink("TMEGNC1076", "上游驱动", "推进系统喷气点火产生偏航控制力矩"),
                    new DepLink("POWER_SOLAR_OUTPUT", "下游影响", "偏航姿态角决定太阳翼受照面积与发电功率"),
                    new DepLink("LINK_RSSI", "下游影响", "偏航指向偏差会导致星间/星地信号衰减")
            ),
            "TMEZD01002", List.of(
                    new DepLink("POWER_SOLAR_OUTPUT", "上游驱动", "太阳电池阵输入功率直接决定母线供电裕度"),
                    new DepLink("POWER_BATTERY_SOC", "上游驱动", "蓄电池电量决定地影期母线稳压能力"),
                    new DepLink("POWER_BUS_CURRENT", "同源耦合", "载荷电流突增会拉低母线电压"),
                    new DepLink("TMEZD01071", "下游影响", "大电流充放电将引起蓄电池温升")
            ),
            "TMEZD01085", List.of(
                    new DepLink("TMEZD01005", "上游驱动", "星载处理器高负载直接增加载荷发热量"),
                    new DepLink("TMEZD01140", "上游驱动", "高速数传与成像载荷工作拉升功耗与温度"),
                    new DepLink("TMEZD01088", "同源耦合", "综合电子机箱与载荷共平台热传导"),
                    new DepLink("TMEZD01071", "下游影响", "热平衡偏移可能波及邻近蓄电池舱温度")
            ),
            "TMEGNC1076", List.of(
                    new DepLink("TMEGNC1077", "同源耦合", "双路压力传感器冗余比对，剔除单点故障"),
                    new DepLink("TMEGNC1078", "同源耦合", "下游管路压力反映推力室阀门开度"),
                    new DepLink("TMEZD01077", "上游驱动", "推进剂余量消耗决定气枕空间与压降趋势"),
                    new DepLink("TMEZD01076", "上游驱动", "储箱推进剂温度升高会导致饱和蒸气压上升"),
                    new DepLink("ATT_YAW", "下游影响", "推力器点火响应最终体现为卫星偏航机动")
            ),
            "LINK_RSSI", List.of(
                    new DepLink("ATT_YAW", "上游驱动", "卫星偏航指向精度直接影响天线波束对准"),
                    new DepLink("ATT_PITCH", "上游驱动", "俯仰偏移导致星间激光/微波链路增益下降"),
                    new DepLink("LINK_DELAY", "下游影响", "信号质量下降伴随重传增多与时延波动"),
                    new DepLink("TMEZD01247", "下游影响", "弱信号链路迫使调制降阶并推高利用率")
            )
    );

    private final LocalTelemetryStore store;
    private final byte[] token;

    public GrafanaTelemetryController(LocalTelemetryStore store, @Value("${platform.grafana.token:}") String token) {
        this.store = store;
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    private void verifyGrafana(String supplied, HttpServletRequest request) throws IOException {
        if (token.length < 24 || !InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress()
                || !MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Grafana 数据源凭据无效");
        }
    }

    private static String normalizeTargetParam(String param) {
        if (param == null || !DEPENDENCIES.containsKey(param.trim())) return "ATT_YAW";
        return param.trim();
    }

    @GetMapping("/api/telemetry/grafana/series")
    public List<Map<String, Object>> series(@RequestHeader(name = "X-Satellite-Grafana", defaultValue = "") String supplied,
                                            @RequestParam String satellite, @RequestParam long from, @RequestParam long to,
                                            HttpServletRequest request) throws SQLException, IOException {
        verifyGrafana(supplied, request);
        if (!LocalTelemetryStore.validSatellite(satellite) || from < 0 || to <= from) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的遥测卫星或时间范围");
        }
        return buildTimeSeries(satellite, from, to);
    }

    @GetMapping("/api/telemetry/grafana/dependencies")
    public List<Map<String, Object>> dependencies(@RequestHeader(name = "X-Satellite-Grafana", defaultValue = "") String supplied,
                                                  @RequestParam String satellite,
                                                  @RequestParam(defaultValue = "ATT_YAW") String param,
                                                  @RequestParam long from, @RequestParam long to,
                                                  HttpServletRequest request) throws SQLException, IOException {
        verifyGrafana(supplied, request);
        if (!LocalTelemetryStore.validSatellite(satellite) || from < 0 || to <= from) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的遥测卫星或时间范围");
        }
        String target = normalizeTargetParam(param);
        List<DepLink> links = DEPENDENCIES.get(target);
        List<JsonNode> packets = store.read(satellite, Math.max(from - 1, to - 3_600_001), to, 1200).packets();
        Map<String, Map<String, Double>> byTime = extractParamTimeline(packets);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var entry : byTime.entrySet()) {
            Map<String, Double> vals = entry.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", entry.getKey());
            if (vals.containsKey(target)) {
                row.put("targetEnv", envelopePct(target, vals.get(target)));
            }
            for (int i = 0; i < Math.min(4, links.size()); i++) {
                String depCode = links.get(i).code();
                if (vals.containsKey(depCode)) {
                    row.put("dep" + (i + 1) + "Env", envelopePct(depCode, vals.get(depCode)));
                }
            }
            rows.add(row);
        }
        return rows;
    }

    @GetMapping("/api/telemetry/grafana/interpretation")
    public List<Map<String, Object>> interpretation(@RequestHeader(name = "X-Satellite-Grafana", defaultValue = "") String supplied,
                                                    @RequestParam String satellite,
                                                    @RequestParam(defaultValue = "ATT_YAW") String param,
                                                    @RequestParam long from, @RequestParam long to,
                                                    HttpServletRequest request) throws SQLException, IOException {
        verifyGrafana(supplied, request);
        if (!LocalTelemetryStore.validSatellite(satellite) || from < 0 || to <= from) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的遥测卫星或时间范围");
        }
        return evaluateChain(satellite, normalizeTargetParam(param), from, to).items();
    }

    @GetMapping("/api/telemetry/grafana/summary")
    public List<Map<String, Object>> summary(@RequestHeader(name = "X-Satellite-Grafana", defaultValue = "") String supplied,
                                             @RequestParam String satellite,
                                             @RequestParam(defaultValue = "ATT_YAW") String param,
                                             @RequestParam long from, @RequestParam long to,
                                             HttpServletRequest request) throws SQLException, IOException {
        verifyGrafana(supplied, request);
        if (!LocalTelemetryStore.validSatellite(satellite) || from < 0 || to <= from) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的遥测卫星或时间范围");
        }
        return List.of(evaluateChain(satellite, normalizeTargetParam(param), from, to).summary());
    }

    /**
     * 前端会话认证的遥测依赖查询与自动化判读接口（与 Grafana 规则引擎完全同源）
     */
    @GetMapping("/api/telemetry/local/analysis")
    public Map<String, Object> localAnalysis(@RequestParam(defaultValue = "LOCAL-01") String satellite,
                                             @RequestParam(defaultValue = "ATT_YAW") String param,
                                             @RequestParam(defaultValue = "15") int minutes) throws SQLException, IOException {
        if (!LocalTelemetryStore.validSatellite(satellite)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的本地遥测卫星");
        }
        long to = System.currentTimeMillis();
        long from = to - Math.max(1, Math.min(60, minutes)) * 60_000L;
        String target = normalizeTargetParam(param);
        EvalResult eval = evaluateChain(satellite, target, from, to);

        List<Map<String, String>> available = new ArrayList<>();
        for (String key : List.of("ATT_YAW", "TMEZD01002", "TMEZD01085", "TMEGNC1076", "LINK_RSSI")) {
            RuleSpec r = RULES.get(key);
            available.add(Map.of("code", key, "name", r.name(), "subsystem", r.subsystem()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("satellite", satellite);
        out.put("targetParam", target);
        out.put("targetName", RULES.get(target).name());
        out.put("summary", eval.summary());
        out.put("items", eval.items());
        out.put("availableParams", available);
        return out;
    }

    private List<Map<String, Object>> buildTimeSeries(String satellite, long from, long to) throws SQLException, IOException {
        var rows = new LinkedHashMap<String, Map<String, Object>>();
        var packets = store.read(satellite, Math.max(from - 1, to - 3_600_001), to, 3601).packets();
        for (var packet : packets) {
            String time = packet.path("_TIME").asText();
            var row = rows.computeIfAbsent(time, key -> {
                var fields = new LinkedHashMap<String, Object>();
                fields.put("time", key);
                return fields;
            });
            var parameters = packet.path("_PARAMS");
            for (var field : FIELDS.entrySet()) {
                var value = parameters.path(field.getKey()).path("value");
                if (value.isNumber()) row.put(field.getValue(), value.asDouble());
            }
        }
        return List.copyOf(rows.values());
    }

    private Map<String, Map<String, Double>> extractParamTimeline(List<JsonNode> packets) {
        var byTime = new LinkedHashMap<String, Map<String, Double>>();
        for (var packet : packets) {
            String time = packet.path("_TIME").asText();
            var map = byTime.computeIfAbsent(time, k -> new LinkedHashMap<>());
            var params = packet.path("_PARAMS");
            var fields = params.fields();
            while (fields.hasNext()) {
                var e = fields.next();
                var v = e.getValue().path("value");
                if (v.isNumber()) map.put(e.getKey(), v.asDouble());
            }
        }
        return byTime;
    }

    private record EvalResult(Map<String, Object> summary, List<Map<String, Object>> items) {}

    private EvalResult evaluateChain(String satellite, String target, long from, long to) throws SQLException, IOException {
        List<JsonNode> packets = store.read(satellite, Math.max(from - 1, to - 3_600_001), to, 1200).packets();
        Map<String, List<Double>> series = new LinkedHashMap<>();
        for (var packet : packets) {
            var params = packet.path("_PARAMS");
            var it = params.fields();
            while (it.hasNext()) {
                var e = it.next();
                var v = e.getValue().path("value");
                if (v.isNumber()) {
                    series.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(v.asDouble());
                }
            }
        }

        List<DepLink> chain = new ArrayList<>();
        chain.add(new DepLink(target, "核心判读目标", "当前选定的主判读遥测参数"));
        chain.addAll(DEPENDENCIES.getOrDefault(target, List.of()));

        List<Map<String, Object>> items = new ArrayList<>();
        int warningCount = 0;
        int alarmCount = 0;
        double scoreSum = 0;
        List<String> abnormalNames = new ArrayList<>();

        for (DepLink link : chain) {
            RuleSpec rule = RULES.get(link.code());
            if (rule == null) continue;
            List<Double> values = series.getOrDefault(link.code(), List.of());
            double latest = values.isEmpty() ? Double.NaN : values.get(values.size() - 1);
            double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(Double.NaN);
            double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(Double.NaN);
            double avg = values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
            double env = Double.isFinite(latest) ? envelopePct(link.code(), latest) : 0;

            String status;
            int score;
            String diagnosis;
            if (!Double.isFinite(latest)) {
                status = "无数据";
                score = 60;
                diagnosis = "查询窗口内暂无遥测样本，请检查 APID 下行通道";
            } else if (latest < rule.minAlarm() || latest > rule.maxAlarm()) {
                status = "告警";
                score = 42;
                alarmCount++;
                abnormalNames.add(rule.name() + "(越限告警)");
                diagnosis = String.format("当前值 %.2f%s 超出告警红线 [%.2f, %.2f]；%s",
                        latest, rule.unit(), rule.minAlarm(), rule.maxAlarm(), link.reason());
            } else if (latest < rule.minNominal() || latest > rule.maxNominal() || Math.abs(env) >= 85.0) {
                status = "注意";
                score = 78;
                warningCount++;
                abnormalNames.add(rule.name() + "(逼近边界)");
                diagnosis = String.format("当前值 %.2f%s 逼近或略超标称区间 [%.2f, %.2f]（包络 %.0f%%）；%s",
                        latest, rule.unit(), rule.minNominal(), rule.maxNominal(), env, link.reason());
            } else {
                status = "正常";
                score = (int) Math.round(Math.max(86, 100 - Math.abs(env) * 0.14));
                diagnosis = String.format("运行在标称包络内（包络 %.0f%%），与上下游联动稳定", env);
            }
            scoreSum += score;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("relation", link.relation());
            row.put("paramCode", rule.code());
            row.put("paramName", rule.name());
            row.put("subsystem", rule.subsystem());
            row.put("latestValue", Double.isFinite(latest) ? round2(latest) : null);
            row.put("unit", rule.unit());
            row.put("minValue", Double.isFinite(min) ? round2(min) : null);
            row.put("maxValue", Double.isFinite(max) ? round2(max) : null);
            row.put("avgValue", Double.isFinite(avg) ? round2(avg) : null);
            row.put("nominalRange", String.format("%.2f ~ %.2f %s", rule.minNominal(), rule.maxNominal(), rule.unit()).trim());
            row.put("envelopePct", round2(env));
            row.put("status", status);
            row.put("score", score);
            row.put("diagnosis", diagnosis);
            row.put("suggestion", "正常".equals(status) ? "保持常规 5s 周期巡检" : rule.hint());
            items.add(row);
        }

        int overallScore = items.isEmpty() ? 100 : (int) Math.round(scoreSum / items.size());
        String overallStatus = alarmCount > 0 ? "告警" : (warningCount > 0 ? "注意" : "健康");
        String conclusion = abnormalNames.isEmpty()
                ? String.format("%s 的「%s」及全部 %d 项上下游依赖参数均在标称包络内，链路与分系统耦合正常。",
                satellite, RULES.get(target).name(), items.size() - 1)
                : String.format("%s 在「%s」依赖链检测到 %d 项关注/越限指标：%s，建议优先结合上下游趋势核查根因。",
                satellite, RULES.get(target).name(), abnormalNames.size(), String.join("、", abnormalNames));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("satellite", satellite);
        summary.put("targetCode", target);
        summary.put("targetName", RULES.get(target).name());
        summary.put("overallScore", overallScore);
        summary.put("overallStatus", overallStatus);
        summary.put("alarmCount", alarmCount);
        summary.put("warningCount", warningCount + alarmCount);
        summary.put("dependencyCount", Math.max(0, items.size() - 1));
        summary.put("conclusion", conclusion);
        return new EvalResult(summary, items);
    }

    private static double envelopePct(String code, double value) {
        RuleSpec r = RULES.get(code);
        if (r == null) return 0;
        double center = (r.minNominal() + r.maxNominal()) / 2.0;
        double half = Math.max(1e-6, (r.maxNominal() - r.minNominal()) / 2.0);
        return round2(((value - center) / half) * 100.0);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
