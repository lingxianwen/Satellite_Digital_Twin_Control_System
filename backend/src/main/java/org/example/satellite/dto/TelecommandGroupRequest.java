package org.example.satellite.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
public class TelecommandGroupRequest {
    private Long id;
    private String groupName;
    private String satelliteName;
    private BigDecimal intervalSeconds;
    private String remark;
    private String createdBy;
    private List<GroupCommandItem> items;

    @Data
    public static class GroupCommandItem {
        private Long commandId;
        private Map<String, Object> params;
        private String sendAt;
    }
}
