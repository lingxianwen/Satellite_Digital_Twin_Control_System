package org.example.satellite.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.satellite.entity.TelecommandConfig;
import org.example.satellite.entity.TelecommandSatelliteRelation;
import org.example.satellite.mapper.TelecommandConfigMapper;
import org.example.satellite.mapper.TelecommandSatelliteRelationMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seeds dedicated propulsion/ignition/cutoff/cutaway telecommands into tc_command_config
 * and maintains the live digital-twin maneuver/ignition state per satellite so that
 * sending telecommands from /command immediately ignites 3D thrusters & internal flow VFX.
 */
@Slf4j
@Component
@RestController
@RequestMapping("/api/simulation/maneuvers")
@RequiredArgsConstructor
public class IgnitionCommandSupport implements ApplicationRunner {

    private final TelecommandConfigMapper commandMapper;
    private final TelecommandSatelliteRelationMapper relationMapper;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TwinEventController events;

    private final ConcurrentHashMap<String, IgnitionState> liveStates = new ConcurrentHashMap<>();
    private volatile boolean tableReady = false;

    public record ThrusterMap(boolean main, boolean yawPos, boolean yawNeg, boolean pitchPos, boolean pitchNeg) {}
    public record AttitudeDelta(double roll, double pitch, double yaw) {}
    public record IgnitionEffect(
            boolean cutaway,
            ThrusterMap thrusters,
            AttitudeDelta attitudeDelta,
            String label
    ) {}
    public record IgnitionState(
            String satelliteId,
            boolean cutaway,
            ThrusterMap thrusters,
            AttitudeDelta attitudeDelta,
            String cmdCode,
            String cmdName,
            String label,
            long updatedAt
    ) {}

    private record SeedCmd(
            String code,
            String name,
            String subsystem,
            String device,
            String apid,
            String payloadHex,
            String risk,
            String purpose
    ) {}

    private static final List<SeedCmd> SEED_COMMANDS = List.of(
            new SeedCmd("K99001", "主发动机变轨点火（持续推进）", "推进系统", "主发动机", "01B1", "A1010001FF01", "DANGER",
                    "开启推进总阀与燃烧室点火器，触发主发动机持续推力燃烧及内部四级推进流发光"),
            new SeedCmd("K99002", "右偏航 RCS 姿态转向点火", "GNC姿控", "RCS偏航喷管组", "01B2", "A102001E0001", "WARN",
                    "启动右偏航反向对偶 RCS 微推力器脉冲，执行 +30° 偏航机动"),
            new SeedCmd("K99003", "左偏航 RCS 姿态转向点火", "GNC姿控", "RCS偏航喷管组", "01B2", "A102FFE20001", "WARN",
                    "启动左偏航反向对偶 RCS 微推力器脉冲，执行 -30° 偏航机动"),
            new SeedCmd("K99004", "抬头俯仰 RCS 点火", "GNC姿控", "RCS俯仰喷管组", "01B2", "A10300120001", "WARN",
                    "启动俯仰正向 RCS 微推力器，执行 +18° 抬头姿态机动"),
            new SeedCmd("K99005", "低头俯仰 RCS 点火", "GNC姿控", "RCS俯仰喷管组", "01B2", "A103FFEE0001", "WARN",
                    "启动俯仰负向 RCS 微推力器，执行 -18° 低头姿态机动"),
            new SeedCmd("K99006", "推进系统联合点火（主推+偏航转向）", "推进系统", "主推与RCS联控", "01B1", "A10401180001", "DANGER",
                    "同步点燃主发动机与右偏航 RCS 喷管，执行复合轨道机动"),
            new SeedCmd("K99007", "推进系统全通道熄火关机", "推进系统", "推进总阀", "01B1", "A10000000000", "NORMAL",
                    "关闭主推与全部 RCS 推进阀门，停止燃烧室点火并恢复姿态归零"),
            new SeedCmd("K99008", "开启外壳透视（内部推进检测）", "综合电子", "星体热控外壳", "01B0", "A10500010000", "NORMAL",
                    "切换卫星数字孪生外壳为内部透视状态，用于观测贮箱、飞轮与管路状态")
    );

