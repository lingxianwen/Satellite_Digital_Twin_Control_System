package org.example.satellite.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/containers/runtime")
public class ContainerRuntimeController {
    private static final String MANAGED = "org.satellite.platform.managed";
    private static final String DEMO_IMAGE = "satellite/telemetry-console:1.0";

    private record OnboardProfile(String suffix, String subsystem, String apids, String quota, String memory, String cpus) {}

    private static final Map<String, OnboardProfile> PROFILES = Map.of(
            "obc-telemetry", new OnboardProfile("obc-telemetry", "星务遥测解包与CCSDS总线", "01B0/01B1/01B2", "抗辐射受限 0.25 vCPU / 64 MiB", "64m", "0.25"),
            "payload-ai", new OnboardProfile("payload-ai", "星载光学AI目标识别载荷", "01B3/01B4", "星载算力切片 0.50 vCPU / 96 MiB", "96m", "0.50"),
            "isl-router", new OnboardProfile("isl-router", "激光星间链路 DTN 路由栈", "01A7/01B1", "低抖动路由 0.25 vCPU / 64 MiB", "64m", "0.25"),
            "fdir-guard", new OnboardProfile("fdir-guard", "星上自主健康管理与FDIR自愈", "01B0/01B2/01B3", "高可靠守护 0.25 vCPU / 64 MiB", "64m", "0.25")
    );

    private static final Map<String, List<String>> COMMANDS = Map.ofEntries(
            Map.entry("sat-manifest", List.of("cat", "/opt/satellite/config.json")),
            Map.entry("fdir-selfcheck", List.of("sh", "-c", "echo '[FDIR-OK] rootfs=read-only network=isolated cap=none'; echo \"[UPTIME] $(uptime)\"; df -h /opt/satellite | tail -n 1")),
            Map.entry("apid-route", List.of("sh", "-c", "echo '=== 星载 APID 总线映射 ==='; echo '01B0: 综合电子/母线/载荷'; echo '01B1: GNC定轨/推进压力'; echo '01B2: 姿控四元数/角速度'; echo '01B3: 热控温度'; echo '01B4: 电源/太阳翼'; echo '01A7: 星间链路 RSSI/时延'; cat /opt/satellite/config.json")),
            Map.entry("obc-procs", List.of("ps")),
            Map.entry("mem-budget", List.of("sh", "-c", "head -n 6 /proc/meminfo")),
            Map.entry("fs-baseline", List.of("sh", "-c", "ls -la /opt/satellite; echo '--- 挂载只读基线 ---'; grep ' / ' /proc/mounts | head -n 1")),
            Map.entry("obc-clock", List.of("date", "-u")),
            // 保留基础兼容命令
            Map.entry("pwd", List.of("pwd")),
            Map.entry("ls -la", List.of("ls", "-la")),
            Map.entry("whoami", List.of("whoami")),
            Map.entry("uname -a", List.of("uname", "-a")),
            Map.entry("cat /opt/satellite/config.json", List.of("cat", "/opt/satellite/config.json")),
            Map.entry("ps", List.of("ps")),
            Map.entry("date", List.of("date"))
    );

    private final ObjectMapper json;
    private final List<String> docker;

    public ContainerRuntimeController(ObjectMapper json, @Value("${platform.container.wsl-distro:}") String distro) {
        this.json = json;
        this.docker = distro.isBlank() ? List.of("docker")
                : List.of("wsl.exe", "-d", distro, "-u", "root", "--", "docker");
    }

    public record Engine(String version, int cpus, long memoryBytes, int running, int paused, int stopped, int images, String warning) {}

    public record Entry(
            String id,
            String name,
            String image,
            String state,
            String ports,
            String status,
            String satelliteCode,
            String subsystem,
            String apids,
            String computeProfile,
            String fdirState,
            boolean managed
    ) {}

    @GetMapping("/engine")
    public Engine engine() throws IOException {
        JsonNode data = json.readTree(run(8, "info", "--format", "{{json .}}"));
        String warning = data.path("Warnings").isArray() && !data.path("Warnings").isEmpty()
                ? data.path("Warnings").get(0).asText() : "";
        return new Engine(data.path("ServerVersion").asText(), data.path("NCPU").asInt(), data.path("MemTotal").asLong(),
                data.path("ContainersRunning").asInt(), data.path("ContainersPaused").asInt(),
                data.path("ContainersStopped").asInt(), data.path("Images").asInt(), warning);
    }

