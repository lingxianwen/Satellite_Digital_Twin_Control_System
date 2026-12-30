package org.example.satellite.entity;



import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 指令执行日志表 (记录)
 * 对应数据库表: cmd_execution_log
 */
@Data
@TableName("cmd_execution_log")
public class CmdExecutionLog {

    /** 日志ID (主键, 自增流水号) */
    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    /** 目标卫星ID */
    private String satId;

    /** 发送的指令代码 */
    private String cmdCode;

    /** 实际下发的参数值 (如: "speed=50") */
    private String paramsVal;

    /** 发送时间 */
    private LocalDateTime sendTime;

    /** 操作人ID */
    private Long operatorId;

    /** * 执行状态
     * PENDING(待发送), SENT(已发送), SUCCESS(成功), FAIL(失败)
     */
    private String status;

    /** 卫星反馈的详细信息 (可选) */
    private String resultMessage;
}