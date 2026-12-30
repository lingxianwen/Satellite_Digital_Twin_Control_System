package org.example.satellite.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/containers/images")
public class ContainerImageController {
    private static final String AREA = "container-images";
    private static final String CONFIGS = "container-image-configs";
    private static final long SIZE_LIMIT = 1024L * 1024 * 1024;
    private static final String SELECT = """
            SELECT i.*, c.file_id AS config_id, c.original_name AS config_name
            FROM platform_container_image i LEFT JOIN platform_container_image_config c ON c.image_name = i.name
            """;
    private static final Map<String, Set<String>> TYPES = Map.ofEntries(
            Map.entry("obc", Set.of("GNC 姿轨控算法", "CCSDS 遥测解包", "推进点火控制")),
            Map.entry("payload_ai", Set.of("光学目标识别", "SAR 在轨成像", "星载边缘推理")),
            Map.entry("comm_isl", Set.of("激光星间链路", "DTN 空间路由", "星地数传协议栈")),
            Map.entry("fdir", Set.of("异常判读与自愈", "热控与能源自治")),
            Map.entry("twin_node", Set.of("动力学仿真节点", "轨道预报与环境")),
            // 兼容历史镜像分类
            Map.entry("sensor", Set.of("控制敏感器", "控制执行器", "光电探测器")),
            Map.entry("satellite", Set.of("工程级卫星", "任务级卫星")),
            Map.entry("subsystem", Set.of("")),
            Map.entry("simulation", Set.of("")));

    private final JdbcTemplate jdbc;
    private final PlatformFiles files;
    private final TransactionTemplate transaction;
    private volatile boolean initialized;

    public ContainerImageController(JdbcTemplate jdbc, PlatformFiles files, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.files = files;
        this.transaction = transaction;
    }

    private void ensureConfigTable() {
        if (initialized) return;
        synchronized (this) {
            if (initialized) return;
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS platform_container_image_config (
                        image_name VARCHAR(180) PRIMARY KEY,
                        file_id VARCHAR(36) NOT NULL,
                        original_name VARCHAR(255) NOT NULL
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            initialized = true;
        }
    }

    @GetMapping
    public List<Image> list() {
        ensureConfigTable();
        return jdbc.query(SELECT + " ORDER BY i.updated_at_ms DESC", (row, n) -> image(row));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Image upload(@RequestParam String name, @RequestParam String category,
                        @RequestParam(defaultValue = "") String subtype,
                        @RequestParam(defaultValue = "") String description,
                        @RequestParam(defaultValue = "false") boolean replace,
                        @RequestParam(defaultValue = "-1") long expectedRevision,
                        @RequestParam(required = false) MultipartFile file,
                        @RequestParam(required = false) MultipartFile config, HttpServletRequest request) throws IOException {
        ensureConfigTable();
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9._:/@-]{0,179}") || description.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "镜像名称或描述无效");
        }
        Image previous = find(name);
        if (replace ? previous == null || previous.updatedAt() != expectedRevision : previous != null) throw conflict();
        if (!replace && (!TYPES.getOrDefault(category, Set.of()).contains(subtype) || file == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "新镜像需选择分类和镜像文件");
        }
        checkExtension(file, "(?i).*\\.(tar|gz|tgz|oci)$");
        checkExtension(config, "(?i).*\\.(json|yaml|yml|toml|ini|conf|env|txt|xml|cfg|properties)$");
        PlatformFiles.StoredFile storedImage = null;
        PlatformFiles.StoredFile storedConfig = null;
        try {
            if (file != null) storedImage = files.store(AREA, file, SIZE_LIMIT);
            if (config != null) storedConfig = files.store(CONFIGS, config, 2 * 1024 * 1024);
            save(name, category, subtype, description, PlatformSession.current(request).username(), previous, storedImage, storedConfig);
        } catch (IOException | RuntimeException error) {
            if (storedImage != null) files.discard(AREA, storedImage.id());
            if (storedConfig != null) files.discard(CONFIGS, storedConfig.id());
            if (error instanceof DuplicateKeyException) throw conflict();
            throw error;
        }
        if (previous != null) {
            if (storedImage != null) files.discard(AREA, previous.fileId());
            if (storedConfig != null && previous.configId() != null) files.discard(CONFIGS, previous.configId());
        }
        return find(name);
    }

