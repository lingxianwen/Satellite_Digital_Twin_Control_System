package org.example.satellite.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
public class RabbitTelecommandMessage {

//    private Long commandId;
//
//    private String cmdCode;
//    private String cmdName;
//
//    private String satelliteName;
//    private String routingKey;
//
//    private String operatorName;
//    private String operatorRole;

    /**
     * 最终外层封装后的完整指令。
     */
    private String finalHex;

//    /**
//     * 页面填写的参数。
//     */
//    private Map<String, Object> params;
//
//    /**
//     * 发送时间。
//     */
//    private LocalDateTime sendTime;
}
