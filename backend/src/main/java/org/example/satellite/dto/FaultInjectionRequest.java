package org.example.satellite.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
public class FaultInjectionRequest {
    private String system;
    private Integer fileCode;
    private String fileName;
    private Integer caseCode;
    private String caseName;
    private Map<String, Object> parameters = new LinkedHashMap<>();
}
