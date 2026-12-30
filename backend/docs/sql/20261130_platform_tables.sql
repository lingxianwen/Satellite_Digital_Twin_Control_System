CREATE TABLE IF NOT EXISTS platform_account (
    username VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    password_hash VARCHAR(256) NOT NULL,
    role VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS platform_scene (
    id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(80) NOT NULL,
    domain_id BIGINT UNSIGNED NOT NULL,
    configuration JSON NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at_ms BIGINT NOT NULL,
    created_by VARCHAR(64) NOT NULL,
    updated_at_ms BIGINT NOT NULL,
    updated_by VARCHAR(64) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_platform_scene_name (name),
    UNIQUE KEY uq_platform_scene_domain (domain_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS platform_scene_asset (
    id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    scene_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    satellite_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    asset_type VARCHAR(16) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    uploaded_by VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_platform_scene_asset (scene_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS platform_active_scene (
    id TINYINT NOT NULL,
    scene_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT fk_platform_active_scene FOREIGN KEY (scene_id) REFERENCES platform_scene(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS platform_container_image (
    name VARCHAR(180) COLLATE utf8mb4_bin NOT NULL,
    category VARCHAR(32) NOT NULL,
    subtype VARCHAR(40) NOT NULL,
    description VARCHAR(200) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    file_id VARCHAR(64) NOT NULL,
    uploaded_at_ms BIGINT NOT NULL,
    uploaded_by VARCHAR(64) NOT NULL,
    updated_at_ms BIGINT NOT NULL,
    updated_by VARCHAR(64) NOT NULL,
    PRIMARY KEY (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS platform_telecommand_audit (
    send_log_id BIGINT NOT NULL,
    source_name VARCHAR(255) NULL,
    destination_name VARCHAR(255) NOT NULL,
    PRIMARY KEY (send_log_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
