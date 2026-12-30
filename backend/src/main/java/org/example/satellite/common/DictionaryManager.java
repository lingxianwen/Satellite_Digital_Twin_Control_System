package org.example.satellite.common;

import jakarta.annotation.PostConstruct;
import org.example.satellite.mapper.TelemetryParamDefMapper;
import org.example.satellite.telemetry.pojo.TelemetryParamDef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数据字典管理器
 * 作用：将数据库中的遥测参数定义加载到内存，提供基于 APID 的快速查找
 */
@Component
public class DictionaryManager {

    @Autowired
    private TelemetryParamDefMapper paramDefMapper;

    // 核心缓存：Key = APID (如 "01B0"), Value = 该 APID 下所有的参数定义
    private static final Map<String, List<TelemetryParamDef>> APID_MAP = new ConcurrentHashMap<>();

    /**
     * 系统启动时自动加载
     */
    @PostConstruct
    public void init() {
        refresh();
    }

    /**
     * 刷新缓存 (如果数据库改了，可以手动调这个方法热更新)
     */
    public void refresh() {
        APID_MAP.clear();

        // 1. 查询所有参数定义 (确保启用了 MyBatis-Plus)
        List<TelemetryParamDef> allParams = paramDefMapper.selectList(null);

        if (allParams == null || allParams.isEmpty()) {
            System.err.println("⚠️ 警告：数据库中没有遥测参数定义！解析器将无法工作。");
            return;
        }

        // 2. 按 APID 分组放入 Map
        for (TelemetryParamDef param : allParams) {
            // 容错处理：确保 APID 存在且统一大写
            if (param.getApid() != null) {
                String apidKey = param.getApid().trim().toUpperCase();

                // 如果 Map 里还没这个 APID，就新建一个 List
                APID_MAP.computeIfAbsent(apidKey, k -> new ArrayList<>()).add(param);
            }
        }

        System.out.println("✅ 数据字典加载完成，共索引 " + APID_MAP.size() + " 个 APID，" + allParams.size() + " 个参数。");
        System.out.println("   支持的 APID 列表: " + APID_MAP.keySet());
    }

    /**
     * 对外接口：根据 APID 获取参数列表
     */
    public static List<TelemetryParamDef> getParamsByApid(String apid) {
        return APID_MAP.get(apid);
    }
}