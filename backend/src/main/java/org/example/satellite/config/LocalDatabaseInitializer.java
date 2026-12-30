package org.example.satellite.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 本地 H2 数据库自动初始化器。
 * 当连接本地 H2 文件数据库且尚未建表时，自动执行 Database/satellite_db_h2.sql 完成建表与初始数据导入。
 */
@Component
public class LocalDatabaseInitializer implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(LocalDatabaseInitializer.class);

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource dataSource) {
            initializeIfNeeded(dataSource);
        }
        return bean;
    }

    private void initializeIfNeeded(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection()) {
            String url = conn.getMetaData().getURL();
            if (url == null || !url.startsWith("jdbc:h2:")) {
                return;
            }
            if (isSchemaInitialized(conn)) {
                log.info("本地 H2 数据库已初始化，跳过建表脚本导入 ({})", url);
                return;
            }
            Path scriptPath = resolveInitScript();
            if (scriptPath == null) {
                log.warn("未找到本地数据库初始化脚本 Database/satellite_db_h2.sql，跳过自动导入");
                return;
            }
            String normalized = scriptPath.toAbsolutePath().normalize().toString().replace("\\", "/").replace("'", "''");
            log.info("正在从 {} 初始化本地 H2 数据库...", scriptPath.toAbsolutePath().normalize());
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("RUNSCRIPT FROM '" + normalized + "' CHARSET 'UTF-8'");
            }
            log.info("本地 H2 数据库初始化完成。");
        } catch (Exception e) {
            throw new IllegalStateException("初始化本地 H2 数据库失败: " + e.getMessage(), e);
        }
    }

    private boolean isSchemaInitialized(Connection conn) {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeQuery("SELECT 1 FROM platform_account LIMIT 1").close();
            return true;
        } catch (SQLException ignored) {
            return false;
        }
    }

    private Path resolveInitScript() {
        Path[] candidates = new Path[]{
                Paths.get("../Database/satellite_db_h2.sql"),
                Paths.get("Database/satellite_db_h2.sql")
        };
        for (Path p : candidates) {
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }
}
