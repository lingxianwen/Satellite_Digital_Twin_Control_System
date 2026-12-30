package org.example.satellite.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Backend DeepSeek API client.
 * Reads API key securely from environment variable `DEEPSEEK_API_KEY` or local ignored file `platform-data/deepseek-api-key`.
 */
@Service
public class DeepSeekService {
    private static final String DEFAULT_ENDPOINT = "https://api.deepseek.com/chat/completions";
    private final ObjectMapper json;
    private final HttpClient http;
    private final String endpoint;
    private final String model;
    private final Path keyFile;
    private final String envKey;

    public DeepSeekService(
            ObjectMapper json,
            @Value("${platform.ai.deepseek.url:" + DEFAULT_ENDPOINT + "}") String endpoint,
            @Value("${platform.ai.deepseek.model:deepseek-chat}") String model,
            @Value("${platform.ai.deepseek.api-key:${DEEPSEEK_API_KEY:}}") String envKey,
            @Value("${platform.storage.directory:platform-data}") String storageDir) {
        this.json = json;
        this.endpoint = endpoint;
        this.model = model;
        this.envKey = envKey == null ? "" : envKey.trim();
        this.keyFile = Path.of(storageDir).toAbsolutePath().resolve("deepseek-api-key");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(12))
                .build();
    }

    public boolean isConfigured() {
        return !resolveApiKey().isBlank();
    }

    private String resolveApiKey() {
        if (!envKey.isBlank()) return envKey;
        if (Files.isRegularFile(keyFile)) {
            try {
                return Files.readString(keyFile, StandardCharsets.UTF_8).trim();
            } catch (IOException ignored) {
                return "";
            }
        }
        return "";
    }

    public String complete(String systemPrompt, String userPrompt, boolean jsonMode, double temperature) throws IOException, InterruptedException {
        String apiKey = resolveApiKey();
        if (apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "未配置 AI助手小星 模型密钥");
        }
        var payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("model", model);
        payload.put("temperature", temperature);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        if (jsonMode) {
            payload.put("response_format", Map.of("type", "json_object"));
        }

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(35))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI助手小星 接口返回异常状态：" + resp.statusCode());
        }
        JsonNode root = json.readTree(resp.body());
        String content = root.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI助手小星 返回内容为空");
        }
        return content.trim();
    }

    public JsonNode completeJson(String systemPrompt, String userPrompt) throws IOException, InterruptedException {
        String raw = complete(systemPrompt, userPrompt, true, 0.25);
        // Strip markdown fences if model wraps JSON
        String cleaned = raw.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        return json.readTree(cleaned);
    }
}
