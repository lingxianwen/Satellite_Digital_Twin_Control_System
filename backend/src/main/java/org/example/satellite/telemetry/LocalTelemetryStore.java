package org.example.satellite.telemetry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.h2.jdbcx.JdbcConnectionPool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class LocalTelemetryStore {
    private static final long RETENTION_HOURS = 2;
    private static final long RETENTION_MS = TimeUnit.HOURS.toMillis(RETENTION_HOURS);
    private static final int CATALOG_SIZE = 4;
    private static final double ORBIT_RADIUS = 7_000_000;
    private static final double ANGULAR_RATE = Math.sqrt(3.986004418e14 / Math.pow(ORBIT_RADIUS, 3));
    private static final double INCLINATION = Math.toRadians(43);
    private static final List<Map<String, String>> GROUPS = List.of(
            Map.of("apid", "01B0", "sourcePacketName", "综合电子"),
            Map.of("apid", "01B1", "sourcePacketName", "GNSS 定轨"),
            Map.of("apid", "01B2", "sourcePacketName", "姿态控制"),
            Map.of("apid", "01B3", "sourcePacketName", "热控系统"),
            Map.of("apid", "01B4", "sourcePacketName", "电源系统"),
            Map.of("apid", "01A7", "sourcePacketName", "星间通信")
    );

    private final JdbcConnectionPool pool;
    private final ObjectMapper json;
    private final Path dbFilePath;
    private long lastStored;
    private volatile WriteBatch writeBatch = new WriteBatch(0, 0, 0, 0);

    public LocalTelemetryStore(ObjectMapper json,
            @Value("${platform.local-telemetry.directory:platform-data/telemetry}") String directory)
            throws SQLException, IOException {
        this.json = json;
        Path path = Files.createDirectories(Path.of(directory).toAbsolutePath()).resolve("local");
        this.dbFilePath = Path.of(path.toString() + ".mv.db");
        // Inline VARCHAR + short MVStore retention prevents H2 CLOB/LOB multi-GB file bloat and lock stalls.
        pool = JdbcConnectionPool.create("jdbc:h2:file:" + path + ";RETENTION_TIME=4000", "sa", "");
        pool.setMaxConnections(24);
        pool.setLoginTimeout(10);
        try (var conn = pool.getConnection(); var statement = conn.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS telemetry_sample (
                        satellite VARCHAR(24) NOT NULL,
                        sample_ms BIGINT NOT NULL,
                        packets VARCHAR(16384) NOT NULL,
                        PRIMARY KEY (satellite, sample_ms)
                    )
                    """);
            statement.execute("CREATE INDEX IF NOT EXISTS ix_telemetry_sample_time ON telemetry_sample(sample_ms)");
            statement.execute("DROP TABLE IF EXISTS telemetry_bench");
            try (var rows = statement.executeQuery("SELECT MAX(sample_ms) FROM telemetry_sample")) {
                rows.next();
                lastStored = rows.getLong(1);
            }
        } catch (SQLException e) {
            pool.dispose();
            throw e;
        }
    }

    public record Satellite(String id, String satelliteCode, String satelliteName, String bucket,
                            boolean local, List<Map<String, String>> apids) {}
    public record WriteBatch(long samples, int batchSamples, double durationMs, long lastSampleMs) {}
    public record Snapshot(long cursor, List<JsonNode> packets, WriteBatch database, double queryMs, int sampleCount) {}
    public record DbStats(long totalRows, long fileBytes, int retentionHours, String engine, WriteBatch lastBatch) {}
    public record BenchmarkResult(int writeSamples, int batchSize, double writeMs, double writeRatePerSec,
                                  double payloadMB, double throughputMBps, int readSamples, double readMs,
                                  double readRatePerSec, double avgRowBytes, String engine) {}
    record Sample(String satellite, long time, String packets) {}

    public DbStats stats() throws SQLException {
        long totalRows = 0;
        try (var conn = pool.getConnection(); var stmt = conn.createStatement();
             var rs = stmt.executeQuery("SELECT COUNT(*) FROM telemetry_sample")) {
            if (rs.next()) totalRows = rs.getLong(1);
        }
        long fileBytes = Files.exists(dbFilePath) ? dbFilePath.toFile().length() : 0L;
        return new DbStats(totalRows, fileBytes, (int) RETENTION_HOURS, "H2 Embedded Time-Series (JDBC Batch)", writeBatch);
    }

    public synchronized BenchmarkResult runBenchmark(int samples, int batchSize) throws SQLException, IOException {
        int clampedSamples = Math.max(500, Math.min(50_000, samples));
        int clampedBatch = Math.max(100, Math.min(2_000, batchSize));
        String templatePayload = json.writeValueAsString(packets(0, System.currentTimeMillis()));
        int rowBytes = templatePayload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        long totalBytes = (long) rowBytes * clampedSamples;
        long baseTime = 1_700_000_000_000L;

        Path tempDir = Files.createTempDirectory("sat-telemetry-bench-");
        Path benchDbPath = tempDir.resolve("bench");
        String url = "jdbc:h2:file:" + benchDbPath.toAbsolutePath();
        try {
            double writeMs;
            double readMs;
            int readSamples = 0;
            try (var conn = java.sql.DriverManager.getConnection(url, "sa", "")) {
                try (var ddl = conn.createStatement()) {
                    ddl.execute("""
                            CREATE TABLE telemetry_sample (
                                satellite VARCHAR(24) NOT NULL,
                                sample_ms BIGINT NOT NULL,
                                packets CLOB NOT NULL,
                                PRIMARY KEY (satellite, sample_ms)
                            )
                            """);
                    ddl.execute("CREATE INDEX ix_telemetry_sample_time ON telemetry_sample(sample_ms)");
                }
                conn.setAutoCommit(false);
                long t0 = System.nanoTime();
                try (var ps = conn.prepareStatement("INSERT INTO telemetry_sample(satellite, sample_ms, packets) VALUES (?, ?, ?)")) {
                    int inBatch = 0;
                    for (int i = 0; i < clampedSamples; i++) {
                        ps.setString(1, satelliteId(i % CATALOG_SIZE));
                        ps.setLong(2, baseTime + (i / CATALOG_SIZE) * 1000L);
                        ps.setString(3, templatePayload);
                        ps.addBatch();
                        inBatch++;
                        if (inBatch >= clampedBatch) {
                            ps.executeBatch();
                            conn.commit();
                            inBatch = 0;
                        }
                    }
                    if (inBatch > 0) {
                        ps.executeBatch();
                        conn.commit();
                    }
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                } finally {
                    conn.setAutoCommit(true);
                }
                writeMs = (System.nanoTime() - t0) / 1_000_000.0;

                long r0 = System.nanoTime();
                try (var ps = conn.prepareStatement("""
                        SELECT sample_ms, packets FROM telemetry_sample
                        WHERE satellite = ? ORDER BY sample_ms DESC LIMIT 240
                        """)) {
                    ps.setString(1, satelliteId(0));
                    try (var rs = ps.executeQuery()) {
                        while (rs.next()) {
                            json.readTree(rs.getCharacterStream(2));
                            readSamples++;
                        }
                    }
                }
                readMs = (System.nanoTime() - r0) / 1_000_000.0;
            }

            double writeRate = clampedSamples * 1000.0 / Math.max(writeMs, 0.1);
            double payloadMB = totalBytes / (1024.0 * 1024.0);
            double throughputMBps = payloadMB * 1000.0 / Math.max(writeMs, 0.1);
            double readRate = readSamples * 1000.0 / Math.max(readMs, 0.1);
            return new BenchmarkResult(clampedSamples, clampedBatch, writeMs, writeRate, payloadMB, throughputMBps,
                    readSamples, readMs, readRate, rowBytes, "H2 Temp File Time-Series (JDBC Batch)");
        } finally {
            deleteRecursivelyQuietly(tempDir);
        }
    }

    private static void deleteRecursivelyQuietly(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // Best-effort temp cleanup
        }
    }

    public static List<Satellite> satellites() {
        var satellites = new ArrayList<Satellite>();
        for (int index = 0; index < CATALOG_SIZE; index++) {
            String id = satelliteId(index);
            satellites.add(new Satellite(id, id, "本地仿真星 " + (index + 1), id, true, GROUPS));
        }
        return satellites;
    }

    private static String satelliteId(int index) {
        return "LOCAL-0" + (index + 1);
    }

    public static boolean validSatellite(String id) {
        return id != null && id.matches("LOCAL-0[1-4]");
    }

    @Scheduled(initialDelay = 500, fixedDelay = 1000)
    public void recordLocalOrbit() throws IOException, SQLException {
        long now = System.currentTimeMillis() / 1000 * 1000;
        if (now <= lastStored) return;
        long start = lastStored == 0 ? now - 59_000 : now;
        var samples = new ArrayList<Sample>();
        for (long time = start; time <= now; time += 1000) {
            for (int index = 0; index < CATALOG_SIZE; index++) {
                samples.add(new Sample(satelliteId(index), time, json.writeValueAsString(packets(index, time))));
            }
        }
        writeBatch(samples);
        lastStored = now;
    }

    void writeBatch(List<Sample> samples) throws SQLException {
        if (samples.isEmpty()) return;
        long start = System.nanoTime();
        try (var conn = pool.getConnection();
             var statement = conn.prepareStatement("INSERT INTO telemetry_sample(satellite, sample_ms, packets) VALUES (?, ?, ?)")) {
            conn.setAutoCommit(false);
            try {
                for (Sample sample : samples) {
                    statement.setString(1, sample.satellite());
                    statement.setLong(2, sample.time());
                    statement.setString(3, sample.packets());
                    statement.addBatch();
                }
                statement.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
        Sample last = samples.get(samples.size() - 1);
        writeBatch = new WriteBatch(writeBatch.samples() + samples.size(), samples.size(),
                (System.nanoTime() - start) / 1_000_000.0, last.time());
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 120_000)
    public void removeExpiredRecords() throws SQLException {
        long cutoff = System.currentTimeMillis() - RETENTION_MS;
        try (var conn = pool.getConnection();
             var statement = conn.prepareStatement("DELETE FROM telemetry_sample WHERE sample_ms < ? LIMIT 2000")) {
            for (int i = 0; i < 10; i++) {
                statement.setLong(1, cutoff);
                if (statement.executeUpdate() < 2000) break;
            }
        }
    }

    public Map<String, Snapshot> readAll(List<String> satelliteIds, long after, long through, int limit)
            throws SQLException, IOException {
        var result = new LinkedHashMap<String, Snapshot>();
        try (var conn = pool.getConnection()) {
            for (String sat : satelliteIds) {
                result.put(sat, readWithConnection(conn, sat, after, through, limit));
            }
        }
        return result;
    }

    public Snapshot read(String satellite, long after, long through, int limit) throws SQLException, IOException {
        try (var conn = pool.getConnection()) {
            return readWithConnection(conn, satellite, after, through, limit);
        }
    }

    private Snapshot readWithConnection(java.sql.Connection conn, String satellite, long after, long through, int limit)
            throws SQLException, IOException {
        long started = System.nanoTime();
        String sql = """
                SELECT sample_ms, packets FROM telemetry_sample
                WHERE satellite = ? AND sample_ms > ? AND sample_ms <= ?
                ORDER BY sample_ms DESC LIMIT ?
                """;
        var samples = new ArrayList<JsonNode>();
        long cursor = after;
        try (var statement = conn.prepareStatement(sql)) {
            statement.setString(1, satellite);
            statement.setLong(2, after);
            statement.setLong(3, through);
            statement.setInt(4, limit);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    cursor = Math.max(cursor, rows.getLong(1));
                    samples.add(json.readTree(rows.getString(2)));
                }
            }
        }
        var packets = new ArrayList<JsonNode>();
        for (int index = samples.size() - 1; index >= 0; index--) {
            samples.get(index).forEach(packets::add);
        }
        return new Snapshot(cursor, packets, writeBatch, (System.nanoTime() - started) / 1_000_000.0, samples.size());
    }

    private static List<Map<String, Object>> packets(int index, long time) {
        double seconds = time / 1000.0;
        double phase = seconds * ANGULAR_RATE + index * 0.035;
        double radial = ORBIT_RADIUS + index * 2800;
        var equipment = new LinkedHashMap<String, Object>();
        param(equipment, "TMEZD01002", "母线电压", "V", 28.0 + 0.7 * Math.sin(seconds / 17));
        param(equipment, "TMEZD01003", "母线电流", "A", 13.5 + Math.sin(seconds / 12));
        param(equipment, "TMEZD01004", "电池电量", "%", 74 + 5 * Math.sin(seconds / 1000));
        param(equipment, "TMEZD01005", "处理器负载", "%", 36 + 8 * Math.cos(seconds / 14));
        param(equipment, "TMEZD01140", "数据吞吐量", "kb/s", 384 + 63 * Math.sin(seconds / 15 + index));
        param(equipment, "TMEZD01247", "链路利用率", "", 0.56 + 0.19 * Math.sin(seconds / 13));
        param(equipment, "TMEZD01093", "存储利用率", "", 0.42 + 0.17 * Math.cos(seconds / 16));
        param(equipment, "TMEZD01102", "相机增益", "%", 48 + 7 * Math.sin(seconds / 21));
        param(equipment, "TMEZD01103", "相机曝光", "%", 65 + 9 * Math.cos(seconds / 23));
        param(equipment, "TMEZD01077", "推进剂余量", "%", 74 + 2 * Math.cos(seconds / 64));

        var orbit = new LinkedHashMap<String, Object>();
        param(orbit, "TMEGNC1003", "J2000 位置 X", "m", radial * Math.cos(phase));
        param(orbit, "TMEGNC1004", "J2000 位置 Y", "m", radial * Math.sin(phase) * Math.cos(INCLINATION));
        param(orbit, "TMEGNC1005", "J2000 位置 Z", "m", radial * Math.sin(phase) * Math.sin(INCLINATION));
        param(orbit, "TMEGNC1006", "J2000 速度 X", "m/s", -radial * ANGULAR_RATE * Math.sin(phase));
        param(orbit, "TMEGNC1007", "J2000 速度 Y", "m/s", radial * ANGULAR_RATE * Math.cos(phase) * Math.cos(INCLINATION));
        param(orbit, "TMEGNC1008", "J2000 速度 Z", "m/s", radial * ANGULAR_RATE * Math.cos(phase) * Math.sin(INCLINATION));
        param(orbit, "ORBIT_ALTITUDE", "轨道高度", "km", (radial - 6_378_137) / 1000);
        param(orbit, "TMEGNC1076", "压力 1", "MPa", 2.8 + 0.11 * Math.cos(phase));
        param(orbit, "TMEGNC1077", "压力 2", "MPa", 2.7 + 0.1 * Math.sin(phase));
        param(orbit, "TMEGNC1078", "压力 3", "MPa", 2.6 + 0.09 * Math.cos(phase));

        var attitude = new LinkedHashMap<String, Object>();
        param(attitude, "TMEGNC2049", "姿态四元数 W", "", Math.cos(phase / 2));
        param(attitude, "TMEGNC2050", "姿态四元数 X", "", 0);
        param(attitude, "TMEGNC2051", "姿态四元数 Y", "", 0);
        param(attitude, "TMEGNC2052", "姿态四元数 Z", "", Math.sin(phase / 2));
        param(attitude, "TMEGNC2053", "滚转角速度", "°/s", 0);
        param(attitude, "TMEGNC2054", "俯仰角速度", "°/s", 0);
        param(attitude, "TMEGNC2055", "偏航角速度", "°/s", Math.toDegrees(ANGULAR_RATE));
        param(attitude, "ATT_ROLL", "滚转角", "°", 1.1 * Math.sin(seconds / 14 + index));
        param(attitude, "ATT_PITCH", "俯仰角", "°", 0.65 * Math.cos(seconds / 27 + index));
        param(attitude, "ATT_YAW", "偏航角", "°", Math.toDegrees(Math.IEEEremainder(phase, 2 * Math.PI)));

        var thermal = new LinkedHashMap<String, Object>();
        param(thermal, "TMEZD01088", "综合电子温度", "°C", 27 + 5 * Math.sin(seconds / 15 + index));
        param(thermal, "TMEZD01071", "蓄电池温度", "°C", 26 + 5 * Math.sin(seconds / 22 + index));
        param(thermal, "TMEZD01085", "载荷温度", "°C", 33 + 12 * Math.cos(seconds / 25 + index));
        param(thermal, "TMEZD01076", "推进剂温度", "°C", 21 + 1.2 * Math.sin(seconds / 25 + index));

        var power = new LinkedHashMap<String, Object>();
        param(power, "POWER_BATTERY_SOC", "蓄电池荷电状态", "%", 83.5 + 2.8 * Math.sin(seconds / 70 + index));
        param(power, "POWER_BUS_CURRENT", "母线电流", "A", 2.4 + 0.35 * Math.sin(seconds / 14 + index));
        param(power, "POWER_SOLAR_OUTPUT", "太阳电池阵输出功率", "W", 87 + 12 * Math.cos(seconds / 37 + index));

        var link = new LinkedHashMap<String, Object>();
        param(link, "LINK_RSSI", "接收信号强度", "dBm", -66 + 3.6 * Math.sin(seconds / 14 + index));
        param(link, "LINK_DELAY", "链路时延", "ms", 18 + 2.4 * Math.cos(seconds / 19 + index));

        return List.of(packet(index, time, "01B0", equipment), packet(index, time, "01B1", orbit),
                packet(index, time, "01B2", attitude), packet(index, time, "01B3", thermal),
                packet(index, time, "01B4", power), packet(index, time, "01A7", link));
    }

    private static Map<String, Object> packet(int index, long time, String apid, Map<String, Object> params) {
        return Map.of("Satellite", satelliteId(index), "_TIME", Instant.ofEpochMilli(time).toString(),
                "_APID", apid, "_PARAMS", params);
    }

    private static void param(Map<String, Object> params, String code, String name, String unit, double value) {
        params.put(code, Map.of("paramCode", code, "paramName", name, "unit", unit, "value", value));
    }

    @PreDestroy
    public void close() {
        pool.dispose();
    }
}

