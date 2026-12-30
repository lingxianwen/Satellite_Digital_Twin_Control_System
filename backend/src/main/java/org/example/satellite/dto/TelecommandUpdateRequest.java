package org.example.satellite.dto;



import lombok.Data;

@Data
public class TelecommandUpdateRequest {
    private Long id;

    private String sourceSheet;
    private String serialNo;

    private String senderSubsystem;
    private String senderDevice;
    private String targetSubsystem;
    private String targetDevice;
    private String satelliteName;

    private String cmdCode;
    private String kCode;
    private String cmdName;

    private String cmdType;
    private String cmdAttr;
    private String channelNo;

    private String purpose;
    private String sendCondition;
    private String executeCondition;

    private String packetSeqFlag;
    private String packetNameOrCount;
    private String packetApid;

    private String payloadHex;
    private String remark;

    private Integer paramRequired;
    private String paramSchema;
    private Integer paramStartByte;

    private String riskLevel;
    private Integer enabled;
}
