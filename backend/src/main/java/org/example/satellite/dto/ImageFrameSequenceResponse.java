package org.example.satellite.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 一秒图像序列及其可访问 PNG 帧地址。
 */
@Data
public class ImageFrameSequenceResponse {

    private Long recordId;

    private String satelliteCode;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime captureTime;

    private int requestedFps;

    private List<ImageFrameItem> frames = new ArrayList<>();

    private String message;

    /**
     * 单帧序号和后端文件流地址。
     */
    @Data
    public static class ImageFrameItem {
        private int frameNumber;
        private String url;
    }
}
