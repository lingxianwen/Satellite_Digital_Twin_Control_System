package org.example.satellite.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;
import org.example.satellite.config.FlexibleLocalDateTimeDeserializer;

import java.time.LocalDateTime;

/**
 * 图像路径信息接收对象。
 */
@Data
public class ImageInfoRequest {

    private String type;

    @JsonDeserialize(using = FlexibleLocalDateTimeDeserializer.class)
    private LocalDateTime time;

    @JsonProperty("satelliteid")
    @JsonAlias({"satelliteId", "satelliteCode"})
    private String satelliteId;

    private ImagePathData data;

    /**
     * PNG、EXR 和 PLY 文件路径。
     */
    @Data
    public static class ImagePathData {
        private String png;
        private String exr;
        private String ply;
    }
}