    private void save(String name, String category, String subtype, String description, String user,
                      Image previous, PlatformFiles.StoredFile file, PlatformFiles.StoredFile config) {
        long now = System.currentTimeMillis();
        transaction.executeWithoutResult(status -> {
            if (previous == null) {
                jdbc.update("""
                        INSERT INTO platform_container_image
                        (name, category, subtype, description, original_name, size_bytes, file_id,
                         uploaded_at_ms, uploaded_by, updated_at_ms, updated_by)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, name, category, subtype, description, file.name(), file.size(), file.id(), now, user, now, user);
            } else {
                int changed = jdbc.update("""
                        UPDATE platform_container_image
                        SET description = ?, original_name = ?, size_bytes = ?, file_id = ?, updated_at_ms = ?, updated_by = ?
                        WHERE name = ? AND updated_at_ms = ?
                        """, description, file == null ? previous.fileName() : file.name(),
                        file == null ? previous.fileSize() : file.size(), file == null ? previous.fileId() : file.id(),
                        Math.max(now, previous.updatedAt() + 1), user, name, previous.updatedAt());
                if (changed == 0) throw conflict();
            }
            if (config != null) {
                jdbc.update("""
                        INSERT INTO platform_container_image_config (image_name, file_id, original_name) VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE file_id = ?, original_name = ?
                        """, name, config.id(), config.name(), config.id(), config.name());
            }
        });
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestParam String name, @RequestParam long expectedRevision) {
        ensureConfigTable();
        Image before = find(name);
        if (before == null || before.updatedAt() != expectedRevision) throw conflict();
        transaction.executeWithoutResult(status -> {
            int removed = jdbc.update("DELETE FROM platform_container_image WHERE name = ? AND updated_at_ms = ?", name, expectedRevision);
            if (removed == 0) throw conflict();
            jdbc.update("DELETE FROM platform_container_image_config WHERE image_name = ?", name);
        });
        files.discard(AREA, before.fileId());
        if (before.configId() != null) files.discard(CONFIGS, before.configId());
    }

    @GetMapping("/file")
    public ResponseEntity<Resource> download(@RequestParam String name, @RequestParam(defaultValue = "false") boolean config) {
        ensureConfigTable();
        Image row = find(name);
        if (row == null || config && row.configId() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "镜像或配置文件不存在");
        }
        String filename = config ? row.configName() : row.fileName();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(files.load(config ? CONFIGS : AREA, config ? row.configId() : row.fileId()));
    }

    private Image find(String name) {
        return jdbc.query(SELECT + " WHERE i.name = ?", (row, n) -> image(row), name).stream().findFirst().orElse(null);
    }

    private static void checkExtension(MultipartFile file, String pattern) {
        if (file != null && (file.getOriginalFilename() == null || !file.getOriginalFilename().matches(pattern))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件文件格式无效");
        }
    }

    private static Image image(ResultSet row) throws SQLException {
        return new Image(row.getString("name"), row.getString("category"), row.getString("subtype"),
                row.getString("description"), row.getString("original_name"), row.getLong("size_bytes"),
                row.getString("uploaded_by"), row.getLong("uploaded_at_ms"), row.getString("updated_by"), row.getLong("updated_at_ms"),
                row.getString("config_name"), row.getString("file_id"), row.getString("config_id"));
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "镜像同名或已被其他操作更新，请改名或刷新后重试");
    }

    public record Image(String name, String category, String subtype, String description,
                        String fileName, long fileSize, String uploadedBy, long uploadedAt, String updatedBy, long updatedAt,
                        String configName, @com.fasterxml.jackson.annotation.JsonIgnore String fileId,
                        @com.fasterxml.jackson.annotation.JsonIgnore String configId) {}
}

