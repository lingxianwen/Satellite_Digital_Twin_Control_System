package org.example.satellite.platform;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/simulation/scenes")
public class SceneController {
    private static final Set<String> MODES = Set.of("ordinary", "proximity", "formation", "custom");
    private static final Set<String> TYPES = Set.of("mission", "engineering", "external");
    private static final String ASSET_AREA = "scene-assets";
    private static final Map<String, String> ASSET_EXTENSIONS = Map.of(
            "icon", "png|jpg|jpeg|gif|webp|bmp", "model", "glb|gltf",
            "tle", "tle|txt|2le|3le", "command", "xls|xlsx|csv|txt|json|xml",
            "telemetry", "xls|xlsx|csv|txt|json|xml");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PlatformFiles files;
    private final TransactionTemplate transaction;
    private final TwinEventController events;
    private volatile boolean runtimeTableReady = false;

    public SceneController(JdbcTemplate jdbc, ObjectMapper json, PlatformFiles files,
                           TransactionTemplate transaction, TwinEventController events) {
        this.jdbc = jdbc;
        this.json = json;
        this.files = files;
        this.transaction = transaction;
        this.events = events;
    }

    private void ensureRuntimeTable() {
        if (runtimeTableReady) return;
        synchronized (this) {
            if (runtimeTableReady) return;
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS platform_scene_runtime (
                        scene_id VARCHAR(64) PRIMARY KEY,
                        state VARCHAR(16) NOT NULL,
                        speed DOUBLE NOT NULL,
                        clock_ms BIGINT NOT NULL,
                        last_tick_ms BIGINT NOT NULL,
                        steps BIGINT NOT NULL DEFAULT 0,
                        samples_json TEXT NOT NULL,
                        updated_at_ms BIGINT NOT NULL
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            runtimeTableReady = true;
        }
    }

    @GetMapping("/runtimes")
    public Map<String, ObjectNode> listRuntimes() {
        ensureRuntimeTable();
        Map<String, ObjectNode> result = new LinkedHashMap<>();
        jdbc.query("""
                SELECT scene_id, state, speed, clock_ms, last_tick_ms, steps, samples_json
                FROM platform_scene_runtime
                ORDER BY updated_at_ms DESC
                """, (row, idx) -> {
            ObjectNode node = json.createObjectNode();
            node.put("state", row.getString("state"));
            node.put("speed", row.getDouble("speed"));
            node.put("clock", row.getLong("clock_ms"));
            node.put("lastTick", row.getLong("last_tick_ms"));
            node.put("steps", row.getLong("steps"));
            try {
                node.set("samples", json.readTree(row.getString("samples_json")));
            } catch (Exception ignored) {
                node.putArray("samples");
            }
            result.put(row.getString("scene_id"), node);
            return node;
        });
        return result;
    }

    @PutMapping("/{id}/runtime")
    public ObjectNode saveRuntime(@PathVariable String id, @RequestBody ObjectNode body) {
        ensureRuntimeTable();
        if (jdbc.queryForList("SELECT id FROM platform_scene WHERE id = ?", String.class, id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "场景不存在");
        }
        String state = body.path("state").asText("idle");
        if (!Set.of("idle", "running", "paused").contains(state)) {
            throw invalid("无效的场景运行状态");
        }
        double speed = body.path("speed").asDouble(1.0);
        if (!Double.isFinite(speed) || speed <= 0 || speed > 64) speed = 1.0;
        long clockMs = body.path("clock").asLong(System.currentTimeMillis());
        long lastTickMs = body.path("lastTick").asLong(System.currentTimeMillis());
        long steps = Math.max(0, body.path("steps").asLong(0));
        String samplesJson = body.has("samples") && body.get("samples").isArray()
                ? body.get("samples").toString() : "[]";
        if (samplesJson.length() > 64_000) samplesJson = "[]";
        long now = System.currentTimeMillis();
        jdbc.update("""
                INSERT INTO platform_scene_runtime
                    (scene_id, state, speed, clock_ms, last_tick_ms, steps, samples_json, updated_at_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    state = VALUES(state),
                    speed = VALUES(speed),
                    clock_ms = VALUES(clock_ms),
                    last_tick_ms = VALUES(last_tick_ms),
                    steps = VALUES(steps),
                    samples_json = VALUES(samples_json),
                    updated_at_ms = VALUES(updated_at_ms)
                """, id, state, speed, clockMs, lastTickMs, steps, samplesJson, now);
        ObjectNode out = json.createObjectNode();
        out.put("state", state);
        out.put("speed", speed);
        out.put("clock", clockMs);
        out.put("lastTick", lastTickMs);
        out.put("steps", steps);
        try {
            out.set("samples", json.readTree(samplesJson));
        } catch (Exception ignored) {
            out.putArray("samples");
        }
        events.broadcast("runtime:updated", Map.of("sceneId", id, "runtime", out));
        events.broadcast("scene:updated", Map.of("sceneId", id));
        return out;
    }

    @DeleteMapping("/{id}/runtime")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRuntime(@PathVariable String id) {
        ensureRuntimeTable();
        jdbc.update("DELETE FROM platform_scene_runtime WHERE scene_id = ?", id);
        events.broadcast("runtime:updated", Map.of("sceneId", id));
        events.broadcast("scene:updated", Map.of("sceneId", id));
    }

    @GetMapping
    public List<ObjectNode> list() {
        return jdbc.query("SELECT * FROM platform_scene ORDER BY created_at_ms DESC", this::readScene);
    }

    @GetMapping("/current")
    public ResponseEntity<ObjectNode> current() {
        return jdbc.query("SELECT s.* FROM platform_active_scene a JOIN platform_scene s ON a.scene_id = s.id WHERE a.id = 1",
                this::readScene).stream().findFirst().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/{id}/select")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void select(@PathVariable String id) {
        if (jdbc.queryForList("SELECT id FROM platform_scene WHERE id = ?", String.class, id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "场景不存在");
        }
        jdbc.update("""
                INSERT INTO platform_active_scene (id, scene_id)
                VALUES (1, ?) ON DUPLICATE KEY UPDATE scene_id = ?
                """, id, id);
        events.broadcast("scene:updated", Map.of("sceneId", id));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ObjectNode save(@PathVariable String id, @RequestBody ObjectNode scene, HttpServletRequest request) {
        validate(id, scene);
        var user = PlatformSession.current(request);
        String name = scene.path("name").asText();
        long domainId = scene.path("domainId").asLong();
        long when = System.currentTimeMillis();
        long revision = scene.path("revision").asLong();
        try {
            if (revision == 0) {
                jdbc.update("""
                        INSERT INTO platform_scene
                        (id, name, domain_id, configuration, created_at_ms, created_by, updated_at_ms, updated_by)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """, id, name, domainId, scene.toString(), when, user.username(), when, user.username());
            } else {
                int changed = jdbc.update("""
                        UPDATE platform_scene
                        SET configuration = ?, revision = revision + 1, updated_at_ms = ?, updated_by = ?
                        WHERE id = ? AND revision = ? AND name = ? AND domain_id = ?
                        """, scene.toString(), when, user.username(), id, revision, name, domainId);
                if (changed == 0) throw stale();
            }
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "场景名称、域 ID 或编号已存在");
        }
        ObjectNode saved = jdbc.queryForObject("SELECT * FROM platform_scene WHERE id = ?", this::readScene, id);
        events.broadcast("scene:updated", Map.of("sceneId", id));
        return saved;
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ObjectNode saveWithAssets(@PathVariable String id, @RequestPart ObjectNode scene,
                                     @RequestParam String satelliteId, MultipartHttpServletRequest request) throws IOException {
        validate(id, scene);
        ObjectNode satellite = null;
        for (JsonNode item : scene.path("satellites")) {
            if (satelliteId.equals(item.path("id").asText())) satellite = (ObjectNode) item;
        }
        if (satellite == null) throw invalid("场景中没有该卫星");
        ObjectNode references = satellite.withObject("/assetRefs");
        ObjectNode names = satellite.withObject("/assets");
        var attachments = new ArrayList<Attachment>();
        try {
            for (var entry : request.getFileMap().entrySet()) {
                String type = entry.getKey();
                if (type.equals("scene")) continue;
                var file = entry.getValue();
                String extensions = ASSET_EXTENSIONS.get(type);
                if (extensions == null || file.getOriginalFilename() == null
                        || !file.getOriginalFilename().matches("(?i).*\\.(" + extensions + ")$")) {
                    throw invalid("卫星附件格式无效");
                }
                var stored = files.store(ASSET_AREA, file, 64L * 1024 * 1024);
                attachments.add(new Attachment(type, stored));
                references.put(type, stored.id());
                names.put(type, stored.name());
            }
            String user = PlatformSession.current(request).username();
            return transaction.execute(status -> {
                ObjectNode saved = save(id, scene, request);
                for (var attachment : attachments) {
                    var file = attachment.file();
                    jdbc.update("""
                            INSERT INTO platform_scene_asset
                            (id, scene_id, satellite_id, asset_type, original_name, size_bytes, uploaded_by)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """, file.id(), id, satelliteId, attachment.type(), file.name(), file.size(), user);
                }
                return saved;
            });
        } catch (IOException | RuntimeException error) {
            attachments.forEach(attachment -> files.discard(ASSET_AREA, attachment.file().id()));
            throw error;
        }
    }

    @GetMapping("/assets/{assetId}")
    public ResponseEntity<Resource> download(@PathVariable String assetId) {
        var asset = jdbc.query("SELECT original_name FROM platform_scene_asset WHERE id = ?",
                (row, index) -> row.getString(1), assetId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "卫星附件不存在"));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", ContentDisposition.attachment().filename(asset, StandardCharsets.UTF_8).build().toString())
                .body(files.load(ASSET_AREA, assetId));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id, @RequestParam long revision) {
        if (jdbc.update("DELETE FROM platform_scene WHERE id = ? AND revision = ?", id, revision) == 0) throw stale();
        ensureRuntimeTable();
        jdbc.update("DELETE FROM platform_scene_runtime WHERE scene_id = ?", id);
        events.broadcast("scene:updated", Map.of("sceneId", id));
    }

    private ObjectNode readScene(ResultSet row, int index) throws SQLException {
        try {
            ObjectNode scene = (ObjectNode) json.readTree(row.getString("configuration"));
            return scene.put("id", row.getString("id")).put("name", row.getString("name"))
                    .put("domainId", row.getLong("domain_id")).put("revision", row.getLong("revision"))
                    .put("createdAt", row.getLong("created_at_ms")).put("createdBy", row.getString("created_by"))
                    .put("updatedAt", row.getLong("updated_at_ms")).put("updatedBy", row.getString("updated_by"));
        } catch (JsonProcessingException invalid) {
            throw new SQLException("Invalid scene JSON", invalid);
        }
    }

    private static void validate(String id, ObjectNode scene) {
        String name = scene.path("name").asText();
        long domain = scene.path("domainId").asLong(-1);
        JsonNode satellites = scene.path("satellites");
        if (!identifier(id) || name.isBlank() || name.length() > 80 || !scene.path("domainId").isIntegralNumber()
                || domain < 0 || domain > 4_294_967_200L || domain % 100 != 0
                || !MODES.contains(scene.path("mode").asText()) || scene.path("description").asText().length() > 200
                || !satellites.isArray() || satellites.size() != scene.path("count").asInt()
                || satellites.size() < 1 || satellites.size() > 89 || scene.path("revision").asLong() < 0
                || scene.toString().length() > 2_000_000) {
            throw invalid("场景基本信息无效");
        }
        var start = time(scene.path("start").asText());
        if (!scene.path("unlimited").asBoolean() && !time(scene.path("end").asText()).isAfter(start)) {
            throw invalid("场景结束时间必须晚于开始时间");
        }
        var ids = new HashSet<String>();
        var codes = new HashSet<String>();
        var names = new HashSet<String>();
        var sources = new HashSet<String>();
        for (JsonNode satellite : satellites) {
            String satId = satellite.path("id").asText();
            String code = satellite.path("code").asText();
            String satName = satellite.path("name").asText();
            String source = satellite.path("sourceCode").asText();
            if (!identifier(satId) || !ids.add(satId) || !code.matches("[0-9A-F]{4}") || !codes.add(code)
                    || satName.isBlank() || satName.length() > 120 || !names.add(satName)
                    || !TYPES.contains(satellite.path("type").asText())
                    || !source.isEmpty() && (source.length() > 128 || !sources.add(source))) {
                throw invalid("卫星代号、名称或类型无效，名称和代号在同一场景内必须唯一");
            }
        }
    }

    static boolean identifier(String input) { return input != null && input.matches("[A-Za-z0-9_-]{1,64}"); }

    private static LocalDateTime time(String value) {
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException badTime) {
            throw invalid("请输入有效的运行时间");
        }
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException stale() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "场景已更改，请刷新后重试");
    }

    private record Attachment(String type, PlatformFiles.StoredFile file) {}
}
