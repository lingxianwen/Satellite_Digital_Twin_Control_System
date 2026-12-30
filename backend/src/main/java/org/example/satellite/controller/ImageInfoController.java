package org.example.satellite.controller;

import lombok.RequiredArgsConstructor;
import org.example.satellite.dto.ImageInfoRequest;
import org.example.satellite.dto.ImageFrameSequenceResponse;
import org.example.satellite.entity.SatelliteImageInfo;
import org.example.satellite.service.ImageInfoService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;

/**
 * 卫星图像路径信息接口。
 */
@RestController
@RequestMapping("/api/image-info")
@RequiredArgsConstructor
@CrossOrigin
public class ImageInfoController {

    private static final List<DateTimeFormatter> QUERY_TIME_FORMATTERS = Arrays.asList(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    );

    private final ImageInfoService imageInfoService;

    /**
     * 接收一条 image_info JSON 消息并写入 MySQL。
     */
    @PostMapping
    public Map<String, Object> save(@RequestBody ImageInfoRequest request) {
        SatelliteImageInfo saved = imageInfoService.save(request);
        return Map.of(
                "success", true,
                "id", saved.getId(),
                "satelliteCode", saved.getSatelliteCode(),
                "message", "图像信息保存成功"
        );
    }

    /**
     * 查询最近的图像信息，可按卫星编码过滤。
     */
    @GetMapping
    public List<SatelliteImageInfo> list(
            @RequestParam(required = false) String satelliteCode,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return imageInfoService.listRecent(satelliteCode, limit);
    }

    /**
     * 实时模式：获取指定卫星最新一秒的 PNG 帧序列。
     */
    @GetMapping("/realtime")
    public ResponseEntity<ImageFrameSequenceResponse> realtime(
            @RequestParam String satelliteCode,
            @RequestParam(defaultValue = "30") int fps
    ) {
        ImageFrameSequenceResponse response =
                imageInfoService.getLatestFrames(satelliteCode, fps);
        return response == null
                ? ResponseEntity.noContent().build()
                : ResponseEntity.ok(response);
    }

    /**
     * 历史模式：按图像采集时间范围查询 PNG 帧序列。
     */
    @GetMapping("/history")
    public List<ImageFrameSequenceResponse> history(
            @RequestParam String satelliteCode,
            @RequestParam String startTime,
            @RequestParam String endTime,
            @RequestParam(defaultValue = "30") int fps
    ) {
        return imageInfoService.getHistoryFrames(
                satelliteCode,
                parseQueryTime(startTime),
                parseQueryTime(endTime),
                fps
        );
    }

    /**
     * 输出指定数据库记录中的某一帧 PNG 文件。
     */
    @GetMapping(value = "/{recordId}/frames/{frameNumber}.png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<Resource> pngFrame(
            @PathVariable Long recordId,
            @PathVariable int frameNumber
    ) {
        Resource resource = imageInfoService.loadPngFrame(recordId, frameNumber);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(resource);
    }

    /**
     * 解析历史查询使用的毫秒时间字符串。
     */
    private LocalDateTime parseQueryTime(String value) {
        for (DateTimeFormatter formatter : QUERY_TIME_FORMATTERS) {
            try {
                return LocalDateTime.parse(value.trim(), formatter);
            } catch (DateTimeParseException ignored) {
                // 尝试下一种时间格式。
            }
        }
        throw new IllegalArgumentException(
                "时间格式错误，推荐使用 yyyy-MM-dd HH:mm:ss.SSS"
        );
    }

    /**
     * 将参数校验错误转换为 HTTP 400。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(
            IllegalArgumentException exception
    ) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "success", false,
                "message", exception.getMessage()
        ));
    }
}
