package org.example.satellite.telemetry.server;


import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.InfluxDBClientFactory;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.client.write.Point;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;

import jakarta.annotation.PostConstruct;
import org.example.satellite.telemetry.pojo.OrbitDynamics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;


import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class InfluxDBService {

    // 从 application.yml 读取配置
    @Value("${influx.url}")
    private String url;       // 例如: http://localhost:8086
    @Value("${influx.token}")
    private String token;     // 你的认证Token
    @Value("${influx.org}")
    private String org;       // 组织名称
    @Value("${influx.bucket}")
    private String bucket;    // 桶名称 (相当于数据库名)

    private InfluxDBClient client;

    // 1. 初始化连接
    @PostConstruct
    public void init() {
        this.client = InfluxDBClientFactory.create(url, token.toCharArray(), org, bucket);
    }

    // ==========================================
    //  写入操作 (Write)
    // ==========================================

    /**
     * 通用写入方法：只需把实体类对象传进来，自动保存
     */
    public <T> void writeData(T entity) {
        WriteApiBlocking writeApi = client.getWriteApiBlocking();
        // WritePrecision.MS 表示毫秒级精度
        writeApi.writeMeasurement(WritePrecision.MS, entity);
    }

    // ==========================================
    //  查询操作 (Read) - 给 Cesium 用的
    // ==========================================

    /**
     * 场景A：获取某颗卫星最新的位置 (用于实时刷新)
     * 对应 Cesium 的 monitor/all 接口
     */
    public OrbitDynamics getLatestPosition(String satId) {
        // Flux 查询语句：就像在写拼装积木
        String query = String.format(
                "from(bucket: \"%s\") " +           // 1. 选数据库
                        "|> range(start: -1h) " +           // 2. 只要过去1小时的数据(避免查太久)
                        "|> filter(fn: (r) => r[\"_measurement\"] == \"orbit_dynamics\") " + // 3. 选表
                        "|> filter(fn: (r) => r[\"satId\"] == \"%s\") " + // 4. 选卫星
                        "|> last()",                        // 5. 只要最后一条
                bucket, satId
        );

        // 执行查询并转回 Java 对象
        List<OrbitDynamics> results = client.getQueryApi()
                .query(query, OrbitDynamics.class);

        return results.isEmpty() ? null : results.get(0);
    }

    /**
     * 场景B：获取过去 N 分钟的轨迹 (用于画尾迹线)
     */
    public List<OrbitDynamics> getHistoryTrajectory(String satId, int minutes) {
        String query = String.format(
                "from(bucket: \"%s\") " +
                        "|> range(start: -%dm) " +          // 动态设置时间范围
                        "|> filter(fn: (r) => r[\"_measurement\"] == \"orbit_dynamics\") " +
                        "|> filter(fn: (r) => r[\"satId\"] == \"%s\")",
                bucket, minutes, satId
        );

        return client.getQueryApi().query(query, OrbitDynamics.class);
    }

    /**
     * 通用写入方法 (支持动态字段)
     * @param measurement 表名 (如 "parsed_telemetry")
     * @param tags 标签 (如 apid, subsystem)
     * @param fields 数值 (如 vol=28.5, curr=1.0)
     */
    public void writeTelemetry(String measurement, Map<String, String> tags, Map<String, Object> fields) {
        if (fields.isEmpty()) return;

        // 构建 Point
        Point point = Point.measurement(measurement)
                .addTags(tags)  // 批量添加 Tag
                .addFields(fields) // 批量添加 Field (InfluxDB Client 支持 Map<String, Object>)
                .time(Instant.now(), WritePrecision.MS); // 打上当前时间戳

        // 写入
        WriteApiBlocking writeApi = client.getWriteApiBlocking();
        writeApi.writePoint(point);
    }
}