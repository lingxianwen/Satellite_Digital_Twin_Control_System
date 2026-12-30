package org.example.satellite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.example.satellite.dto.ImageInfoRequest;
import org.example.satellite.dto.ImageFrameSequenceResponse;
import org.example.satellite.entity.SatelliteImageInfo;
import org.example.satellite.entity.satellite;
import org.example.satellite.mapper.SatelliteImageInfoMapper;
import org.example.satellite.mapper.satelliteMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.time.LocalDateTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 图像路径信息校验与入库服务。
 */
@Service
@RequiredArgsConstructor
public class ImageInfoService {

    private static final Pattern FRAME_FILE_PATTERN =
            Pattern.compile("^(.*?frame)(\\d+)(\\.png)$", Pattern.CASE_INSENSITIVE);

    private final SatelliteImageInfoMapper imageInfoMapper;
    private final satelliteMapper satelliteMapper;

    @Value("${image.storage.stored-root:/home/xw/SAVE/new}")
    private String storedRoot;

    @Value("${image.storage.local-root:/home/xw/SAVE/new}")
    private String localRoot;

    /**
     * 校验消息并保存图像路径信息。
     */
    @Transactional
    public SatelliteImageInfo save(ImageInfoRequest request) {
        validate(request);

        String satelliteCode = request.getSatelliteId().trim().toLowerCase(Locale.ROOT);
        Long satelliteCount = satelliteMapper.selectCount(
                new LambdaQueryWrapper<satellite>()
                        .eq(satellite::getSatelliteCode, satelliteCode)
        );
        if (satelliteCount == null || satelliteCount == 0) {
            throw new IllegalArgumentException("数据库中不存在卫星: " + satelliteCode);
        }

        SatelliteImageInfo entity = new SatelliteImageInfo();
        entity.setMessageType(request.getType().trim());
        entity.setCaptureTime(request.getTime());
        entity.setSatelliteCode(satelliteCode);
        entity.setPngPath(trimToNull(request.getData().getPng()));
        entity.setExrPath(trimToNull(request.getData().getExr()));
        entity.setPlyPath(trimToNull(request.getData().getPly()));
        entity.setReceivedTime(LocalDateTime.now());
        imageInfoMapper.insert(entity);
        return entity;
    }

    /**
     * 查询指定卫星最近的图像路径记录。
     */
    public List<SatelliteImageInfo> listRecent(String satelliteCode, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        LambdaQueryWrapper<SatelliteImageInfo> wrapper =
                new LambdaQueryWrapper<SatelliteImageInfo>()
                        .orderByDesc(SatelliteImageInfo::getCaptureTime)
                        .orderByDesc(SatelliteImageInfo::getId)
                        .last("limit " + safeLimit);

        if (StringUtils.hasText(satelliteCode)) {
            wrapper.eq(
                    SatelliteImageInfo::getSatelliteCode,
                    satelliteCode.trim().toLowerCase(Locale.ROOT)
            );
        }
        return imageInfoMapper.selectList(wrapper);
    }

    /**
     * 获取指定卫星最新一秒的 PNG 帧序列。
     */
    public ImageFrameSequenceResponse getLatestFrames(String satelliteCode, int fps) {
        requireSatelliteCode(satelliteCode);

        // 获取当前时间（精确到毫秒）
        // 方式一：使用应用服务器时间（适合单机或时间一致场景）
        Date now = new Date();                      // 毫秒精度
        // 或 LocalDateTime now = LocalDateTime.now();（如果字段是 LocalDateTime）

        // 方式二：若希望使用数据库时间（避免应用与数据库时间偏差），可写为：
        // 在 Mapper 中提供方法查询数据库当前时间，或使用 @Select("SELECT NOW(3)") 但需要转换。
        // 这里为简洁，采用方式一，若需数据库时间可自行替换。

        SatelliteImageInfo latest = imageInfoMapper.selectOne(
                new LambdaQueryWrapper<SatelliteImageInfo>()
                        .eq(SatelliteImageInfo::getSatelliteCode, normalizeSatelliteCode(satelliteCode))
                        .isNotNull(SatelliteImageInfo::getPngPath)
                        .le(SatelliteImageInfo::getCaptureTime, now)   // 只取 ≤ 当前时间的记录
                        .orderByDesc(SatelliteImageInfo::getCaptureTime)
                        .orderByDesc(SatelliteImageInfo::getId)        // 同一毫秒内按 ID 降序
                        .last("limit 1")
        );
        return latest == null ? null : buildFrameSequence(latest, fps);
    }

    /**
     * 按时间范围查询图像记录，并为每秒记录生成 PNG 帧序列。
     */
    public List<ImageFrameSequenceResponse> getHistoryFrames(
            String satelliteCode,
            LocalDateTime startTime,
            LocalDateTime endTime,
            int fps
    ) {
        requireSatelliteCode(satelliteCode);
        if (startTime == null || endTime == null) {
            throw new IllegalArgumentException("startTime 和 endTime 不能为空");
        }
        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("startTime 必须早于 endTime");
        }
        System.out.println("开始获取图片1111");

        List<SatelliteImageInfo> records = imageInfoMapper.selectList(
                new LambdaQueryWrapper<SatelliteImageInfo>()
                        .eq(SatelliteImageInfo::getSatelliteCode, normalizeSatelliteCode(satelliteCode))
                        .isNotNull(SatelliteImageInfo::getPngPath)
                        .ge(SatelliteImageInfo::getCaptureTime, startTime)
                        .le(SatelliteImageInfo::getCaptureTime, endTime)
                        .orderByAsc(SatelliteImageInfo::getCaptureTime)
                        .orderByAsc(SatelliteImageInfo::getId)
                        .last("limit 600")
        );

