package org.example.satellite.dto;

import lombok.Data;

@Data
public class TelecommandSendLogQueryRequest {
    private Long commandId;
    private String cmdCode;
    private String keyword;
    private String operatorName;
    private String operatorRole;
    private String sendStatus;
    private String beginTime;
    private String endTime;

    private Integer pageNo = 1;
    private Integer pageSize = 100;
}
