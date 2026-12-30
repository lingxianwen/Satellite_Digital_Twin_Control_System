CREATE TABLE IF NOT EXISTS tc_command_group (
    id BIGINT NOT NULL AUTO_INCREMENT,
    group_name VARCHAR(128) NOT NULL,
    satellite_name VARCHAR(128) NOT NULL,
    interval_seconds DECIMAL(10,3) NOT NULL DEFAULT 0,
    items_json LONGTEXT NOT NULL,
    remark VARCHAR(512) NULL,
    created_by VARCHAR(128) NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_tc_group_listing (enabled, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS telemetry_custom_group (
    id BIGINT NOT NULL AUTO_INCREMENT,
    group_name VARCHAR(128) NOT NULL,
    satellite_code VARCHAR(128) NOT NULL,
    items_json LONGTEXT NOT NULL,
    remark VARCHAR(512) NULL,
    created_by VARCHAR(128) NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_telemetry_group_satellite (satellite_code, enabled, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
