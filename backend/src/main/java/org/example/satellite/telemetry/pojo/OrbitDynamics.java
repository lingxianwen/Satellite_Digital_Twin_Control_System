package org.example.satellite.telemetry.pojo;


import com.influxdb.annotations.Column;
import com.influxdb.annotations.Measurement;
import lombok.Data;
import java.time.Instant;

/**
 * 对应文档：姿轨动力学模型数据
 * 用途：Cesium 实时位置更新 + 历史轨迹回放
 */
@Data
@Measurement(name = "orbit_dynamics") // 1. 定义表名为 orbit_dynamics
public class OrbitDynamics {

    // --- 标签 (Tag) ---
    // 类似于 SQL 中的主键/索引，用来快速找数据
    @Column(tag = true)
    private String satId;  // 卫星ID (如: SAT_001)

    @Column(tag = true)
    private String scenarioId; // 场景ID

    // --- 数值 (Fields) ---
    // Cesium 需要的 ECEF 坐标 (地心地固坐标系)
    @Column
    private Double posX;

    @Column
    private Double posY;

    @Column
    private Double posZ;

    // 速度信息 (用于计算预估轨道)
    @Column
    private Double velX;

    @Column
    private Double velY;

    @Column
    private Double velZ;

    // 姿态四元数 (Cesium 用它来控制卫星模型的旋转角度)
    @Column
    private Double q1;
    @Column
    private Double q2;
    @Column
    private Double q3;
    @Column
    private Double q4;

    // --- 时间戳 (Time) ---
    // 必须有！Instant 是 Java 8 专门处理高精度时间的类
    @Column(timestamp = true)
    private Instant time;
}
