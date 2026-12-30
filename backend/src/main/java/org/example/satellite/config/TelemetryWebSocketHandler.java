package org.example.satellite.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

import org.example.satellite.common.IntelligentDecoder;
import org.example.satellite.dto.ImageInfoRequest;
import org.example.satellite.entity.SatelliteImageInfo;
import org.example.satellite.service.ImageInfoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import jakarta.servlet.http.HttpSession;
import org.example.satellite.platform.PlatformSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 遥测 WebSocket 处理器 (防回声优化版)
 * 核心改进：自动识别数据发送者，不再向发送者回传数据，解决 Write Timeout 问题。
 */
@Component
@EnableScheduling // 开启定时任务
public class TelemetryWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private IntelligentDecoder intelligentDecoder;

    @Autowired
    private ImageInfoService imageInfoService;

    // 管理所有连接的 Session
    private static final CopyOnWriteArrayList<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    // JSON 序列化工具
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 高速缓存：保存每个卫星 + APID 的最新一帧数据。
    // Key: Satellite:APID，例如 xw01:01B0，避免不同 bucket 下相同 APID 互相覆盖。
    private final Map<String, Map<String, Object>> latestTelemetryCache = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> subscriptions = new ConcurrentHashMap<>();

    // 会话属性 Key：标记是否为生产者
    private static final String ATTR_IS_PRODUCER = "IS_PRODUCER";

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // 1. 设置极大的文本消息限制 (10MB)，防止单帧数据过大报错
        session.setTextMessageSizeLimit(10 * 1024 * 1024);

        sessions.add(session);
        System.out.println("🔗 [WS] 新连接接入: " + session.getId() + " | 当前总数: " + sessions.size());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        subscriptions.remove(session.getId());
        System.out.println("🔌 [WS] 连接断开: " + session.getId() + " | 原因: " + status);
    }

    /**
     * 接收线程：处理客户端(Python)发来的数据
     */
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            String payload = message.getPayload();


            String trimmedPayload = payload.trim();
            // 1. 判断发送者身份

            if (!trimmedPayload.startsWith("{")){
                // ==========================================
                // A. 如果是 Python 发来的 (遥测下行)
                // ==========================================
                // 忽略空数据或 JSON 指令 (只处理 Hex)
                if (payload == null || payload.trim().isEmpty() || payload.trim().startsWith("{")) {
                    return;
                }

                // 【核心修改 1】: 自动标记生产者
                // 只要这个 Session 发送了 Hex 数据，说明它是 Python 模拟器
                // 我们在 Session 属性里打个标签，稍后广播时跳过它
                if (session.getAttributes().get(ATTR_IS_PRODUCER) == null) {
                    session.getAttributes().put(ATTR_IS_PRODUCER, true);
                    // System.out.println("🏷️ 识别到数据源 (Python): " + session.getId() + "，已屏蔽回声。");
                }

                // 简单防粘包截断 (假设最大长度 1000)
                if (payload.length() > 1000) {
                    payload = payload.substring(0, 1000);
                }

                // 调用解码器解析
                Map<String, Object> parsedData = intelligentDecoder.processHexPacket(payload);

                if (parsedData != null && parsedData.containsKey("_APID")) {
                    String apid = (String) parsedData.get("_APID");
                    // 更新内存缓存 (覆盖旧数据)
                    latestTelemetryCache.put(buildCacheKey(parsedData), parsedData);
                }

            } else {
                JsonNode jsonNode = objectMapper.readTree(payload);
                if ("subscribe".equals(jsonNode.path("type").asText())) {
                    var buckets = new HashSet<String>();
                    var items = jsonNode.path("buckets");
                    if (items.isArray() && items.size() <= 100) {
                        for (JsonNode item : items) {
                            if (item.isTextual() && !item.asText().isBlank() && item.asText().length() <= 128) {
                                buckets.add(item.asText().trim());
                            }
                        }
                    }
                    subscriptions.put(session.getId(), Set.copyOf(buckets));
                    return;
                }
                if ("image_info".equalsIgnoreCase(jsonNode.path("type").asText())) {
                    try {
                        ImageInfoRequest imageInfoRequest =
                                objectMapper.findAndRegisterModules()
                                        .treeToValue(jsonNode, ImageInfoRequest.class);
                        session.getAttributes().put(ATTR_IS_PRODUCER, true);
                        SatelliteImageInfo saved = imageInfoService.save(imageInfoRequest);
                        sendImageInfoResponse(session, Map.of(
                                "type", "image_info_ack",
                                "success", true,
                                "id", saved.getId(),
                                "satelliteCode", saved.getSatelliteCode(),
                                "message", "图像信息保存成功"
                        ));
                    } catch (Exception exception) {
                        sendImageInfoResponse(session, Map.of(
                                "type", "image_info_ack",
                                "success", false,
                                "message", exception.getMessage() == null
                                        ? "图像信息保存失败"
                                        : exception.getMessage()
                        ));
                    }
                    return;
                }

                if (!"CMD".equals(jsonNode.path("type").asText())
                        || !(session.getAttributes().get("commandSession") instanceof HttpSession httpSession)) return;
                PlatformSession user = PlatformSession.from(httpSession);
                if (user == null || !user.canCommand()) return;

                // ==========================================
                // B. 如果是 前端 发来的 (指令上行)
                // ==========================================
                // 前端发来的一定是 JSON，例如: {"type":"CMD", "code":"K55003", "hex":"800A..."}
                System.out.println("收到前端控制指令: " + payload);

                // 转发给所有的生产者 (Python 模拟器)
                for (WebSocketSession s : sessions) {
                    if (s.isOpen() && s.getAttributes().containsKey(ATTR_IS_PRODUCER)) {
                        synchronized (s) {
                            try {
                                // 原样转发给 Python
                                s.sendMessage(new TextMessage(payload));
                            } catch (IOException e) {
                                System.err.println("转发指令失败: " + e.getMessage());
                            }
                        }
                    }
                }
            }

        } catch (Exception e) {
            // 捕获所有解析异常，防止断开连接
            // System.err.println("⚠️ 解析异常: " + e.getMessage());
        }
    }

    /**
     * 向 image_info 数据发送端返回入库结果。
     */
    private void sendImageInfoResponse(
            WebSocketSession session,
            Map<String, Object> response
    ) throws IOException {
        String responseJson = objectMapper.writeValueAsString(response);
        synchronized (session) {
            session.sendMessage(new TextMessage(responseJson));
        }
    }

    /**
     * 供 InfluxTelemetryRealtimeController 调用：
     * 将 InfluxDB 轮询解析后的遥测数据写入缓存。
     *
     * broadcastBatch() 会每 200ms 自动把 latestTelemetryCache 推送给前端。
     */
    public void pushDecodedTelemetry(Map<String, Object> parsedData) {
        if (parsedData == null || !parsedData.containsKey("_APID")) {
            return;
        }

        String apid = String.valueOf(parsedData.get("_APID"));
        String cacheKey = buildCacheKey(parsedData);

        latestTelemetryCache.put(cacheKey, parsedData);

        System.out.println("📡 [WS-CACHE] 已写入实时遥测缓存 APID="
                + apid
                + "，当前前端连接数="
                + getFrontendSessionCount());
    }

    /**
     * 根据 Satellite 和 _APID 构造 WebSocket 缓存 key。
     * Influx 实时查询会把 bucket 写入 Satellite 字段，前端即可区分 xw01、xw02 等不同卫星。
     */
    private String buildCacheKey(Map<String, Object> parsedData) {
        String satellite = String.valueOf(parsedData.getOrDefault("Satellite", "default"));
        String apid = String.valueOf(parsedData.get("_APID"));
        return satellite + ":" + apid;
    }

    /**
     * 清空缓存。
     * 前端点击“实时显示启动后数据”时，可以调用后端 reset 接口清空旧缓存。
     */
    public void clearTelemetryCache() {
        latestTelemetryCache.clear();
        System.out.println("🧹 [WS-CACHE] 遥测缓存已清空");
    }

    public boolean hasBucketSubscriber(String bucket) {
        return subscriptions.values().stream().anyMatch(items -> items.contains(bucket));
    }

    /**
     * 获取前端连接数，不统计 Python 生产者。
     */
    public int getFrontendSessionCount() {
        int count = 0;

        for (WebSocketSession s : sessions) {
            if (s.isOpen() && !Boolean.TRUE.equals(s.getAttributes().get(ATTR_IS_PRODUCER))) {
                count++;
            }
        }

        return count;
    }

    /**
     * 广播线程：定时推送快照 (200ms = 5 FPS)
     * 作用：降低前端渲染压力，同时解决“回声攻击”
     */
    @Scheduled(fixedRate = 200)
    public void broadcastBatch() {
        // 如果没人连，或者没数据，就不跑
        if (sessions.isEmpty() || latestTelemetryCache.isEmpty()) return;

        try {
            // 1. 将所有分系统的最新数据打包成一个列表 (Snapshot)
            ArrayList<Map<String, Object>> batchData = new ArrayList<>(latestTelemetryCache.values());

            // 2. 序列化成 JSON 字符串
            String jsonBatch = objectMapper.writeValueAsString(batchData);
            TextMessage message = new TextMessage(jsonBatch);

            // 3. 遍历所有连接进行广播
            for (WebSocketSession s : sessions) {
                if (s.isOpen()) {
                    // 【核心修改 2】: 过滤掉生产者 (Python)
                    // 如果这个 Session 被标记为生产者，说明它只管发不管收，绝对不要给它发数据！
                    if (Boolean.TRUE.equals(s.getAttributes().get(ATTR_IS_PRODUCER))) {
                        continue; // 跳过，不发送
                    }

                    // 给前端 (Vue/Browser) 发送数据
                    synchronized (s) {
                        try {
                            Set<String> buckets = subscriptions.get(s.getId());
                            if (buckets == null) {
                                s.sendMessage(message);
                            } else {
                                var selected = batchData.stream()
                                        .filter(item -> buckets.contains(String.valueOf(item.get("Satellite")))).toList();
                                if (!selected.isEmpty()) s.sendMessage(new TextMessage(objectMapper.writeValueAsString(selected)));
                            }
                        } catch (IOException e) {
                            // 发送失败直接忽略，不要重试，不要抛异常
                            // System.err.println("⚠️ 推送丢包: " + s.getId());
                        }
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
