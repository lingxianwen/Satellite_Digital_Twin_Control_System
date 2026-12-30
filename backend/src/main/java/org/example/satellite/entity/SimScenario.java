package org.example.satellite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 仿真场景表
 * 对应数据库表: sim_scenario
 */
@Data
@TableName("sim_scenario")
public class SimScenario {

    /** 场景ID (主键) */
    @TableId(value = "scenario_id", type = IdType.AUTO)
    private Long scenarioId;

    /** 场景名称 (如: 2026首次编队演练) */
    private String scenarioName;

    /** 场景描述 */
    private String description;

    /** * 场景状态
     * 0: 未开始, 1: 运行中, 2: 已结束
     */
    private Integer status;

    /** 计划开始时间 */
    private LocalDateTime startTime;
}