package org.example.satellite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 卫星基础信息表
 * 对应数据库表: base_satellite
 */
@Data
@TableName("base_satellite")
public class BaseSatellite {

    /** * 卫星唯一标识 (主键)
     * IdType.INPUT 表示需要我们要手动输入 (比如 "SAT_001")，而不是自动生成
     */
    @TableId(value = "sat_id", type = IdType.INPUT)
    private String satId;

    /** 卫星中文名称 (如: 侦察星A) */
    private String satName;

    /** 所属场景ID (外键) */
    private Long scenarioId;

    /** 模型类型 (如: LowOrbit, HighOrbit) - 决定启动哪个Docker镜像 */
    private String modelType;

    // --- 以下字段专门为 Cesium 前端显示设计 ---

    /** TLE 轨道根数第一行 (用于Cesium快速预测轨道) */
    private String tleLine1;

    /** TLE 轨道根数第二行 */
    private String tleLine2;

    /** 对应的 Docker 容器ID (用于后端管理容器启停) */
    private String containerId;
}