    @GetMapping
    public List<Entry> list(@RequestParam(defaultValue = "") String scene,
                            @RequestParam(defaultValue = "") String satellite) throws IOException {
        var args = new ArrayList<>(List.of("ps", "-a", "--no-trunc", "--format", "{{json .}}"));
        if (!scene.isBlank()) args.addAll(List.of("--filter", "label=org.satellite.scene=" + label(scene)));
        if (!satellite.isBlank()) args.addAll(List.of("--filter", "label=org.satellite.satellite=" + label(satellite)));
        var containers = new ArrayList<Entry>();
        for (String line : run(8, args.toArray(String[]::new)).lines().filter(s -> !s.isBlank()).toList()) {
            JsonNode item = json.readTree(line);
            Map<String, String> labels = parseLabels(item.path("Labels").asText(""));
            boolean isManaged = "true".equals(labels.get(MANAGED));
            String satCode = labels.getOrDefault("org.satellite.satellite", isManaged ? "LOCAL-01" : "地面未绑定");
            String subsystem = labels.getOrDefault("org.satellite.subsystem", isManaged ? "星务遥测解包与CCSDS总线" : "通用容器");
            String apids = labels.getOrDefault("org.satellite.apids", isManaged ? "01B0/01B1/01B2" : "—");
            String quota = labels.getOrDefault("org.satellite.quota", isManaged ? "抗辐射受限 0.25 vCPU / 64 MiB" : "标准宿主机配额");
            String fdir = isManaged
                    ? ("running".equals(item.path("State").asText()) ? "FDIR 守护在线" : "已停机待命")
                    : "未纳管";
            containers.add(new Entry(
                    item.path("ID").asText(), item.path("Names").asText(), item.path("Image").asText(),
                    item.path("State").asText(), item.path("Ports").asText(), item.path("Status").asText(),
                    satCode, subsystem, apids, quota, fdir, isManaged
            ));
        }
        return containers;
    }

    @GetMapping("/{id}")
    public Map<String, Object> details(@PathVariable String id) throws IOException {
        var item = inspect(id);
        var state = item.path("State");
        var config = item.path("Config");
        var hostConfig = item.path("HostConfig");
        var labels = config.path("Labels");
        JsonNode stats = json.createObjectNode();
        if (state.path("Running").asBoolean() && !state.path("Paused").asBoolean()) {
            stats = json.readTree(run(8, "stats", "--no-stream", "--format", "{{json .}}", id));
        }
        boolean isManaged = managed(item);
        long memBytes = hostConfig.path("Memory").asLong(0);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", item.path("Id").asText());
        out.put("name", item.path("Name").asText().replaceFirst("^/", ""));
        out.put("image", config.path("Image").asText());
        out.put("command", config.path("Cmd").isMissingNode() ? List.of() : config.path("Cmd"));
        out.put("ports", item.path("NetworkSettings").path("Ports").isMissingNode() ? Map.of() : item.path("NetworkSettings").path("Ports"));
        out.put("state", state.path("Status").asText());
        out.put("created", item.path("Created").asText());
        out.put("started", state.path("StartedAt").asText());
        out.put("finished", state.path("FinishedAt").asText());
        out.put("cpu", stats.path("CPUPerc").asText("—"));
        out.put("memory", stats.path("MemUsage").asText("—"));
        out.put("managed", isManaged);
        out.put("satelliteCode", labels.path("org.satellite.satellite").asText(isManaged ? "LOCAL-01" : "地面未绑定"));
        out.put("subsystem", labels.path("org.satellite.subsystem").asText(isManaged ? "星务遥测解包与CCSDS总线" : "通用容器"));
        out.put("apids", labels.path("org.satellite.apids").asText(isManaged ? "01B0/01B1/01B2" : "—"));
        out.put("computeProfile", labels.path("org.satellite.quota").asText(isManaged ? "抗辐射受限 0.25 vCPU / 64 MiB" : "标准配额"));
        out.put("fdirState", isManaged && state.path("Running").asBoolean() ? "FDIR 守护在线（只读隔离）" : (isManaged ? "已停机待命" : "未纳管"));
        out.put("readOnlyRootfs", hostConfig.path("ReadonlyRootfs").asBoolean(false));
        out.put("networkMode", hostConfig.path("NetworkMode").asText("default"));
        out.put("memoryLimitMb", memBytes > 0 ? Math.round(memBytes / (1024.0 * 1024.0)) : 0);
        out.put("pidsLimit", hostConfig.path("PidsLimit").asInt(0));
        return out;
    }