        List<ImageFrameSequenceResponse> result = new ArrayList<>();
        for (SatelliteImageInfo record : records) {
            result.add(buildFrameSequence(record, fps));
        }
        return result;
    }

    /**
     * 根据数据库记录和帧序号读取 PNG 文件。
     */
    public Resource loadPngFrame(Long recordId, int frameNumber) {
        SatelliteImageInfo record = imageInfoMapper.selectById(recordId);
        if (record == null) {
            throw new IllegalArgumentException("图像记录不存在: " + recordId);
        }
        Path framePath = resolveFramePath(record.getPngPath(), frameNumber);
        if (!Files.isRegularFile(framePath) || !Files.isReadable(framePath)) {
            throw new IllegalArgumentException("PNG 帧不存在或不可读取: " + framePath.getFileName());
        }
        return new FileSystemResource(framePath);
    }

    /**
     * 将一条 frame01.png 记录转换为指定帧率的帧 URL 列表。
     */
    private ImageFrameSequenceResponse buildFrameSequence(
            SatelliteImageInfo record,
            int fps
    ) {
        int safeFps = normalizeFps(fps);
        ImageFrameSequenceResponse response = new ImageFrameSequenceResponse();
        response.setRecordId(record.getId());
        response.setSatelliteCode(record.getSatelliteCode());
        response.setCaptureTime(record.getCaptureTime());
        response.setRequestedFps(safeFps);

        List<ImageFrameSequenceResponse.ImageFrameItem> frames = new ArrayList<>();
        for (int frameNumber = 1; frameNumber <= safeFps; frameNumber++) {
            Path framePath = resolveFramePath(record.getPngPath(), frameNumber);
            if (!Files.isRegularFile(framePath) || !Files.isReadable(framePath)) {
                continue;
            }
            ImageFrameSequenceResponse.ImageFrameItem item =
                    new ImageFrameSequenceResponse.ImageFrameItem();
            item.setFrameNumber(frameNumber);
            item.setUrl("/api/image-info/" + record.getId()
                    + "/frames/" + frameNumber + ".png");
            frames.add(item);
        }
        response.setFrames(frames);
        if (frames.isEmpty()) {
            response.setMessage(
                    "数据库记录存在，但后端主机无法读取对应 PNG 文件，请检查 image.storage.local-root、文件挂载和读取权限"
            );
        }
        return response;
    }

    /**
     * 把 frame01.png 的数字部分替换成目标帧序号，并映射到当前主机存储根目录。
     */
    private Path resolveFramePath(String firstFramePath, int frameNumber) {
        if (!StringUtils.hasText(firstFramePath)) {
            throw new IllegalArgumentException("数据库记录没有 PNG 路径");
        }
        if (frameNumber < 1 || frameNumber > 120) {
            throw new IllegalArgumentException("frameNumber 必须在 1 到 120 之间");
        }

        String normalizedPath = firstFramePath.trim().replace('\\', '/');
        Matcher matcher = FRAME_FILE_PATTERN.matcher(normalizedPath);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("PNG 文件名必须以 frame01.png 形式结尾");
        }

        int width = matcher.group(2).length();
        String targetPath = matcher.group(1)
                + String.format(Locale.ROOT, "%0" + width + "d", frameNumber)
                + matcher.group(3);

        String normalizedStoredRoot = storedRoot.replace('\\', '/').replaceAll("/+$", "");
        String normalizedLocalRoot = localRoot.replace('\\', '/').replaceAll("/+$", "");
        if (targetPath.equals(normalizedStoredRoot)
                || targetPath.startsWith(normalizedStoredRoot + "/")) {
            targetPath = normalizedLocalRoot + targetPath.substring(normalizedStoredRoot.length());
        }
        return Paths.get(targetPath).normalize();
    }

    /**
     * 限制前端可选择的每秒帧数，避免一次请求扫描过多文件。
     */
    private int normalizeFps(int fps) {
        return Math.max(1, Math.min(fps, 60));
    }

    /**
     * 检查卫星编码是否为空。
     */
    private void requireSatelliteCode(String satelliteCode) {
        if (!StringUtils.hasText(satelliteCode)) {
            throw new IllegalArgumentException("satelliteCode 不能为空");
        }
    }

    /**
     * 统一卫星编码大小写。
     */
    private String normalizeSatelliteCode(String satelliteCode) {
        return satelliteCode.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 校验消息必填字段。
     */
    private void validate(ImageInfoRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (!"image_info".equalsIgnoreCase(request.getType())) {
            throw new IllegalArgumentException("type 必须为 image_info");
        }
        if (request.getTime() == null) {
            throw new IllegalArgumentException("time 不能为空，格式示例: 2026-06-15 08:30:00.123");
        }
        if (!StringUtils.hasText(request.getSatelliteId())) {
            throw new IllegalArgumentException("satelliteid 不能为空");
        }
        if (request.getData() == null) {
            throw new IllegalArgumentException("data 不能为空");
        }
        if (!StringUtils.hasText(request.getData().getPng())
                && !StringUtils.hasText(request.getData().getExr())
                && !StringUtils.hasText(request.getData().getPly())) {
            throw new IllegalArgumentException("png、exr、ply 至少填写一个路径");
        }
    }

    /**
     * 去除路径首尾空格，并把空字符串转换为 null。
     */
    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
