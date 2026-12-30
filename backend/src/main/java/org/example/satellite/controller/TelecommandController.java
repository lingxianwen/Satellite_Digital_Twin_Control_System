package org.example.satellite.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.example.satellite.platform.PlatformSession;



import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import lombok.RequiredArgsConstructor;
import org.example.satellite.config.RabbitMqConfig;
import org.example.satellite.dto.TelecommandCreateRequest;
import org.example.satellite.dto.TelecommandGroupRequest;
import org.example.satellite.dto.TelecommandGroupResponse;
import org.example.satellite.dto.TelecommandQueryRequest;
import org.example.satellite.dto.TelecommandSendLogQueryRequest;
import org.example.satellite.dto.TelecommandSendRequest;
import org.example.satellite.dto.TelecommandUpdateRequest;
import org.example.satellite.entity.TelecommandConfig;
import org.example.satellite.entity.TelecommandSendLog;
import org.example.satellite.entity.satellite;
import org.example.satellite.mapper.satelliteMapper;
import org.example.satellite.platform.IgnitionCommandSupport;
import org.example.satellite.service.TelecommandService;
import org.springframework.util.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/commands")
@RequiredArgsConstructor
@CrossOrigin
public class TelecommandController {

    private final TelecommandService telecommandService;
    private final satelliteMapper satelliteMapper;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final IgnitionCommandSupport ignitionSupport;

    /**
     * 指令页面的目标卫星来源。直接读取 satellite 表，不依赖固定 RabbitMQ 路由白名单。
     */
    @GetMapping("/satellites")
    public List<satellite> listCommandSatellites() {
        return satelliteMapper.selectList(
                new LambdaQueryWrapper<satellite>()
                        .isNotNull(satellite::getSatelliteCode)
                        .orderByAsc(satellite::getSatelliteCode)
        ).stream().filter(item -> StringUtils.hasText(item.getSatelliteCode()))
                .collect(Collectors.toList());
    }

    /**
     * 查询遥控指令 RabbitMQ 路由配置。
     * 前端用这个接口展示卫星名、exchange、routing key 和队列名称。
     */
    @GetMapping("/rabbit/routes")
    public Map<String, RabbitMqConfig.SatelliteRabbitRoute> rabbitRoutes() {
        return RabbitMqConfig.satelliteRoutes();
    }

    /**
     * 分页查询指令。
     * GET /api/commands?pageNo=1&pageSize=500&keyword=复位
     */
    @GetMapping
    public IPage<TelecommandConfig> pageCommands(TelecommandQueryRequest request) {
        return telecommandService.pageCommands(request);
    }

    /**
     * 根据ID查询指令详情。
     */
    @GetMapping("/{id}")
    public TelecommandConfig getCommand(@PathVariable Long id) {
        return telecommandService.getCommand(id);
    }

    /**
     * 新增指令。
     */
    @PostMapping
    public Map<String, Object> createCommand(@RequestBody TelecommandCreateRequest request) {
        Long id = telecommandService.createCommand(request);

        return Map.of(
                "success", true,
                "id", id,
                "message", "新增指令成功"
        );
    }

    /**
     * 修改指令。
     */
    @PutMapping("/{id}")
    public Map<String, Object> updateCommand(
            @PathVariable Long id,
            @RequestBody TelecommandUpdateRequest request
    ) {
        request.setId(id);
        Boolean ok = telecommandService.updateCommand(request);

        return Map.of(
                "success", ok,
                "message", ok ? "修改成功" : "修改失败"
        );
    }

    /**
     * 物理删除指令。
     */
    @DeleteMapping("/{id}")
    public Map<String, Object> deleteCommand(@PathVariable Long id) {
        Boolean ok = telecommandService.deleteCommand(id);

        return Map.of(
                "success", ok,
                "message", ok ? "删除成功" : "删除失败"
        );
    }

    /**
     * 停用指令。
     * 推荐前端使用这个，而不是物理删除。
     */
    @PutMapping("/{id}/disable")
    public Map<String, Object> disableCommand(@PathVariable Long id) {
        Boolean ok = telecommandService.disableCommand(id);

        return Map.of(
                "success", ok,
                "message", ok ? "停用成功" : "停用失败"
        );
    }

