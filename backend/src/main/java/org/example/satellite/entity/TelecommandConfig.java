package org.example.satellite.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tc_command_config")
public class TelecommandConfig {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String sourceSheet;
    private String serialNo;

    private String senderSubsystem;
    private String senderDevice;
    private String targetSubsystem;
    private String targetDevice;

    private String cmdCode;
    private String kCode;
    private String cmdName;

    private String cmdType;
    private String cmdAttr;
    private String channelNo;

    private String purpose;
    private String sendCondition;
    private String executeCondition;

    private String packetSeqFlag;
    private String packetNameOrCount;
    private String packetApid;

    private String payloadHex;
    private String remark;

    private Integer paramRequired;
    private String paramSchema;
    private Integer paramStartByte;

    private String riskLevel;
    private Integer enabled;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}