    private static final List<String> DEFAULT_BIND_SATS = List.of("xw01", "xw02", "xw03", "xw04", "xw_test");

    @Override
    public void run(ApplicationArguments args) {
        try {
            ensureIgnitionTable();
            loadPersistedStates();
        } catch (Exception e) {
            log.warn("Could not initialize persisted ignition states: {}", e.getMessage());
        }
        try {
            seedIgnitionCommands();
        } catch (Exception e) {
            log.warn("Could not seed propulsion ignition commands: {}", e.getMessage());
        }
    }

    private void ensureIgnitionTable() {
        if (tableReady) return;
        synchronized (this) {
            if (tableReady) return;
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS platform_ignition_state (
                        satellite_id VARCHAR(128) PRIMARY KEY,
                        cutaway TINYINT(1) NOT NULL DEFAULT 0,
                        thrusters_json VARCHAR(512) NOT NULL,
                        attitude_json VARCHAR(512) NOT NULL,
                        cmd_code VARCHAR(64) NOT NULL DEFAULT 'MANUAL',
                        cmd_name VARCHAR(128) NOT NULL DEFAULT '',
                        label VARCHAR(255) NOT NULL DEFAULT '',
                        updated_at_ms BIGINT NOT NULL
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            tableReady = true;
        }
    }

    private void loadPersistedStates() {
        ensureIgnitionTable();
        List<IgnitionState> rows = jdbc.query("""
                SELECT satellite_id, cutaway, thrusters_json, attitude_json, cmd_code, cmd_name, label, updated_at_ms
                FROM platform_ignition_state
                """, (rs, idx) -> {
            ThrusterMap thr = new ThrusterMap(false, false, false, false, false);
            AttitudeDelta att = new AttitudeDelta(0, 0, 0);
            try {
                thr = json.readValue(rs.getString("thrusters_json"), ThrusterMap.class);
            } catch (Exception ignored) {}
            try {
                att = json.readValue(rs.getString("attitude_json"), AttitudeDelta.class);
            } catch (Exception ignored) {}
            return new IgnitionState(
                    rs.getString("satellite_id"),
                    rs.getInt("cutaway") != 0,
                    thr,
                    att,
                    rs.getString("cmd_code"),
                    rs.getString("cmd_name"),
                    rs.getString("label"),
                    rs.getLong("updated_at_ms")
            );
        });
        for (IgnitionState state : rows) {
            liveStates.put(state.satelliteId(), state);
        }
        log.info("Loaded {} persisted ignition states from H2.", rows.size());
    }

    private void persistAndBroadcast(IgnitionState state) {
        liveStates.put(state.satelliteId(), state);
        try {
            ensureIgnitionTable();
            String thrJson = json.writeValueAsString(state.thrusters());
            String attJson = json.writeValueAsString(state.attitudeDelta());
            jdbc.update("""
                    INSERT INTO platform_ignition_state
                        (satellite_id, cutaway, thrusters_json, attitude_json, cmd_code, cmd_name, label, updated_at_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE
                        cutaway = VALUES(cutaway),
                        thrusters_json = VALUES(thrusters_json),
                        attitude_json = VALUES(attitude_json),
                        cmd_code = VALUES(cmd_code),
                        cmd_name = VALUES(cmd_name),
                        label = VALUES(label),
                        updated_at_ms = VALUES(updated_at_ms)
                    """,
                    state.satelliteId(),
                    state.cutaway() ? 1 : 0,
                    thrJson,
                    attJson,
                    state.cmdCode(),
                    state.cmdName(),
                    state.label(),
                    state.updatedAt()
            );
        } catch (Exception e) {
            log.warn("Failed to persist ignition state for {}: {}", state.satelliteId(), e.getMessage());
        }
        events.broadcast("maneuver:updated", state);
    }

    private void seedIgnitionCommands() {
        LocalDateTime now = LocalDateTime.now();
        int serial = 9001;
        for (SeedCmd s : SEED_COMMANDS) {
            TelecommandConfig existing = commandMapper.selectOne(
                    new LambdaQueryWrapper<TelecommandConfig>().eq(TelecommandConfig::getCmdCode, s.code()).last("LIMIT 1")
            );
            Long cmdId;
            if (existing == null) {
                TelecommandConfig cfg = new TelecommandConfig();
                cfg.setSourceSheet("推进点火遥控指令");
                cfg.setSerialNo(String.valueOf(serial));
                cfg.setSenderSubsystem("地面测控中心");
                cfg.setSenderDevice("遥控发令终端");
                cfg.setTargetSubsystem(s.subsystem());
                cfg.setTargetDevice(s.device());
                cfg.setCmdCode(s.code());
                cfg.setKCode(s.code());
                cfg.setCmdName(s.name());
                cfg.setCmdType("ZOO");
                cfg.setCmdAttr("推进联动");
                cfg.setChannelNo("CH-" + (serial - 9000));
                cfg.setPurpose(s.purpose());
                cfg.setSendCondition("测控链路在线或本地仿真就绪");
                cfg.setExecuteCondition("推进剂余量 > 5%，母线电压正常");
                cfg.setPacketSeqFlag("11");
                cfg.setPacketNameOrCount("00000000000000");
                cfg.setPacketApid(s.apid());
                cfg.setPayloadHex(s.payloadHex());
                cfg.setRemark("系统预置推进/点火数字孪生联动指令");
                cfg.setParamRequired(0);
                cfg.setParamSchema("[]");
                cfg.setRiskLevel(s.risk());
                cfg.setEnabled(1);
                cfg.setCreateTime(now);
                cfg.setUpdateTime(now);
                commandMapper.insert(cfg);
                cmdId = cfg.getId();
                log.info("Seeded propulsion telecommand {} ({})", s.code(), s.name());
            } else {
                cmdId = existing.getId();
            }

            if (cmdId != null) {
                for (String sat : DEFAULT_BIND_SATS) {
                    Long count = relationMapper.selectCount(
                            new LambdaQueryWrapper<TelecommandSatelliteRelation>()
                                    .eq(TelecommandSatelliteRelation::getCommandId, cmdId)
                                    .eq(TelecommandSatelliteRelation::getSatelliteName, sat)
                    );
                    if (count == null || count == 0) {
                        TelecommandSatelliteRelation rel = new TelecommandSatelliteRelation();
                        rel.setCommandId(cmdId);
                        rel.setCmdCode(s.code());
                        rel.setSatelliteName(sat);
                        rel.setSourceSheet("推进点火遥控指令");
                        rel.setEnabled(1);
                        rel.setCreateTime(now);
                        rel.setUpdateTime(now);
                        relationMapper.insert(rel);
                    }
                }
            }
            serial++;
        }
    }

    public static IgnitionEffect parseIgnitionEffect(TelecommandConfig command) {
        if (command == null) return null;
        String code = Optional.ofNullable(command.getCmdCode()).orElse("").trim().toUpperCase();
        String name = Optional.ofNullable(command.getCmdName()).orElse("");
        String purpose = Optional.ofNullable(command.getPurpose()).orElse("");
        String combined = code + " " + name + " " + purpose;

        return switch (code) {
            case "K99001" -> new IgnitionEffect(true,
                    new ThrusterMap(true, false, false, false, false),
                    new AttitudeDelta(0, 0, 0), "主发动机变轨点火");
            case "K99002" -> new IgnitionEffect(true,
                    new ThrusterMap(false, true, false, false, false),
                    new AttitudeDelta(0, 0, 30), "右偏航 RCS 点火");
            case "K99003" -> new IgnitionEffect(true,
                    new ThrusterMap(false, false, true, false, false),
                    new AttitudeDelta(0, 0, -30), "左偏航 RCS 点火");
            case "K99004" -> new IgnitionEffect(true,
                    new ThrusterMap(false, false, false, true, false),
                    new AttitudeDelta(0, 18, 0), "抬头俯仰 RCS 点火");
            case "K99005" -> new IgnitionEffect(true,
                    new ThrusterMap(false, false, false, false, true),
                    new AttitudeDelta(0, -18, 0), "低头俯仰 RCS 点火");
            case "K99006" -> new IgnitionEffect(true,
                    new ThrusterMap(true, true, false, false, false),
                    new AttitudeDelta(0, 8, 24), "主推+偏航联合点火");
            case "K99007" -> new IgnitionEffect(false,
                    new ThrusterMap(false, false, false, false, false),
                    new AttitudeDelta(0, 0, 0), "推进全通道熄火");
            case "K99008" -> new IgnitionEffect(true,
                    new ThrusterMap(false, false, false, false, false),
                    new AttitudeDelta(0, 0, 0), "内部透视检测");
            default -> {
                if (combined.contains("熄火") || combined.contains("停火") || combined.contains("关机")) {
                    yield new IgnitionEffect(false,
                            new ThrusterMap(false, false, false, false, false),
                            new AttitudeDelta(0, 0, 0), "推进熄火关机");
                }
                if (combined.contains("点火") || combined.contains("主发动机") || combined.contains("变轨喷气")) {
                    boolean yawPos = combined.contains("右偏航");
                    boolean yawNeg = combined.contains("左偏航");
                    boolean pitchPos = combined.contains("抬头");
                    boolean pitchNeg = combined.contains("低头");
                    boolean main = (!yawPos && !yawNeg && !pitchPos && !pitchNeg) || combined.contains("主推") || combined.contains("联合") || combined.contains("主发动机");
                    yield new IgnitionEffect(true,
                            new ThrusterMap(main, yawPos, yawNeg, pitchPos, pitchNeg),
                            new AttitudeDelta(0, pitchPos ? 18 : pitchNeg ? -18 : 0, yawPos ? 30 : yawNeg ? -30 : 0),
                            name.isBlank() ? "推进点火" : name);
                }
                yield null;
            }
        };
    }

    public IgnitionState recordEffect(String satelliteId, IgnitionEffect effect, String cmdCode, String cmdName) {
        IgnitionState state = new IgnitionState(
                satelliteId,
                effect.cutaway(),
                effect.thrusters(),
                effect.attitudeDelta(),
                cmdCode,
                cmdName,
                effect.label(),
                System.currentTimeMillis()
        );
        persistAndBroadcast(state);
        return state;
    }

    @GetMapping
    public Map<String, IgnitionState> listAll() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(liveStates));
    }

    @PostMapping
    public IgnitionState updateState(@RequestBody IgnitionState body) {
        String sat = (body.satelliteId() == null || body.satelliteId().isBlank()) ? "LOCAL-01" : body.satelliteId().trim();
        IgnitionState saved = new IgnitionState(
                sat,
                body.cutaway(),
                body.thrusters() != null ? body.thrusters() : new ThrusterMap(false, false, false, false, false),
                body.attitudeDelta() != null ? body.attitudeDelta() : new AttitudeDelta(0, 0, 0),
                body.cmdCode() != null ? body.cmdCode() : "MANUAL",
                body.cmdName() != null ? body.cmdName() : "手动控制",
                body.label() != null ? body.label() : (body.cutaway() ? "内部透视" : "推进待机"),
                System.currentTimeMillis()
        );
        persistAndBroadcast(saved);
        return saved;
    }
}
