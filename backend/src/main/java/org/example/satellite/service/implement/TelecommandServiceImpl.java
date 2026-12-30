package org.example.satellite.service.implement;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.example.satellite.config.RabbitMqConfig;
import org.example.satellite.dto.*;
import org.example.satellite.entity.TelecommandConfig;
import org.example.satellite.entity.TelecommandGroup;
import org.example.satellite.entity.TelecommandSatelliteRelation;
import org.example.satellite.entity.TelecommandSendLog;
import org.example.satellite.entity.satellite;
import org.example.satellite.mapper.TelecommandConfigMapper;
import org.example.satellite.mapper.TelecommandGroupMapper;
import org.example.satellite.mapper.TelecommandSatelliteRelationMapper;
import org.example.satellite.mapper.TelecommandSendLogMapper;
import org.example.satellite.mapper.satelliteMapper;
import org.example.satellite.service.RabbitCommandProducer;
import org.example.satellite.service.TelecommandService;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 遥控指令服务实现类。
 *
 * 最终发送帧结构：
 *
 * EB90
 * + 1E
 * + 外层有效长度
 * + 主导头
 * + 应用数据
 * + 累加和
 *
 * 主导头结构：
 *
 * ┌──────────────────┬──────────────────────────────┬────────────┐
 * │ 包标识字段       │ 序列标志 + 包序列控制        │ 包长       │
 * ├──────────────────┼──────────────────────────────┼────────────┤
 * │ 2Bytes           │ 2Bytes                       │ 2Bytes     │
 * └──────────────────┴──────────────────────────────┴────────────┘
 *
 * 应用数据结构：
 *
 * ┌────────────┬────────────┬──────────────────────┬────────────┐
 * │ 服务类型码 │ 服务子类型 │ 指令单元数据         │ 结束填充字 │
 * ├────────────┼────────────┼──────────────────────┼────────────┤
 * │ 50         │ 01         │ payload_hex          │ 00         │
 * └────────────┴────────────┴──────────────────────┴────────────┘
 *
 * 数据库存储说明：
 *
 * packet_apid:
 *     数据库中保存 APID，例如 011A；
 *     发送时程序自动补副导头标志位，生成 111A。
 *
 * payload_hex:
 *     数据库中只保存原始指令单元数据；
 *     不保存 packet_apid、C000、包长、5001、末尾00、EB90和校验和。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelecommandServiceImpl implements TelecommandService {

    /**
     * 外层固定同步码。
     */
    private static final String OUTER_SYNC_CODE = "EB90";

    /**
     * 外层固定应用类型码。
     */
    private static final String OUTER_APPLICATION_TYPE = "1E";

    /**
     * 应用数据中的服务类型码。
     */
    private static final String SERVICE_TYPE_CODE = "50";

    /**
     * 当前一次只封装一个指令单元。
     */
    private static final String SERVICE_SUB_TYPE = "01";

    /**
     * 指令单元末尾固定追加字节。
     *
     * 根据正确报文：
     * ... 3F 80 00 00 00
     *
     * 而数据库中的原始payload为：
     * ... 3F 80 00 00
     *
     * 因此发送编码时需要自动追加一个00。
     */
    private static final String COMMAND_UNIT_END_BYTE = "00";

    /**
     * 序列标志固定为11b。
     */
    private static final String DEFAULT_PACKET_SEQ_FLAG = "11";

    /**
     * 包序列控制默认14bit全0。
     */
    private static final String DEFAULT_PACKET_NAME_OR_COUNT = "00000000000000";

    /**
     * 包标识字段中的副导头标志位。
     *
     * 数据库存储 packet_apid = 011A；
     * 实际发送字段 = 011A | 1000 = 111A。
     */
    private static final int SECONDARY_HEADER_FLAG_MASK = 0x1000;

    /**
     * APID实际占低11bit。
     */
    private static final int APID_MASK = 0x07FF;

    private final RabbitCommandProducer rabbitCommandProducer;
    private final TelecommandConfigMapper commandMapper;
    private final TelecommandSendLogMapper sendLogMapper;
    private final TelecommandGroupMapper commandGroupMapper;
    private final TelecommandSatelliteRelationMapper commandSatelliteRelationMapper;
    private final satelliteMapper satelliteMapper;
    private final AmqpAdmin amqpAdmin;
    private final JdbcTemplate jdbc;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DataFormatter excelFormatter = new DataFormatter();

    /**
     * 分页查询遥控指令。
     */
    @Override
    public IPage<TelecommandConfig> pageCommands(TelecommandQueryRequest request) {
        if (request == null) {
            request = new TelecommandQueryRequest();
        }

        int pageNo = request.getPageNo() == null || request.getPageNo() <= 0
                ? 1
                : request.getPageNo();

        int pageSize = request.getPageSize() == null || request.getPageSize() <= 0
                ? 500
                : request.getPageSize();

        if (pageSize > 5000) {
            pageSize = 5000;
        }

        LambdaQueryWrapper<TelecommandConfig> wrapper = new LambdaQueryWrapper<>();

        wrapper.eq(TelecommandConfig::getEnabled, 1);

        if (StringUtils.hasText(request.getSatelliteName())) {
            List<TelecommandSatelliteRelation> relations = commandSatelliteRelationMapper.selectList(
                    new LambdaQueryWrapper<TelecommandSatelliteRelation>()
                            .eq(TelecommandSatelliteRelation::getSatelliteName, request.getSatelliteName().trim())
                            .eq(TelecommandSatelliteRelation::getEnabled, 1)
            );

            if (relations == null || relations.isEmpty()) {
                return new Page<>(pageNo, pageSize);
            }

            List<Long> commandIds = relations.stream()
                    .map(TelecommandSatelliteRelation::getCommandId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList());

            if (commandIds.isEmpty()) {
                return new Page<>(pageNo, pageSize);
            }

            wrapper.in(TelecommandConfig::getId, commandIds);
        }

        if (StringUtils.hasText(request.getKeyword())) {
            String keyword = request.getKeyword();

            wrapper.and(w -> w
                    .like(TelecommandConfig::getCmdCode, keyword)
                    .or()
                    .like(TelecommandConfig::getKCode, keyword)
                    .or()
                    .like(TelecommandConfig::getCmdName, keyword)
                    .or()
                    .like(TelecommandConfig::getTargetDevice, keyword)
                    .or()
                    .like(TelecommandConfig::getSourceSheet, keyword)
            );
        }

        if (StringUtils.hasText(request.getCmdType())) {
            wrapper.eq(TelecommandConfig::getCmdType, request.getCmdType());
        }

        if (StringUtils.hasText(request.getSourceSheet())) {
            wrapper.eq(TelecommandConfig::getSourceSheet, request.getSourceSheet());
        }

        if (StringUtils.hasText(request.getTargetDevice())) {
            wrapper.like(TelecommandConfig::getTargetDevice, request.getTargetDevice());
        }

        if (StringUtils.hasText(request.getPacketApid())) {
            wrapper.eq(TelecommandConfig::getPacketApid, cleanHex(request.getPacketApid()));
        }

        wrapper.orderByAsc(TelecommandConfig::getSourceSheet)
                .orderByAsc(TelecommandConfig::getCmdCode);

        return commandMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
    }

    /**
     * 根据ID查询指令。
     */
    @Override
    public TelecommandConfig getCommand(Long id) {
        if (id == null) {
            throw new RuntimeException("id不能为空");
        }

        TelecommandConfig command = commandMapper.selectById(id);

        if (command == null) {
            throw new RuntimeException("指令不存在");
        }

        return command;
    }

    /**
     * 新增指令。
     */
    @Override
    public Long createCommand(TelecommandCreateRequest request) {
        validateCreateRequest(request);
        String cmdCode = request.getCmdCode().trim();
        if (commandMapper.selectCount(new LambdaQueryWrapper<TelecommandConfig>()
                .eq(TelecommandConfig::getCmdCode, cmdCode)) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "指令代号已存在");
        }

        TelecommandConfig entity = new TelecommandConfig();
        BeanUtils.copyProperties(request, entity);
        entity.setCmdCode(cmdCode);

        /*
         * 数据库中payload_hex只保存原始指令单元数据，
         * 不保存服务头、结束00和主导头。
         */
        entity.setPayloadHex(cleanHex(request.getPayloadHex()));

        /*
         * 数据库packet_apid保存原始APID值，例如011A。
         */
        entity.setPacketApid(normalizeDatabaseApid(request.getPacketApid()));

        /*
         * 序列标志固定为11。
         */
        entity.setPacketSeqFlag(DEFAULT_PACKET_SEQ_FLAG);

        /*
         * 包序列控制未配置时默认全0。
         */
        if (!StringUtils.hasText(entity.getPacketNameOrCount())) {
            entity.setPacketNameOrCount(DEFAULT_PACKET_NAME_OR_COUNT);
        } else {
            entity.setPacketNameOrCount(
                    normalizePacketNameOrCount(entity.getPacketNameOrCount())
            );
        }

        if (entity.getParamRequired() == null) {
            entity.setParamRequired(0);
        }

        if (!StringUtils.hasText(entity.getParamSchema())) {
            entity.setParamSchema("[]");
        }

        if (!StringUtils.hasText(entity.getRiskLevel())) {
            entity.setRiskLevel("NORMAL");
        }

        entity.setEnabled(1);

        commandMapper.insert(entity);
        upsertCommandSatelliteRelation(
                entity,
                StringUtils.hasText(request.getSatelliteName()) ? request.getSatelliteName().trim() : "xw01",
                entity.getSourceSheet()
        );

        return entity.getId();
    }

    /**
     * 修改指令。
     */
    @Override
    public Boolean updateCommand(TelecommandUpdateRequest request) {
        if (request == null || request.getId() == null) {
            throw new RuntimeException("id不能为空");
        }

        TelecommandConfig old = commandMapper.selectById(request.getId());

        if (old == null) {
            throw new RuntimeException("指令不存在");
        }

        TelecommandConfig entity = new TelecommandConfig();
        BeanUtils.copyProperties(request, entity);

        if (StringUtils.hasText(entity.getPayloadHex())) {
            entity.setPayloadHex(cleanHex(entity.getPayloadHex()));
            validateHexData(entity.getPayloadHex(), "指令单元数据");
        }

        if (StringUtils.hasText(entity.getPacketApid())) {
            entity.setPacketApid(normalizeDatabaseApid(entity.getPacketApid()));
        }

        /*
         * 序列标志不允许由前端修改。
         */
        entity.setPacketSeqFlag(DEFAULT_PACKET_SEQ_FLAG);

        if (StringUtils.hasText(entity.getPacketNameOrCount())) {
            entity.setPacketNameOrCount(
                    normalizePacketNameOrCount(entity.getPacketNameOrCount())
            );
        }

        boolean updated = commandMapper.updateById(entity) > 0;
        if (updated && StringUtils.hasText(request.getSatelliteName())) {
            TelecommandConfig latest = commandMapper.selectById(request.getId());
            upsertCommandSatelliteRelation(latest, request.getSatelliteName().trim(), latest.getSourceSheet());
        }

        return updated;
    }

    /**
     * 删除指令。
     */
    @Override
    public Boolean deleteCommand(Long id) {
        if (id == null) {
            throw new RuntimeException("id不能为空");
        }

        return commandMapper.deleteById(id) > 0;
    }

    /**
     * 停用指令。
     */
    @Override
    public Boolean disableCommand(Long id) {
        if (id == null) {
            throw new RuntimeException("id不能为空");
        }

        TelecommandConfig entity = new TelecommandConfig();
        entity.setId(id);
        entity.setEnabled(0);

        return commandMapper.updateById(entity) > 0;
    }

    /**
     * 发送遥控指令。
     *
     * 编码流程：
     *
     * 1. 从数据库查询指令配置；
     * 2. 获取原始指令单元数据 commandUnitHex；
     * 3. 在指令单元末尾自动补00；
     * 4. 在前面补应用服务头 50 01；
     * 5. 根据数据库 packet_apid 生成实际包标识字段；
     * 6. 生成 C000 序列控制字段；
     * 7. 生成包长；
     * 8. 生成 EB90 外层封装和校验和；
     * 9. 发送 RabbitMQ 并记录日志。
     */
    @Override
    public Map<String, Object> sendCommand(TelecommandSendRequest request) {
        if (request == null || request.getCommandId() == null) {
            throw new RuntimeException("commandId不能为空");
        }

        if (!"admin".equals(request.getOperatorRole())
                && !"commander".equals(request.getOperatorRole())) {
            throw new RuntimeException("当前用户无遥控指令发送权限");
        }

        /*
         * BaseMapper查询tc_command_config。
         */
        String requestedSat = request.getSatelliteName() == null ? "" : request.getSatelliteName().trim();
        boolean simulationTarget = isSimulationSatelliteTarget(requestedSat);
        RabbitMqConfig.SatelliteRabbitRoute route = simulationTarget
                ? new RabbitMqConfig.SatelliteRabbitRoute(requestedSat, requestedSat, "local-sim")
                : resolveSatelliteRoute(requestedSat);

        TelecommandConfig command = commandMapper.selectById(request.getCommandId());

        if (command == null) {
            throw new RuntimeException("指令不存在");
        }

        if (command.getEnabled() == null || command.getEnabled() != 1) {
            throw new RuntimeException("指令已停用");
        }

        /*
         * 数据库中的packet_apid，例如011A。
         */
        String databaseApidHex = normalizeDatabaseApid(command.getPacketApid());

        /*
         * 实际发送的包标识字段：
         * 011A -> 111A。
         */
        String packetIdentifierHex = buildPacketIdentifierHex(databaseApidHex);

        /*
         * 包序列控制字段：
         * 序列标志11b + 14bit包序列控制。
         * 当前默认生成C000。
         */
        String packetNameOrCount = StringUtils.hasText(command.getPacketNameOrCount())
                ? command.getPacketNameOrCount()
                : DEFAULT_PACKET_NAME_OR_COUNT;

        String sequenceControlHex = buildSequenceControlHex(packetNameOrCount);

        /*
         * 从数据库获取并完成参数替换后的原始指令单元数据。
         *
         * 例如ID=143：
         * 8426845507000700000146BBB570E6FB8F1B02687FB6000E18A4FFFF8CF4FFFB54BF000015483F800000
         */
        String commandUnitHex = buildPayloadHex(command, request.getParams());

        /*
         * 自动在指令单元末尾补00。
         *
         * 例如ID=143：
         * ...3F800000 -> ...3F80000000
         */
        String commandUnitWithEndHex = buildCommandUnitWithEndHex(commandUnitHex);

        /*
         * 应用数据：
         * 50 + 01 + 指令单元数据 + 00
         */
        String applicationDataHex = buildApplicationDataHex(commandUnitWithEndHex);

        /*
         * 主导头及数据域：
         * 111A + C000 + 包长 + 5001 + 指令单元数据 + 00
         */
        String dataFieldHex = buildDataFieldHex(
                packetIdentifierHex,
                sequenceControlHex,
                commandUnitWithEndHex,
                applicationDataHex
        );

        /*
         * 最终EB90帧。
         */
        String finalHex = buildOuterCommandFrame(dataFieldHex);

        System.out.println("========== 遥控指令编码结果 ==========");
        System.out.println("commandId                : " + command.getId());
        System.out.println("cmdName                  : " + command.getCmdName());
        System.out.println("satelliteName            : " + route.getSatelliteName());
        System.out.println("rabbitExchange           : " + route.getExchangeName());
        System.out.println("rabbitRoutingKey         : " + route.getRoutingKey());
        System.out.println("rabbitQueue              : " + route.getQueueName());
        System.out.println("databasePacketApidHex    : " + databaseApidHex);
        System.out.println("packetIdentifierHex      : " + packetIdentifierHex);
        System.out.println("packetSeqFlag            : " + DEFAULT_PACKET_SEQ_FLAG);
        System.out.println("packetNameOrCount        : "
                + normalizePacketNameOrCount(packetNameOrCount));
        System.out.println("sequenceControlHex       : " + sequenceControlHex);
        System.out.println("commandUnitHex           : " + commandUnitHex);
        System.out.println("commandUnitWithEndHex    : " + commandUnitWithEndHex);
        System.out.println("applicationDataHex       : " + applicationDataHex);
        System.out.println("dataFieldHex             : " + dataFieldHex);
        System.out.println("finalHex                 : " + finalHex);
        System.out.println("====================================");

        String paramsJson = "{}";

        try {
            if (request.getParams() != null) {
                paramsJson = objectMapper.writeValueAsString(request.getParams());
            }
        } catch (Exception ignored) {
            paramsJson = "{}";
        }

        TelecommandSendLog log = new TelecommandSendLog();
        log.setCommandId(command.getId());
        log.setCmdCode(command.getCmdCode());
        log.setCmdName(command.getCmdName());
        log.setOperatorName(request.getOperatorName());
        log.setOperatorRole(request.getOperatorRole());
        log.setSourceName(String.join(" / ",
                Objects.toString(command.getSenderSubsystem(), ""), Objects.toString(command.getSenderDevice(), "")));
        log.setDestinationName(route.getSatelliteName());
        log.setRequestParams(paramsJson);

        /*
         * payloadHex保存数据库原始指令单元数据经过参数替换后的结果。
         * 末尾自动补充的00不写回配置表。
         */
        log.setPayloadHex(commandUnitHex);

        /*
         * finalHex保存最终实际发送帧。
         */
        log.setFinalHex(finalHex);
        log.setCreateTime(LocalDateTime.now());

        try {
            if (simulationTarget) {
                log.setSendStatus("SUCCESS");
                log.setAckMessage("已下发至数字孪生仿真总线");
            } else {
                ensureSatelliteRoute(route);
                rabbitCommandProducer.sendTelecommand(finalHex, route);
                log.setSendStatus("SUCCESS");
                log.setAckMessage("已发送到RabbitMQ队列");
            }

            boolean audited = persistSendLog(log);

            Map<String, Object> result = new HashMap<>();
            result.put("commandId", command.getId());
            result.put("cmdCode", command.getCmdCode());
            result.put("cmdName", command.getCmdName());
            result.put("databasePacketApidHex", databaseApidHex);
            result.put("packetIdentifierHex", packetIdentifierHex);
            result.put("sequenceControlHex", sequenceControlHex);
            result.put("commandUnitHex", commandUnitHex);
            result.put("commandUnitWithEndHex", commandUnitWithEndHex);
            result.put("applicationDataHex", applicationDataHex);
            result.put("dataFieldHex", dataFieldHex);
            result.put("finalHex", finalHex);
            result.put("satelliteName", route.getSatelliteName());
            result.put("exchange", route.getExchangeName());
            result.put("routingKey", route.getRoutingKey());
            result.put("queueName", route.getQueueName());
            result.put("mode", simulationTarget ? "simulation" : "rabbitmq");
            result.put("message", simulationTarget ? "仿真遥控指令已下发并同步数字孪生" : "指令发送成功");
            result.put("auditRecorded", audited);

            return result;

        } catch (Exception e) {
            log.setSendStatus("FAILED");
            log.setAckMessage(e.getMessage());

            persistSendLog(log);

            throw new RuntimeException("指令发送失败：" + e.getMessage());
        }
    }

    private boolean isSimulationSatelliteTarget(String requested) {
        if (!StringUtils.hasText(requested)) return false;
        if (requested.matches("LOCAL-0[1-4]")
                || "CHASER-01".equalsIgnoreCase(requested)
                || "TARGET-01".equalsIgnoreCase(requested)) {
            return true;
        }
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
            // Runtime table may not exist before first scene runtime update
        }
        if (configs.isEmpty()) return false;
        for (String cfg : configs) {
            try {
                JsonNode sats = objectMapper.readTree(cfg).path("satellites");
                if (sats.isArray()) {
                    for (JsonNode sat : sats) {
                        boolean matches = requested.equals(sat.path("id").asText())
                                || requested.equals(sat.path("code").asText())
                                || requested.equals(sat.path("name").asText());
                        if (matches && !StringUtils.hasText(sat.path("sourceCode").asText())) {
                            return true;
                        }
                    }
                }
            } catch (Exception ignored) {
                // Skip invalid scene JSON
            }
        }
        return false;
    }

    private boolean persistSendLog(TelecommandSendLog entry) {
        try {
            sendLogMapper.insert(entry);
            jdbc.update("""
                    INSERT INTO platform_telecommand_audit (send_log_id, source_name, destination_name)
                    VALUES (?, ?, ?)
                    """, entry.getId(), entry.getSourceName(), entry.getDestinationName());
            return true;
        } catch (RuntimeException error) {
            log.error("Could not persist telecommand audit for command {}", entry.getCommandId(), error);
            return false;
        }
    }

    /**
     * 发送目标必须存在于 satellite 表。卫星编码同时作为 RabbitMQ routing key 和队列名称，
     * 这样新增卫星只需要维护 satellite 表，无需再修改写死的路由白名单。
     */
    private RabbitMqConfig.SatelliteRabbitRoute resolveSatelliteRoute(String satelliteName) {
        if (!StringUtils.hasText(satelliteName)) {
            throw new RuntimeException("请选择目标卫星");
        }

        String requested = satelliteName.trim();
        satellite targetSatellite = satelliteMapper.selectOne(
                new LambdaQueryWrapper<satellite>()
                        .and(wrapper -> wrapper
                                .eq(satellite::getSatelliteCode, requested)
                                .or()
                                .eq(satellite::getSatelliteName, requested))
                        .last("LIMIT 1")
        );

        if (targetSatellite == null || !StringUtils.hasText(targetSatellite.getSatelliteCode())) {
            throw new RuntimeException("目标卫星不存在于 satellite 表: " + requested);
        }

        String satelliteCode = targetSatellite.getSatelliteCode().trim();
        if (!satelliteCode.matches("[A-Za-z0-9_-]+")) {
            throw new RuntimeException("卫星编码只能包含字母、数字、下划线或中划线: " + satelliteCode);
        }

        return new RabbitMqConfig.SatelliteRabbitRoute(satelliteCode, satelliteCode, satelliteCode);
    }

    private void ensureSatelliteRoute(RabbitMqConfig.SatelliteRabbitRoute route) {
        Queue queue = new Queue(route.getQueueName(), true);
        amqpAdmin.declareQueue(queue);
        amqpAdmin.declareBinding(
                BindingBuilder.bind(queue)
                        .to(new DirectExchange(route.getExchangeName(), true, false))
                        .with(route.getRoutingKey())
        );
    }

    /**
     * 分页查询历史发送指令。
     */
    @Override
    public IPage<TelecommandSendLog> pageSendLogs(TelecommandSendLogQueryRequest request) {
        if (request == null) {
            request = new TelecommandSendLogQueryRequest();
        }

        int pageNo = request.getPageNo() == null || request.getPageNo() <= 0
                ? 1
                : request.getPageNo();

        int pageSize = request.getPageSize() == null || request.getPageSize() <= 0
                ? 100
                : request.getPageSize();

        if (pageSize > 1000) {
            pageSize = 1000;
        }

        LambdaQueryWrapper<TelecommandSendLog> wrapper = new LambdaQueryWrapper<>();

        if (request.getCommandId() != null) {
            wrapper.eq(TelecommandSendLog::getCommandId, request.getCommandId());
        }

        if (StringUtils.hasText(request.getCmdCode())) {
            wrapper.eq(TelecommandSendLog::getCmdCode, request.getCmdCode());
        }

        if (StringUtils.hasText(request.getOperatorName())) {
            wrapper.like(TelecommandSendLog::getOperatorName, request.getOperatorName());
        }

        if (StringUtils.hasText(request.getOperatorRole())) {
            wrapper.eq(TelecommandSendLog::getOperatorRole, request.getOperatorRole());
        }

        if (StringUtils.hasText(request.getSendStatus())) {
            wrapper.eq(TelecommandSendLog::getSendStatus, request.getSendStatus());
        }

        LocalDateTime beginTime = parseQueryTime(request.getBeginTime(), "beginTime");
        if (beginTime != null) {
            wrapper.ge(TelecommandSendLog::getCreateTime, beginTime);
        }

        LocalDateTime endTime = parseQueryTime(request.getEndTime(), "endTime");
        if (endTime != null) {
            wrapper.le(TelecommandSendLog::getCreateTime, endTime);
        }

        if (StringUtils.hasText(request.getKeyword())) {
            String keyword = request.getKeyword();
            wrapper.and(w -> w
                    .like(TelecommandSendLog::getCmdCode, keyword)
                    .or()
                    .like(TelecommandSendLog::getCmdName, keyword)
                    .or()
                    .like(TelecommandSendLog::getOperatorName, keyword)
                    .or()
                    .like(TelecommandSendLog::getRequestParams, keyword)
                    .or()
                    .like(TelecommandSendLog::getPayloadHex, keyword)
                    .or()
                    .like(TelecommandSendLog::getFinalHex, keyword)
                    .or()
                    .like(TelecommandSendLog::getAckMessage, keyword)
            );
        }

        wrapper.orderByDesc(TelecommandSendLog::getCreateTime)
                .orderByDesc(TelecommandSendLog::getId);

        IPage<TelecommandSendLog> page = sendLogMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        if (!page.getRecords().isEmpty()) {
            var byId = page.getRecords().stream().collect(Collectors.toMap(TelecommandSendLog::getId, entry -> entry));
            String placeholders = String.join(",", Collections.nCopies(byId.size(), "?"));
            jdbc.query("SELECT send_log_id, source_name, destination_name FROM platform_telecommand_audit WHERE send_log_id IN (" + placeholders + ")",
                    row -> {
                        TelecommandSendLog entry = byId.get(row.getLong("send_log_id"));
                        entry.setSourceName(row.getString("source_name"));
                        entry.setDestinationName(row.getString("destination_name"));
                    }, byId.keySet().toArray());
        }
        return page;
    }

    @Override
    public Map<String, Object> importCommandExcel(MultipartFile file, String satelliteName) {
        if (file == null || file.isEmpty()) {
            throw new RuntimeException("请选择需要导入的遥控指令Excel文件");
        }

        if (!StringUtils.hasText(satelliteName)) {
            throw new RuntimeException("请选择导入指令归属的卫星");
        }

        String normalizedSatelliteName = satelliteName.trim();

        String filename = file.getOriginalFilename();
        if (!StringUtils.hasText(filename)
                || !(filename.toLowerCase().endsWith(".xlsx") || filename.toLowerCase().endsWith(".xls"))) {
            throw new RuntimeException("仅支持导入 .xlsx 或 .xls 指令表");
        }

        int inserted = 0;
        int updated = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();

        try (InputStream inputStream = file.getInputStream();
             Workbook workbook = WorkbookFactory.create(inputStream)) {

            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                if (sheet == null) {
                    continue;
                }

                String sourceSheet = sheet.getSheetName();
                for (int rowIndex = 2; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                    Row row = sheet.getRow(rowIndex);
                    if (row == null) {
                        skipped++;
                        continue;
                    }

                    String cmdCode = cellText(row, 5);
                    String payloadHex = cleanHex(cellText(row, 17));

                    if (!StringUtils.hasText(cmdCode) && !StringUtils.hasText(payloadHex)) {
                        skipped++;
                        continue;
                    }

                    if (!StringUtils.hasText(cmdCode)) {
                        errors.add(formatExcelRowError(sourceSheet, rowIndex, "指令代号不能为空"));
                        continue;
                    }

                    if (!StringUtils.hasText(payloadHex)) {
                        errors.add(formatExcelRowError(sourceSheet, rowIndex, cmdCode + " 指令单元数据不能为空"));
                        continue;
                    }

                    try {
                        TelecommandConfig entity = buildCommandFromExcelRow(row, sourceSheet);
                        TelecommandConfig old = commandMapper.selectOne(
                                new LambdaQueryWrapper<TelecommandConfig>()
                                        .eq(TelecommandConfig::getCmdCode, entity.getCmdCode())
                                        .last("LIMIT 1")
                        );

                        if (old == null) {
                            commandMapper.insert(entity);
                            inserted++;
                        } else {
                            entity.setId(old.getId());
                            commandMapper.updateById(entity);
                            updated++;
                        }

                        upsertCommandSatelliteRelation(entity, normalizedSatelliteName, sourceSheet);
                    } catch (Exception e) {
                        errors.add(formatExcelRowError(sourceSheet, rowIndex, e.getMessage()));
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("导入指令表失败: " + e.getMessage(), e);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", errors.isEmpty());
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("skipped", skipped);
        result.put("satelliteName", normalizedSatelliteName);
        result.put("errors", errors);
        result.put("message", errors.isEmpty()
                ? "指令表导入完成"
                : "指令表导入完成，但存在部分行失败");
        return result;
    }

    private TelecommandConfig buildCommandFromExcelRow(Row row, String sourceSheet) {
        TelecommandConfig entity = new TelecommandConfig();
        entity.setSourceSheet(sourceSheet);
        entity.setSerialNo(cellText(row, 0));
        entity.setSenderSubsystem(cellText(row, 1));
        entity.setSenderDevice(cellText(row, 2));
        entity.setTargetSubsystem(cellText(row, 3));
        entity.setTargetDevice(cellText(row, 4));
        entity.setCmdCode(cellText(row, 5));
        entity.setKCode(cellText(row, 6));
        entity.setCmdName(cellText(row, 7));
        entity.setCmdType(defaultText(cellText(row, 8), "TOO"));
        entity.setCmdAttr(cellText(row, 9));
        entity.setChannelNo(cellText(row, 10));
        entity.setPurpose(cellText(row, 11));
        entity.setSendCondition(cellText(row, 12));
        entity.setExecuteCondition(cellText(row, 13));
        entity.setPacketSeqFlag(DEFAULT_PACKET_SEQ_FLAG);
        entity.setPacketNameOrCount(normalizePacketNameOrCount(defaultText(cellText(row, 15), DEFAULT_PACKET_NAME_OR_COUNT)));
        entity.setPacketApid(normalizeDatabaseApid(cellText(row, 16)));
        entity.setPayloadHex(cleanHex(cellText(row, 17)));
        validateHexData(entity.getPayloadHex(), "指令单元数据");
        entity.setRemark(cellText(row, 18));
        entity.setParamRequired(0);
        entity.setParamSchema("[]");
        entity.setParamStartByte(null);
        entity.setRiskLevel("NORMAL");
        entity.setEnabled(1);

        if (!StringUtils.hasText(entity.getCmdName())) {
            throw new RuntimeException(entity.getCmdCode() + " 指令名称不能为空");
        }

        return entity;
    }

    private String cellText(Row row, int columnIndex) {
        Cell cell = row.getCell(columnIndex);
        String text = cell == null ? "" : excelFormatter.formatCellValue(cell);
        if (text == null) {
            return "";
        }
        return text.trim();
    }

    private String defaultText(String value, String defaultValue) {
        return StringUtils.hasText(value) ? value.trim() : defaultValue;
    }

    private void upsertCommandSatelliteRelation(
            TelecommandConfig command,
            String satelliteName,
            String sourceSheet
    ) {
        if (command == null || command.getId() == null || !StringUtils.hasText(satelliteName)) {
            return;
        }

        TelecommandSatelliteRelation old = commandSatelliteRelationMapper.selectOne(
                new LambdaQueryWrapper<TelecommandSatelliteRelation>()
                        .eq(TelecommandSatelliteRelation::getCommandId, command.getId())
                        .eq(TelecommandSatelliteRelation::getSatelliteName, satelliteName)
                        .last("LIMIT 1")
        );

        TelecommandSatelliteRelation relation = new TelecommandSatelliteRelation();
        relation.setCommandId(command.getId());
        relation.setCmdCode(command.getCmdCode());
        relation.setSatelliteName(satelliteName);
        relation.setSourceSheet(sourceSheet);
        relation.setEnabled(1);

        if (old == null) {
            commandSatelliteRelationMapper.insert(relation);
        } else {
            relation.setId(old.getId());
            commandSatelliteRelationMapper.updateById(relation);
        }
    }

    private String formatExcelRowError(String sheetName, int zeroBasedRowIndex, String message) {
        return sheetName + " 第 " + (zeroBasedRowIndex + 1) + " 行: " + message;
    }

    @Override
    public List<TelecommandGroupResponse> listCommandGroups() {
        List<TelecommandGroup> groups = commandGroupMapper.selectList(
                new LambdaQueryWrapper<TelecommandGroup>()
                        .eq(TelecommandGroup::getEnabled, 1)
                        .orderByDesc(TelecommandGroup::getUpdateTime)
        );

        if (groups == null || groups.isEmpty()) {
            return Collections.emptyList();
        }

        return groups.stream()
                .map(this::toGroupResponse)
                .collect(Collectors.toList());
    }

    @Override
    public TelecommandGroupResponse getCommandGroup(Long id) {
        if (id == null) {
            throw new RuntimeException("指令组ID不能为空");
        }

        TelecommandGroup group = commandGroupMapper.selectById(id);
        if (group == null || Objects.equals(group.getEnabled(), 0)) {
            throw new RuntimeException("指令组不存在");
        }

        return toGroupResponse(group);
    }

    @Override
    public Long saveCommandGroup(TelecommandGroupRequest request) {
        validateCommandGroupRequest(request);

        TelecommandGroup entity = new TelecommandGroup();
        entity.setGroupName(request.getGroupName().trim());
        entity.setSatelliteName(request.getSatelliteName().trim());
        entity.setIntervalSeconds(request.getIntervalSeconds());
        entity.setRemark(request.getRemark());
        entity.setCreatedBy(StringUtils.hasText(request.getCreatedBy()) ? request.getCreatedBy().trim() : null);
        entity.setEnabled(1);

        try {
            entity.setItemsJson(objectMapper.writeValueAsString(request.getItems()));
        } catch (Exception e) {
            throw new RuntimeException("指令组内容序列化失败: " + e.getMessage(), e);
        }

        if (request.getId() == null) {
            commandGroupMapper.insert(entity);
            return entity.getId();
        }

        TelecommandGroup old = commandGroupMapper.selectById(request.getId());
        if (old == null || Objects.equals(old.getEnabled(), 0)) {
            throw new RuntimeException("指令组不存在");
        }

        entity.setId(request.getId());
        commandGroupMapper.updateById(entity);
        return request.getId();
    }

    @Override
    public Boolean deleteCommandGroup(Long id) {
        if (id == null) {
            throw new RuntimeException("指令组ID不能为空");
        }

        TelecommandGroup entity = new TelecommandGroup();
        entity.setId(id);
        entity.setEnabled(0);
        return commandGroupMapper.updateById(entity) > 0;
    }

    private LocalDateTime parseQueryTime(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            return null;
        }

        String text = value.trim();
        List<DateTimeFormatter> formatters = List.of(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME
        );

        for (DateTimeFormatter formatter : formatters) {
            try {
                return LocalDateTime.parse(text, formatter);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }

        throw new RuntimeException(fieldName + "格式错误，支持yyyy-MM-dd HH:mm:ss或ISO_LOCAL_DATE_TIME");
    }

    private void validateCommandGroupRequest(TelecommandGroupRequest request) {
        if (request == null) {
            throw new RuntimeException("指令组不能为空");
        }

        if (!StringUtils.hasText(request.getGroupName())) {
            throw new RuntimeException("指令组名称不能为空");
        }

        if (!StringUtils.hasText(request.getSatelliteName())) {
            throw new RuntimeException("目标卫星不能为空");
        }

        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new RuntimeException("指令组至少需要包含一条指令");
        }

        Instant previous = null;
        boolean scheduled = request.getItems().stream().anyMatch(item -> item != null && StringUtils.hasText(item.getSendAt()));
        for (TelecommandGroupRequest.GroupCommandItem item : request.getItems()) {
            if (item == null || item.getCommandId() == null) {
                throw new RuntimeException("指令组中存在空指令");
            }

            TelecommandConfig command = commandMapper.selectById(item.getCommandId());
            if (command == null) {
                throw new RuntimeException("指令不存在: " + item.getCommandId());
            }
            if (scheduled) {
                try {
                    if (!StringUtils.hasText(item.getSendAt())) throw new IllegalArgumentException();
                    Instant next = Instant.parse(item.getSendAt());
                    if (previous != null && !next.isAfter(previous)) throw new IllegalArgumentException();
                    previous = next;
                } catch (RuntimeException invalid) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "绝对发送时间须逐条填写并按顺序递增");
                }
            }
        }
    }

    @Override
    public List<TelecommandConfig> importGroupExcel(MultipartFile file, String satelliteName) {
        if (file.isEmpty() || file.getSize() > 5L * 1024 * 1024 || !StringUtils.hasText(satelliteName)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择目标卫星和不超过 5 MB 的指令组 Excel");
        }
        try (InputStream input = file.getInputStream(); Workbook workbook = WorkbookFactory.create(input)) {
            Sheet sheet = workbook.getSheetAt(0);
            if (sheet.getLastRowNum() > 500 || sheet.getRow(0) == null
                    || !Set.of("指令代号", "commandCode").contains(cellText(sheet.getRow(0), 0))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "首列应为指令代号，最多 500 条");
            }
            List<TelecommandConfig> commands = new ArrayList<>();
            for (int index = 1; index <= sheet.getLastRowNum(); index++) {
                Row row = sheet.getRow(index);
                if (row == null) continue;
                String code = cellText(row, 0);
                if (!StringUtils.hasText(code)) continue;
                var matches = commandSatelliteRelationMapper.selectList(new LambdaQueryWrapper<TelecommandSatelliteRelation>()
                        .eq(TelecommandSatelliteRelation::getSatelliteName, satelliteName)
                        .eq(TelecommandSatelliteRelation::getEnabled, 1)
                        .eq(TelecommandSatelliteRelation::getCmdCode, code));
                var active = matches.stream().map(item -> commandMapper.selectById(item.getCommandId()))
                        .filter(item -> item != null && Integer.valueOf(1).equals(item.getEnabled())).toList();
                if (active.size() != 1) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "第 " + (index + 1) + " 行指令不存在或代号不唯一");
                }
                commands.add(active.get(0));
            }
            if (commands.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "没有可导入的指令");
            return commands;
        } catch (ResponseStatusException error) {
            throw error;
        } catch (Exception error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取指令组 Excel");
        }
    }

    private TelecommandGroupResponse toGroupResponse(TelecommandGroup group) {
        TelecommandGroupResponse response = new TelecommandGroupResponse();
        response.setId(group.getId());
        response.setGroupName(group.getGroupName());
        response.setSatelliteName(group.getSatelliteName());
        response.setIntervalSeconds(group.getIntervalSeconds());
        response.setRemark(group.getRemark());
        response.setCreatedBy(group.getCreatedBy());
        response.setEnabled(group.getEnabled());
        response.setCreateTime(group.getCreateTime());
        response.setUpdateTime(group.getUpdateTime());
        response.setItems(parseGroupItems(group.getItemsJson()));
        return response;
    }

    private List<TelecommandGroupResponse.GroupCommandItem> parseGroupItems(String itemsJson) {
        if (!StringUtils.hasText(itemsJson)) {
            return Collections.emptyList();
        }

        try {
            JsonNode root = objectMapper.readTree(itemsJson);
            if (!root.isArray()) {
                return Collections.emptyList();
            }

            List<TelecommandGroupResponse.GroupCommandItem> result = new ArrayList<>();
            for (JsonNode node : root) {
                Long commandId = node.path("commandId").isNumber()
                        ? node.path("commandId").asLong()
                        : null;
                if (commandId == null) {
                    continue;
                }

                TelecommandGroupResponse.GroupCommandItem item = new TelecommandGroupResponse.GroupCommandItem();
                item.setCommandId(commandId);
                item.setSendAt(node.path("sendAt").asText(null));
                item.setParams(objectMapper.convertValue(
                        node.path("params").isMissingNode() ? objectMapper.createObjectNode() : node.path("params"),
                        Map.class
                ));
                item.setCommand(commandMapper.selectById(commandId));
                result.add(item);
            }

            return result;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * 校验新增指令请求。
     */
    private void validateCreateRequest(TelecommandCreateRequest request) {
        if (request == null) {
            throw new RuntimeException("指令配置不能为空");
        }

        if (!StringUtils.hasText(request.getCmdCode())) {
            throw new RuntimeException("指令代号不能为空");
        }

        if (!StringUtils.hasText(request.getCmdName())) {
            throw new RuntimeException("指令名称不能为空");
        }

        if (!StringUtils.hasText(request.getPacketApid())) {
            throw new RuntimeException("packet_apid不能为空");
        }

        normalizeDatabaseApid(request.getPacketApid());

        if (!StringUtils.hasText(request.getPayloadHex())) {
            throw new RuntimeException("指令单元数据不能为空");
        }

        String payloadHex = cleanHex(request.getPayloadHex());

        validateHexData(payloadHex, "指令单元数据");
    }

    /**
     * 根据数据库配置和输入参数生成原始指令单元数据。
     *
     * 此方法返回的内容不包含：
     * 1. 末尾自动补充的00；
     * 2. 服务头5001；
     * 3. 主导头；
     * 4. EB90外层封装；
     * 5. 校验和。
     */
    private String buildPayloadHex(TelecommandConfig command, Map<String, Object> params) {
        String payloadHex = cleanHex(command.getPayloadHex());

        validateHexData(payloadHex, "指令单元数据");

        if (command.getParamRequired() == null || command.getParamRequired() == 0) {
            return payloadHex;
        }

        if (params == null || params.isEmpty()) {
            throw new RuntimeException("该指令需要填写设定值");
        }

        if (!StringUtils.hasText(command.getParamSchema())) {
            throw new RuntimeException("该指令缺少参数定义paramSchema");
        }

        try {
            JsonNode schemaArray = objectMapper.readTree(command.getParamSchema());

            if (!schemaArray.isArray()) {
                throw new RuntimeException("paramSchema必须为JSON数组");
            }

            String result = payloadHex;

            for (JsonNode schema : schemaArray) {
                String name = schema.path("name").asText("value");
                String type = schema.path("type").asText("uint16");
                int byteLength = schema.path("byteLength").asInt(defaultByteLength(type));
                int offsetFromEnd = schema.path("offsetFromEnd").asInt(byteLength);

                Object value = params.get(name);

                if (value == null) {
                    throw new RuntimeException("缺少参数：" + name);
                }

                String valueHex = encodeValueToHex(type, value, byteLength);

                int startByte;

                if (command.getParamStartByte() != null) {
                    startByte = command.getParamStartByte();
                } else {
                    startByte = result.length() / 2 - offsetFromEnd;
                }

                int startIndex = startByte * 2;
                int endIndex = startIndex + byteLength * 2;

                if (startIndex < 0 || endIndex > result.length()) {
                    throw new RuntimeException("参数替换位置超出payload范围，参数名称：" + name);
                }

                if (valueHex.length() != byteLength * 2) {
                    throw new RuntimeException(
                            "参数编码长度与byteLength不一致，参数名称：" + name
                    );
                }

                result = result.substring(0, startIndex)
                        + valueHex
                        + result.substring(endIndex);
            }

            return result;

        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("生成参数化指令失败：" + e.getMessage());
        }
    }

    /**
     * 在原始指令单元末尾自动追加00。
     *
     * 注意：
     * 数据库payload_hex不需要手动增加该00，
     * 否则会导致发送时重复追加。
     */
    private String buildCommandUnitWithEndHex(String commandUnitHex) {
        commandUnitHex = cleanHex(commandUnitHex);

        validateHexData(commandUnitHex, "指令单元数据");

        return commandUnitHex + COMMAND_UNIT_END_BYTE;
    }

    /**
     * 生成应用数据。
     *
     * 应用数据 =
     * 50 + 01 + 指令单元数据 + 00
     */
    private String buildApplicationDataHex(String commandUnitWithEndHex) {
        commandUnitWithEndHex = cleanHex(commandUnitWithEndHex);

        validateHexData(commandUnitWithEndHex, "完整指令单元数据");

        return SERVICE_TYPE_CODE
                + SERVICE_SUB_TYPE
                + commandUnitWithEndHex;
    }

    /**
     * 生成实际包标识字段。
     *
     * 数据库存储值：
     * 011A
     *
     * 实际发送值：
     * 111A
     *
     * 原因：
     * 需要自动补上副导头标志位1000H。
     */
    private String buildPacketIdentifierHex(String databaseApidHex) {
        String normalizedApid = normalizeDatabaseApid(databaseApidHex);

        int rawValue = Integer.parseInt(normalizedApid, 16);

        /*
         * 只取APID低11位，再设置副导头标志位。
         * 无论数据库中暂时存的是011A还是111A，
         * 最终都会稳定输出111A。
         */
        int apidValue = rawValue & APID_MASK;
        int packetIdentifier = SECONDARY_HEADER_FLAG_MASK | apidValue;

        return String.format("%04X", packetIdentifier);
    }

    /**
     * 生成序列控制字段。
     *
     * 高2位：序列标志11b；
     * 低14位：包序列控制字段。
     *
     * 默认：
     * 11 + 00000000000000 = C000。
     */
    private String buildSequenceControlHex(String packetNameOrCount) {
        String normalizedCount = normalizePacketNameOrCount(packetNameOrCount);

        int sequenceFlagValue = Integer.parseInt(DEFAULT_PACKET_SEQ_FLAG, 2);
        int packetCountValue = Integer.parseInt(normalizedCount, 2);

        int sequenceControlValue = (sequenceFlagValue << 14) | packetCountValue;

        return String.format("%04X", sequenceControlValue);
    }

    /**
     * 生成完整数据域：
     *
     * 包标识字段
     * + 序列控制字段
     * + 包长
     * + 应用数据。
     *
     * 根据你提供的两条正确报文：
     *
     * ID=143：
     * 指令单元原始数据42字节；
     * 自动补00后为43字节；
     * 包长 = 002B。
     *
     * ID=144：
     * 指令单元原始数据12字节；
     * 自动补00后为13字节；
     * 包长 = 000D。
     */
    private String buildDataFieldHex(String packetIdentifierHex,
                                     String sequenceControlHex,
                                     String commandUnitWithEndHex,
                                     String applicationDataHex) {

        packetIdentifierHex = cleanHex(packetIdentifierHex);
        sequenceControlHex = cleanHex(sequenceControlHex);
        commandUnitWithEndHex = cleanHex(commandUnitWithEndHex);
        applicationDataHex = cleanHex(applicationDataHex);

        validateHexData(packetIdentifierHex, "包标识字段");
        validateHexData(sequenceControlHex, "序列控制字段");
        validateHexData(commandUnitWithEndHex, "完整指令单元数据");
        validateHexData(applicationDataHex, "应用数据");

        if (packetIdentifierHex.length() != 4) {
            throw new RuntimeException("包标识字段必须为2Bytes");
        }

        if (sequenceControlHex.length() != 4) {
            throw new RuntimeException("序列控制字段必须为2Bytes");
        }

        /*
         * 根据正确报文，包长等于：
         * 指令单元原始数据 + 自动补充的结尾00 的总字节数。
         *
         * 也等于：
         * 应用数据总字节数 - 服务类型码1Byte - 服务子类型1Byte。
         */
        int packetLength = commandUnitWithEndHex.length() / 2;

        if (packetLength <= 0 || packetLength > 0xFFFF) {
            throw new RuntimeException("包长字段超出允许范围");
        }

        String packetLengthHex = String.format("%04X", packetLength);

        return packetIdentifierHex
                + sequenceControlHex
                + packetLengthHex
                + applicationDataHex;
    }

    /**
     * 生成最终EB90报文。
     *
     * 外层有效长度 =
     * 主导头6Bytes + 应用数据字节数。
     *
     * ID=143：
     * 6 + 45 = 51 = 0033。
     *
     * ID=144：
     * 6 + 15 = 21 = 0015。
     */
    private String buildOuterCommandFrame(String dataFieldHex) {
        dataFieldHex = cleanHex(dataFieldHex);

        validateHexData(dataFieldHex, "外层数据域");

        int dataFieldLength = dataFieldHex.length() / 2;

        if (dataFieldLength > 0xFFFF) {
            throw new RuntimeException("外层数据域长度超过2Bytes可表示范围");
        }

        String validLengthHex = String.format("%04X", dataFieldLength);

        String checksumBody = OUTER_APPLICATION_TYPE
                + validLengthHex
                + dataFieldHex;

        int checksum = calcChecksum(checksumBody);

        return OUTER_SYNC_CODE
                + checksumBody
                + String.format("%02X", checksum);
    }

    /**
     * 规范化数据库中的packet_apid。
     *
     * 推荐数据库保存：
     * 011A
     *
     * 发送时由buildPacketIdentifierHex方法自动编码为：
     * 111A
     */
    private String normalizeDatabaseApid(String packetApid) {
        if (!StringUtils.hasText(packetApid)) {
            throw new RuntimeException("packet_apid不能为空");
        }

        String value = packetApid.trim()
                .replaceAll("[\\s,，:_-]+", "")
                .toUpperCase();

        if (value.startsWith("0X")) {
            value = value.substring(2);
        }

        if (!value.matches("^[0-9A-F]+$")) {
            throw new RuntimeException("packet_apid必须为十六进制字符串，例如011A");
        }

        if (value.length() > 4) {
            throw new RuntimeException("packet_apid超过2Bytes长度");
        }

        int rawValue = Integer.parseInt(value, 16);

        /*
         * 允许数据库历史数据暂时为111A；
         * 实际编码时仅使用低11bit APID部分。
         */
        int apidValue = rawValue & APID_MASK;

        return String.format("%04X", apidValue);
    }

    /**
     * 规范化14bit包序列控制值。
     *
     * 支持：
     * 00000000000000
     * 0001
     * 0x0001
     */
    private String normalizePacketNameOrCount(String packetNameOrCount) {
        if (!StringUtils.hasText(packetNameOrCount)) {
            return DEFAULT_PACKET_NAME_OR_COUNT;
        }

        String value = packetNameOrCount.trim()
                .replaceAll("\\s+", "")
                .toUpperCase();

        int countValue;

        try {
            if (value.matches("^[01]{14}$")) {
                countValue = Integer.parseInt(value, 2);
            } else {
                if (value.startsWith("0X")) {
                    value = value.substring(2);
                }

                if (!value.matches("^[0-9A-F]+$")) {
                    throw new RuntimeException(
                            "packet_name_or_count格式错误，支持14位二进制或十六进制"
                    );
                }

                countValue = Integer.parseInt(value, 16);
            }

        } catch (NumberFormatException e) {
            throw new RuntimeException("packet_name_or_count格式错误：" + packetNameOrCount);
        }

        if (countValue < 0 || countValue > 0x3FFF) {
            throw new RuntimeException("packet_name_or_count超出14bit范围");
        }

        String binaryValue = Integer.toBinaryString(countValue);

        return String.format("%14s", binaryValue).replace(' ', '0');
    }

    /**
     * 根据类型将参数编码为十六进制。
     */
    private String encodeValueToHex(String type, Object value, int byteLength) {
        if (!StringUtils.hasText(type)) {
            throw new RuntimeException("参数类型不能为空");
        }

        String result;

        switch (type.toLowerCase()) {
            case "uint8": {
                int v = Integer.parseInt(String.valueOf(value));

                if (v < 0 || v > 255) {
                    throw new RuntimeException("uint8取值范围为0~255");
                }

                result = String.format("%02X", v);
                break;
            }

            case "uint16": {
                int v = Integer.parseInt(String.valueOf(value));

                if (v < 0 || v > 65535) {
                    throw new RuntimeException("uint16取值范围为0~65535");
                }

                result = String.format("%04X", v);
                break;
            }

            case "int16": {
                int v = Integer.parseInt(String.valueOf(value));

                if (v < -32768 || v > 32767) {
                    throw new RuntimeException("int16取值范围为-32768~32767");
                }

                result = String.format("%04X", v & 0xFFFF);
                break;
            }

            case "uint32": {
                long v = Long.parseLong(String.valueOf(value));

                if (v < 0 || v > 0xFFFFFFFFL) {
                    throw new RuntimeException("uint32取值范围为0~4294967295");
                }

                result = String.format("%08X", v);
                break;
            }

            case "float": {
                float f = Float.parseFloat(String.valueOf(value));
                int bits = Float.floatToIntBits(f);
                result = String.format("%08X", bits);
                break;
            }

            default:
                throw new RuntimeException("暂不支持参数类型：" + type);
        }

        if (result.length() != byteLength * 2) {
            throw new RuntimeException(
                    "参数类型" + type + "编码长度与byteLength=" + byteLength + "不一致"
            );
        }

        return result;
    }

    /**
     * 获取参数类型默认字节长度。
     */
    private int defaultByteLength(String type) {
        if (!StringUtils.hasText(type)) {
            return 2;
        }

        switch (type.toLowerCase()) {
            case "uint8":
                return 1;

            case "uint16":
            case "int16":
                return 2;

            case "uint32":
            case "float":
                return 4;

            default:
                return 2;
        }
    }

    /**
     * 计算累加和。
     *
     * 计算范围：
     * 1E + 有效长度 + 数据域。
     *
     * 不包含：
     * EB90和最终校验和字段。
     */
    private int calcChecksum(String hex) {
        hex = cleanHex(hex);

        validateHexData(hex, "校验数据");

        int sum = 0;

        for (int i = 0; i < hex.length(); i += 2) {
            int value = Integer.parseInt(hex.substring(i, i + 2), 16);
            sum += value;
        }

        return sum & 0xFF;
    }

    /**
     * 校验十六进制字符串。
     */
    private void validateHexData(String hex, String fieldName) {
        if (!StringUtils.hasText(hex)) {
            throw new RuntimeException(fieldName + "不能为空");
        }

        if ((hex.length() & 1) != 0) {
            throw new RuntimeException(fieldName + "长度必须为偶数");
        }

        if (!hex.matches("^[0-9A-F]+$")) {
            throw new RuntimeException(fieldName + "只能包含0-9和A-F");
        }
    }

    /**
     * 清理十六进制字符串。
     */
    private String cleanHex(String hex) {
        if (hex == null) {
            return "";
        }

        return hex.replaceAll("[\\s,，:_-]+", "")
                .toUpperCase();
    }
}
