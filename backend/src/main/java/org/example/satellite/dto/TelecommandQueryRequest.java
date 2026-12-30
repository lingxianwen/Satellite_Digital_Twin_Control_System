package org.example.satellite.dto;



import lombok.Data;

@Data
public class TelecommandQueryRequest {
    private String keyword;
    private String cmdType;
    private String sourceSheet;
    private String targetDevice;
    private String packetApid;
    private String satelliteName;

    private Integer pageNo = 1;
    private Integer pageSize = 500;
}
