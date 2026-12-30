package org.example.satellite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 卫星图像产品路径记录。
 */
@Data
@TableName("satellite_image_info")
public class SatelliteImageInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String messageType;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime captureTime;

    private String satelliteCode;

    private String pngPath;

    private String exrPath;

    private String plyPath;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime receivedTime;
}
