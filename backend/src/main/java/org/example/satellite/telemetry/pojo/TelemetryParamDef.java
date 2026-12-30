package org.example.satellite.telemetry.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 遥测参数定义实体类
 * 对应数据库表: telemetry_param_def
 */
@Data
@TableName("telemetry_param_def")
public class TelemetryParamDef {

    /** 主键 ID (自增) */
    // 对应数据库列: def_id
    @TableId(value = "def_id", type = IdType.AUTO)
    private Long defId;

    // ==========================================
    // 1. 核心寻址信息
    // ==========================================

    /**
     * APID (应用进程标识符)
     * 对应数据库列: apid
     */
    @TableField("apid")
    private String apid;

    /** * 卫星型号
     * 对应数据库列: sat_model
     */
    @TableField("sat_model")
    private String satModel;

    /** * 分系统名称
     * 对应数据库列: subsystem
     */
    @TableField("subsystem")
    private String subsystem;

    /** * 源包名称
     * 对应数据库列: source_packet_name
     */
    @TableField("source_packet_name")
    private String sourcePacketName;

    // ==========================================
    // 2. 参数标识信息
    // ==========================================

    /** * 参数代号
     * 对应数据库列: param_code
     */
    @TableField("param_code")
    private String paramCode;

    /** * 参数中文名
     * 对应数据库列: param_name
     */
    @TableField("param_name")
    private String paramName;

    // ==========================================
    // 3. 定位信息
    // ==========================================

    /**
     * 字节偏移量
     * 对应数据库列: byte_offset
     */
    @TableField("byte_offset")
    private Integer byteOffset;

    /** * 位偏移量
     * 对应数据库列: bit_offset
     */
    @TableField("bit_offset")
    private Integer bitOffset;

    /** * 数据字节长度
     * 对应数据库列: data_len
     */
    @TableField("data_len")
    private Integer dataLen;

    // ==========================================
    // 4. 解析与计算规则
    // ==========================================

    /** * 数据类型
     * 对应数据库列: data_type
     */
    @TableField("data_type")
    private String dataType;

    /**
     * 系数 (k)
     * 对应数据库列: coefficient
     */
    @TableField("coefficient")
    private Double coefficient;

    /**
     * 截距 (b)
     * 对应数据库列: intercept
     */
    @TableField("intercept")
    private Double intercept;

    /** * 单位
     * 对应数据库列: unit
     */
    @TableField("unit")
    private String unit;

    /** * 原始公式
     * 对应数据库列: raw_formula
     */
    @TableField("raw_formula")
    private String rawFormula;
}