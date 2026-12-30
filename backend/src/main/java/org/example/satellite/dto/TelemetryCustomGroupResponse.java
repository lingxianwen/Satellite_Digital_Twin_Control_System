package org.example.satellite.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

@Data
public class TelemetryCustomGroupResponse {
    private Long id;
    private String groupName;
    private String satelliteCode;
    private String remark;
    private String createdBy;
    private String view;
    private Integer enabled;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private List<CustomTelemetryItem> items = Collections.emptyList();

    @Data
    public static class CustomTelemetryItem {
        private String apid;
        private String paramCode;
        private String paramName;
        private String sourcePacketName;
        private String unit;
    }
}
