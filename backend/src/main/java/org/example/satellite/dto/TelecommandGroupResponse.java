package org.example.satellite.dto;

import lombok.Data;
import org.example.satellite.entity.TelecommandConfig;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Data
public class TelecommandGroupResponse {
    private Long id;
    private String groupName;
    private String satelliteName;
    private BigDecimal intervalSeconds;
    private String remark;
    private String createdBy;
    private Integer enabled;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private List<GroupCommandItem> items = Collections.emptyList();

    @Data
    public static class GroupCommandItem {
        private Long commandId;
        private Map<String, Object> params;
        private String sendAt;
        private TelecommandConfig command;
    }
}
