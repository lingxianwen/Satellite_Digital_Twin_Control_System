package org.example.satellite.dto;


import lombok.Data;

import java.util.Map;

@Data
public class TelecommandSendRequest {
    private Long commandId;

    /**
     * 目标卫星名称。
     * 例如：xw01、xw02、xw03；后端会根据该字段解析 RabbitMQ routing key。
     */
    private String satelliteName;

    private String operatorName;
    private String operatorRole;

    /**
     * 参数化指令输入值。
     * 示例：
     * {
     *   "value": 35
     * }
     */
    private Map<String, Object> params;
}
