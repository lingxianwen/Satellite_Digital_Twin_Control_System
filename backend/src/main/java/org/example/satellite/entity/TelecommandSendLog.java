package org.example.satellite.entity;



import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tc_command_send_log")
public class TelecommandSendLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long commandId;

    private String cmdCode;
    private String cmdName;

    private String operatorName;
    private String operatorRole;

    @TableField(exist = false)
    private String sourceName;

    @TableField(exist = false)
    private String destinationName;

    private String requestParams;
    private String payloadHex;
    private String finalHex;

    private String sendStatus;
    private String ackMessage;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