    /**
     * 发送指令。
     */
    @PostMapping("/send")
    public Map<String, Object> sendCommand(@RequestBody TelecommandSendRequest request, HttpServletRequest http) {
        var user = PlatformSession.current(http);
        String target = request.getSatelliteName() == null ? "" : request.getSatelliteName().trim();
        List<String> configs = new java.util.ArrayList<>(jdbc.queryForList("""
                SELECT s.configuration
                FROM platform_active_scene a JOIN platform_scene s ON a.scene_id = s.id WHERE a.id = 1
                """, String.class));
        try {
            configs.addAll(jdbc.queryForList("""
                    SELECT s.configuration
                    FROM platform_scene_runtime r JOIN platform_scene s ON r.scene_id = s.id
                    WHERE r.state IN ('running', 'paused')
                    """, String.class));
        } catch (Exception ignored) {
            // Runtime table may not be created before first scene runtime call
        }
        boolean isAllowedSimSat = target.matches("LOCAL-0[1-4]")
                || "CHASER-01".equalsIgnoreCase(target)
                || "TARGET-01".equalsIgnoreCase(target);
        boolean inScene = configs.isEmpty() || isAllowedSimSat || configs.stream().anyMatch(cfg -> isSatelliteInScene(cfg, target));
        if (!inScene) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "目标卫星不在当前运行场景中，请刷新后重新选择");
        }
        request.setOperatorName(user.username());
        request.setOperatorRole(user.role());

        Map<String, Object> result = telecommandService.sendCommand(request);
        TelecommandConfig cmd = request.getCommandId() != null ? telecommandService.getCommand(request.getCommandId()) : null;
        IgnitionCommandSupport.IgnitionEffect effect = IgnitionCommandSupport.parseIgnitionEffect(cmd);
        if (effect != null) {
            String resolvedSat = String.valueOf(result.getOrDefault("satelliteName", target));
            var state = ignitionSupport.recordEffect(resolvedSat, effect, cmd.getCmdCode(), cmd.getCmdName());
            Map<String, Object> enriched = new java.util.LinkedHashMap<>(result);
            enriched.put("ignitionEffect", state);
            return enriched;
        }
        return result;
    }

    @GetMapping("/send/history")
    public IPage<TelecommandSendLog> pageSendLogs(TelecommandSendLogQueryRequest request) {
        return telecommandService.pageSendLogs(request);
    }

    @PostMapping("/import/excel")
    public Map<String, Object> importCommandExcel(
            @RequestParam("file") MultipartFile file,
            @RequestParam("satelliteName") String satelliteName
    ) {
        return telecommandService.importCommandExcel(file, satelliteName);
    }

    @GetMapping("/groups")
    public List<TelecommandGroupResponse> listCommandGroups() {
        return telecommandService.listCommandGroups();
    }

    @PostMapping("/groups/import/excel")
    public List<TelecommandConfig> importGroupExcel(@RequestParam MultipartFile file, @RequestParam String satelliteName) {
        return telecommandService.importGroupExcel(file, satelliteName);
    }

    @GetMapping("/groups/{id}")
    public TelecommandGroupResponse getCommandGroup(@PathVariable Long id) {
        return telecommandService.getCommandGroup(id);
    }

    @PostMapping("/groups")
    public Map<String, Object> createCommandGroup(@RequestBody TelecommandGroupRequest request, HttpServletRequest http) {
        request.setCreatedBy(PlatformSession.current(http).username());
        Long id = telecommandService.saveCommandGroup(request);
        return Map.of(
                "success", true,
                "id", id,
                "message", "指令组保存成功"
        );
    }

    @PutMapping("/groups/{id}")
    public Map<String, Object> updateCommandGroup(
            @PathVariable Long id,
            @RequestBody TelecommandGroupRequest request
    ) {
        request.setId(id);
        Long savedId = telecommandService.saveCommandGroup(request);
        return Map.of(
                "success", true,
                "id", savedId,
                "message", "指令组修改成功"
        );
    }

    @DeleteMapping("/groups/{id}")
    public Map<String, Object> deleteCommandGroup(@PathVariable Long id) {
        Boolean ok = telecommandService.deleteCommandGroup(id);
        return Map.of(
                "success", ok,
                "message", ok ? "指令组删除成功" : "指令组删除失败"
        );
    }

    private boolean isSatelliteInScene(String configurationJson, String satelliteName) {
        if (!StringUtils.hasText(configurationJson) || !StringUtils.hasText(satelliteName)) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(configurationJson);
            JsonNode satellites = root.path("satellites");
            if (satellites.isArray()) {
                for (JsonNode sat : satellites) {
                    if (satelliteName.equals(sat.path("sourceCode").asText())
                            || satelliteName.equals(sat.path("id").asText())
                            || satelliteName.equals(sat.path("code").asText())
                            || satelliteName.equals(sat.path("name").asText())) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
