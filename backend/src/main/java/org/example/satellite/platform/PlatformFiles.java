package org.example.satellite.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Service
public class PlatformFiles {
    private static final Logger LOG = LoggerFactory.getLogger(PlatformFiles.class);
    private final Path root;

    public PlatformFiles(@Value("${platform.storage-directory:./platform-data}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    StoredFile store(String area, MultipartFile file, long sizeLimit) throws IOException {
        if (file.isEmpty() || file.getSize() > sizeLimit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件为空或超过大小限制");
        }
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 255
                || name.matches(".*[\\\\/\\p{Cntrl}].*") || ".".equals(name) || "..".equals(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件文件名无效");
        }
        String id = UUID.randomUUID().toString();
        Path target = path(area, id);
        Files.createDirectories(target.getParent());
        try (var stream = file.getInputStream()) {
            Files.copy(stream, target);
        } catch (IOException error) {
            discard(area, id);
            throw error;
        }
        return new StoredFile(id, name, file.getSize());
    }

    FileSystemResource load(String area, String id) {
        var resource = new FileSystemResource(path(area, id));
        if (!resource.isReadable()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文件不存在");
        return resource;
    }

    void discard(String area, String id) {
        try {
            Files.deleteIfExists(path(area, id));
        } catch (IOException error) {
            LOG.warn("Cannot remove platform file {} in {}", id, area, error);
        }
    }

    private Path path(String area, String id) {
        if (!id.matches("[a-f0-9-]{36}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件编号无效");
        return root.resolve(area).resolve(id);
    }

    record StoredFile(String id, String name, long size) {}
}
