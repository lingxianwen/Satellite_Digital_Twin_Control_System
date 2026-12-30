-- 卫星图像产品路径信息表
-- 执行数据库：satellite_db

USE satellite_db;

CREATE TABLE IF NOT EXISTS satellite_image_info (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    message_type VARCHAR(32) NOT NULL DEFAULT 'image_info' COMMENT '消息类型',
    capture_time DATETIME(3) NOT NULL COMMENT '图像数据生成时间，精确到毫秒',
    satellite_code VARCHAR(64) NOT NULL COMMENT '卫星编码，对应 satellite.satellite_code',
    png_path VARCHAR(1024) NULL COMMENT 'PNG 文件路径',
    exr_path VARCHAR(1024) NULL COMMENT 'EXR 文件路径',
    ply_path VARCHAR(1024) NULL COMMENT 'PLY 文件路径',
    received_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '后端接收时间，精确到毫秒',
    PRIMARY KEY (id),
    INDEX idx_image_satellite_time (satellite_code, capture_time),
    INDEX idx_image_received_time (received_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='卫星图像产品路径信息';

-- 如果表已经创建过，请执行下面两条语句升级为毫秒精度。
ALTER TABLE satellite_image_info
    MODIFY COLUMN capture_time DATETIME(3) NOT NULL COMMENT '图像数据生成时间，精确到毫秒';

ALTER TABLE satellite_image_info
    MODIFY COLUMN received_time DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3) COMMENT '后端接收时间，精确到毫秒';

-- 测试前确保卫星表中存在对应卫星。服务端会将 Xw01 统一转换成 xw01。
-- 如果 xw01 已存在，请不要重复执行此 INSERT。
INSERT INTO satellite (satellite_name, satellite_code)
SELECT '数字星 xw01', 'xw01'
WHERE NOT EXISTS (
    SELECT 1 FROM satellite WHERE satellite_code = 'xw01'
);

-- 入库结果检查
SELECT
    id,
    message_type,
    capture_time,
    satellite_code,
    png_path,
    exr_path,
    ply_path,
    received_time
FROM satellite_image_info
ORDER BY id DESC
LIMIT 20;
