package org.example.satellite.dto;

import lombok.Data;

import java.util.List;

@Data
public class TelemetryCustomGroupRequest {
    private Long id;
    private String groupName;
    private String satelliteCode;
    private String remark;
    private String createdBy;
    private String view;
    private List<CustomTelemetryItem> items;

    @Data
    public static class CustomTelemetryItem {
        private String apid;
        private String paramCode;
    }
}
