package org.example.satellite.platform;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Custom user-uploaded binary glTF (.glb) satellite 3D model library.
 * Allows operators to upload their own GLB spacecraft models and apply them to any satellite across all 3D views.
 */
@RestController
@RequestMapping("/api/simulation/models")
public class CustomModelController {
    private static final long MAX_GLB_BYTES = 30L * 1024 * 1024;
    private final ObjectMapper json;
    private final Path modelsDir;
    private final Path indexFile;

    public CustomModelController(ObjectMapper json,
                                 @Value("${platform.storage.directory:platform-data}") String storageDir) throws IOException {
        this.json = json;
        this.modelsDir = Files.createDirectories(Path.of(storageDir).toAbsolutePath().resolve("custom-models"));
        this.indexFile = this.modelsDir.resolve("index.json");
    }

    public record CustomModelRecord(
            String id,
            String name,
            String fileName,
            long sizeBytes,
            String uploadedBy,
            long uploadedAt,
            String url
    ) {}

    @GetMapping
    public synchronized List<CustomModelRecord> list() throws IOException {
        var list = readIndex();
        list.sort(Comparator.comparingLong(CustomModelRecord::uploadedAt).reversed());
        return list;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public synchronized CustomModelRecord upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "name", defaultValue = "") String name,
            HttpServletRequest request) throws IOException {
        var user = PlatformSession.current(request);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择要上传的 .glb 模型文件");
        }
        if (file.getSize() > MAX_GLB_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "单个 GLB 模型不能超过 30 MB");
        }
        String original = file.getOriginalFilename() == null ? "custom.glb" : Path.of(file.getOriginalFilename()).getFileName().toString();
        if (!original.toLowerCase().endsWith(".glb")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持二进制 glTF (.glb) 格式");
        }
        byte[] bytes = file.getBytes();
        if (bytes.length < 12 || !"glTF".equals(new String(bytes, 0, 4, StandardCharsets.US_ASCII))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件内容不是有效的 glTF 2.0 二进制 (.glb) 文件");
        }

        String id = UUID.randomUUID().toString();
        Path target = modelsDir.resolve(id + ".glb");
        Files.write(target, bytes);

        String displayName = name.trim().isEmpty() ? original.replaceFirst("(?i)\\.glb$", "") : name.trim();
        if (displayName.length() > 80) displayName = displayName.substring(0, 80);

        var record = new CustomModelRecord(
                id,
                displayName,
                original,
                bytes.length,
                user.username(),
                System.currentTimeMillis(),
                "/api/simulation/models/" + id + "/file"
        );
        var index = readIndex();
        index.add(record);
        writeIndex(index);
        return record;
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> download(@PathVariable String id) {
        if (!id.matches("[0-9a-fA-F-]{36}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的模型 ID");
        }
        Path target = modelsDir.resolve(id + ".glb");
        if (!Files.isRegularFile(target)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "模型文件不存在");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=3600")
                .contentType(MediaType.parseMediaType("model/gltf-binary"))
                .body(new FileSystemResource(target));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void delete(@PathVariable String id) throws IOException {
        if (!id.matches("[0-9a-fA-F-]{36}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的模型 ID");
        }
        var index = readIndex();
        boolean removed = index.removeIf(item -> item.id().equals(id));
        if (!removed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "模型记录不存在");
        }
        writeIndex(index);
        Files.deleteIfExists(modelsDir.resolve(id + ".glb"));
    }

    private List<CustomModelRecord> readIndex() throws IOException {
        if (!Files.isRegularFile(indexFile)) return new ArrayList<>();
        return new ArrayList<>(json.readValue(indexFile.toFile(), new TypeReference<List<CustomModelRecord>>() {}));
    }

    private void writeIndex(List<CustomModelRecord> records) throws IOException {
        json.writerWithDefaultPrettyPrinter().writeValue(indexFile.toFile(), records);
    }
}
