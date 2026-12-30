package org.example.satellite.telemetry.pojo;


import com.influxdb.annotations.Column;
import com.influxdb.annotations.Measurement;
import lombok.Data;
import java.time.Instant;

/**
 * 对应文档：卫星处理器信息、温度、电压等
 */
@Data
@Measurement(name = "device_telemetry")
public class DeviceTelemetry {

    // --- 标签 ---
    @Column(tag = true)
    private String satId;

    @Column(tag = true)
    private String component; // 部件名 (如: "Battery", "SolarPanel", "Camera")

    // --- 数值 ---
    @Column
    private Double voltage;     // 电压 (V)

    @Column
    private Double temperature; // 温度 (℃)

    @Column
    private Double cpuLoad;     // CPU负载 (%)

    @Column
    private Integer statusCode; // 状态码 (0=正常, 1=警告, 2=故障)

    // --- 时间戳 ---
    @Column(timestamp = true)
    private Instant time;
}