    @PostMapping("/demo")
    public Map<String, String> createDemo(@RequestBody(required = false) Map<String, String> request) throws IOException {
        String rawSat = request != null ? request.getOrDefault("satellite", "LOCAL-01").trim() : "LOCAL-01";
        final String sat = (rawSat.isBlank() || !rawSat.matches("[A-Za-z0-9_-]{1,40}")) ? "LOCAL-01" : rawSat;
        String profileKey = request != null ? request.getOrDefault("profile", "obc-telemetry").trim() : "obc-telemetry";
        OnboardProfile profile = PROFILES.getOrDefault(profileKey, PROFILES.get("obc-telemetry"));
        String containerName = "sat-" + sat.toLowerCase().replaceAll("[^a-z0-9-]", "-") + "-" + profile.suffix();

        String id = list("", "").stream()
                .filter(item -> containerName.equals(item.name()) || ("obc-telemetry".equals(profileKey) && "satellite-telemetry-console".equals(item.name()) && "LOCAL-01".equals(sat)))
                .map(Entry::id)
                .findFirst().orElse("");
        if (!id.isEmpty()) {
            var item = managedContainer(id);
            if (!item.path("State").path("Running").asBoolean()) run(10, "start", id);
            return Map.of("id", id, "name", containerName);
        }
        String created = run(12, "run", "-d", "--pull", "never", "--name", containerName,
                "--label", MANAGED + "=true",
                "--label", "org.satellite.satellite=" + sat,
                "--label", "org.satellite.subsystem=" + profile.subsystem(),
                "--label", "org.satellite.apids=" + profile.apids(),
                "--label", "org.satellite.quota=" + profile.quota(),
                "--label", "org.satellite.fdir=active",
                "--network", "none", "--read-only",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--memory", profile.memory(), "--cpus", profile.cpus(), "--pids-limit", "32", DEMO_IMAGE);
        return Map.of("id", created.strip(), "name", containerName);
    }

    @PostMapping("/{id}/action")
    public Map<String, String> action(@PathVariable String id, @RequestBody Map<String, String> request) throws IOException {
        managedContainer(id);
        String action = request.getOrDefault("action", "");
        if (!List.of("start", "stop", "restart", "pause", "unpause", "rm").contains(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "未知容器操作");
        }
        return Map.of("output", run(15, action, id));
    }

    @PostMapping("/{id}/exec")
    public Map<String, String> exec(@PathVariable String id, @RequestBody Map<String, String> request) throws IOException {
        var item = managedContainer(id);
        if (!item.path("State").path("Running").asBoolean() || item.path("State").path("Paused").asBoolean()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请先启动星载容器或恢复运行");
        }
        String command = request.getOrDefault("command", "").strip().replaceAll("\\s+", " ");
        List<String> tokens = COMMANDS.get(command);
        if (tokens == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入星务调试台支持的白名单命令");
        var args = new ArrayList<>(List.of("exec", id));
        args.addAll(tokens);
        return Map.of("output", run(5, args.toArray(String[]::new)));
    }

    private static Map<String, String> parseLabels(String raw) {
        Map<String, String> map = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) return map;
        for (String pair : raw.split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        return map;
    }

    private JsonNode managedContainer(String id) throws IOException {
        JsonNode item = inspect(id);
        if (!managed(item)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅可操作本系统纳管的星载载荷容器");
        return item;
    }

    private static boolean managed(JsonNode item) {
        return "true".equals(item.path("Config").path("Labels").path(MANAGED).asText());
    }

    private JsonNode inspect(String id) throws IOException {
        if (!id.matches("[a-f0-9]{12,64}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "容器编号无效");
        return json.readTree(run(8, "inspect", "--type", "container", "--format", "{{json .}}", id));
    }

    private static String label(String value) {
        if (!value.matches("[A-Za-z0-9_-]{1,120}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "筛选编号无效");
        return value;
    }

    private String run(int seconds, String... arguments) {
        var command = new ArrayList<>(docker);
        command.addAll(List.of(arguments));
        Process process;
        try {
            process = new ProcessBuilder(command).start();
        } catch (IOException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Docker 运行服务未启动");
        }
        try {
            var reader = CompletableFuture.supplyAsync(() -> read(process.getInputStream()));
            var errors = CompletableFuture.supplyAsync(() -> read(process.getErrorStream()));
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Docker 响应超时");
            }
            String out = reader.get(2, TimeUnit.SECONDS).strip();
            if (process.exitValue() != 0) {
                String detail = errors.get(2, TimeUnit.SECONDS).lines().reduce((a, b) -> b).orElse("Docker 命令失败");
                throw new ResponseStatusException(HttpStatus.CONFLICT, detail.length() > 240 ? detail.substring(0, 240) : detail);
            }
            if (List.of(arguments).contains("--format")) {
                return out.lines().map(String::strip).filter(line -> line.startsWith("{")).reduce((a, b) -> a + "\n" + b).orElse("");
            }
            return out;
        } catch (ResponseStatusException error) {
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Docker 请求中断");
        } catch (Exception error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Docker 响应读取失败");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static String read(InputStream stream) {
        try (stream) {
            return new String(stream.readNBytes(1_048_576), StandardCharsets.UTF_8).replace("\u0000", "");
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
