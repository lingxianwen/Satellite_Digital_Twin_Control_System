package org.example.satellite.dto;

import lombok.Data;

import java.util.List;

@Data
public class TelemetryExcelExportRequest {
    private String startTime;
    private String endTime;
    private List<String> buckets;
    private List<TelemetryExportItem> items;

    @Data
    public static class TelemetryExportItem {
        private String apid;
        private String paramCode;
        private String paramName;
        private String unit;
    }
}
