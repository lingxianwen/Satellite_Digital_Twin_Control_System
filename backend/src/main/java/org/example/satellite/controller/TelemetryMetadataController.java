package org.example.satellite.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.example.satellite.platform.PlatformSession;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.example.satellite.dto.TelemetryCustomGroupRequest;
import org.example.satellite.dto.TelemetryCustomGroupResponse;
import org.example.satellite.entity.TelemetryCustomGroup;
import org.example.satellite.entity.informationConnect;
import org.example.satellite.entity.satellite;
import org.example.satellite.mapper.TelemetryCustomGroupMapper;
import org.example.satellite.mapper.TelemetryParamDefMapper;
import org.example.satellite.mapper.informationConnectMapper;
import org.example.satellite.mapper.satelliteMapper;
import org.example.satellite.telemetry.pojo.TelemetryParamDef;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/telemetry/meta")
@RequiredArgsConstructor
@CrossOrigin
public class TelemetryMetadataController {

    private final satelliteMapper satelliteMapper;
    private final informationConnectMapper informationConnectMapper;
    private final TelemetryParamDefMapper telemetryParamDefMapper;
    private final TelemetryCustomGroupMapper telemetryCustomGroupMapper;
    private final ObjectMapper objectMapper;

    /**
     * 查询全部卫星及其关联的遥测 APID 信息。
     * 返回给前端用于卫星下拉框和左侧 APID 菜单。
     */
    @GetMapping("/satellites")
    public List<SatelliteTelemetryMeta> listSatellites() {
        List<satellite> satellites = satelliteMapper.selectList(
                new LambdaQueryWrapper<satellite>()
                        .orderByAsc(satellite::getSatelliteCode)
        );

        if (satellites == null || satellites.isEmpty()) {
            return Collections.emptyList();
        }

        List<informationConnect> connections = informationConnectMapper.selectList(
                new LambdaQueryWrapper<informationConnect>()
                        .orderByAsc(informationConnect::getSatelliteCode)
                        .orderByAsc(informationConnect::getApid)
        );

        Map<String, List<informationConnect>> connectionsBySatelliteCode = connections.stream()
                .filter(item -> StringUtils.hasText(item.getSatelliteCode()))
                .collect(Collectors.groupingBy(
                        item -> item.getSatelliteCode().trim(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        Set<String> apids = connections.stream()
                .map(informationConnect::getApid)
                .filter(StringUtils::hasText)
                .map(this::normalizeApid)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<String, List<String>> sourcePacketNamesByApid = querySourcePacketNamesByApid(apids);

        List<SatelliteTelemetryMeta> result = new ArrayList<>();
        for (satellite sat : satellites) {
            result.add(buildSatelliteMeta(
                    sat,
                    connectionsBySatelliteCode.getOrDefault(sat.getSatelliteCode(), Collections.emptyList()),
                    sourcePacketNamesByApid
            ));
        }

        return result;
    }

    /**
     * 查询指定卫星编码下的遥测 APID 信息。
     * satelliteCode 一般与 Influx bucket 或卫星编码保持一致，例如 xw01。
     */
    @GetMapping("/satellites/{satelliteCode}")
    public SatelliteTelemetryMeta getSatellite(@PathVariable String satelliteCode) {
        satellite sat = satelliteMapper.selectOne(
                new LambdaQueryWrapper<satellite>()
                        .eq(satellite::getSatelliteCode, satelliteCode)
                        .last("limit 1")
        );

        if (sat == null) {
            throw new IllegalArgumentException("未找到卫星: " + satelliteCode);
        }

        List<informationConnect> connections = informationConnectMapper.selectList(
                new LambdaQueryWrapper<informationConnect>()
                        .eq(informationConnect::getSatelliteCode, satelliteCode)
                        .orderByAsc(informationConnect::getApid)
        );

        Set<String> apids = connections.stream()
                .map(informationConnect::getApid)
                .filter(StringUtils::hasText)
                .map(this::normalizeApid)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        return buildSatelliteMeta(sat, connections, querySourcePacketNamesByApid(apids));
    }

    /**
     * 查询指定卫星可以在前端选择展示的工程参数。
     * 参数范围来自 information_connect 中该卫星关联的 APID，再关联 telemetry_param_def。
     */
    @GetMapping("/satellites/{satelliteCode}/params")
    public List<TelemetryParamMeta> listSatelliteParams(@PathVariable String satelliteCode) {
        List<informationConnect> connections = informationConnectMapper.selectList(
                new LambdaQueryWrapper<informationConnect>()
                        .eq(informationConnect::getSatelliteCode, satelliteCode)
                        .orderByAsc(informationConnect::getApid)
        );

        Set<String> apids = connections.stream()
                .map(informationConnect::getApid)
                .filter(StringUtils::hasText)
                .map(this::normalizeApid)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (apids.isEmpty()) {
            return Collections.emptyList();
        }

        List<TelemetryParamDef> defs = telemetryParamDefMapper.selectList(
                new LambdaQueryWrapper<TelemetryParamDef>()
                        .in(TelemetryParamDef::getApid, apids)
                        .select(
                                TelemetryParamDef::getApid,
                                TelemetryParamDef::getSourcePacketName,
                                TelemetryParamDef::getParamCode,
                                TelemetryParamDef::getParamName,
                                TelemetryParamDef::getUnit
                        )
        );

        return defs.stream()
                .filter(def -> StringUtils.hasText(def.getApid()) && StringUtils.hasText(def.getParamCode()))
                .map(def -> {
                    TelemetryParamMeta meta = new TelemetryParamMeta();
                    meta.setApid(normalizeApid(def.getApid()));
                    meta.setSourcePacketName(def.getSourcePacketName());
                    meta.setParamCode(def.getParamCode());
                    meta.setParamName(def.getParamName());
                    meta.setUnit(def.getUnit());
                    return meta;
                })
                .sorted(Comparator
                        .comparing(TelemetryParamMeta::getApid)
                        .thenComparing(TelemetryParamMeta::getParamCode))
                .collect(Collectors.toList());
    }

    @GetMapping("/custom-groups")
    public List<TelemetryCustomGroupResponse> listCustomGroups(
            @RequestParam(required = false) String satelliteCode
    ) {
        LambdaQueryWrapper<TelemetryCustomGroup> wrapper = new LambdaQueryWrapper<TelemetryCustomGroup>()
                .eq(TelemetryCustomGroup::getEnabled, 1)
                .orderByDesc(TelemetryCustomGroup::getUpdateTime);

        if (StringUtils.hasText(satelliteCode)) {
            wrapper.eq(TelemetryCustomGroup::getSatelliteCode, satelliteCode.trim());
        }

        List<TelemetryCustomGroup> groups = telemetryCustomGroupMapper.selectList(wrapper);
        if (groups == null || groups.isEmpty()) {
            return Collections.emptyList();
        }

        return groups.stream()
                .map(this::toCustomGroupResponse)
                .collect(Collectors.toList());
    }

    @GetMapping("/custom-groups/{id}")
    public TelemetryCustomGroupResponse getCustomGroup(@PathVariable Long id) {
        if (id == null) {
            throw new IllegalArgumentException("自定义遥测组ID不能为空");
        }

        TelemetryCustomGroup group = telemetryCustomGroupMapper.selectById(id);
        if (group == null || Integer.valueOf(0).equals(group.getEnabled())) {
            throw new IllegalArgumentException("自定义遥测组不存在");
        }

        return toCustomGroupResponse(group);
    }

    @PostMapping("/custom-groups")
    public Map<String, Object> createCustomGroup(@RequestBody TelemetryCustomGroupRequest request, HttpServletRequest http) {
        request.setCreatedBy(PlatformSession.current(http).username());
        Long id = saveCustomGroup(request);
        return Map.of(
                "success", true,
                "id", id,
                "message", "自定义遥测组保存成功"
        );
    }

    @PutMapping("/custom-groups/{id}")
    public Map<String, Object> updateCustomGroup(
            @PathVariable Long id,
            @RequestBody TelemetryCustomGroupRequest request
    ) {
        request.setId(id);
        Long savedId = saveCustomGroup(request);
        return Map.of(
                "success", true,
                "id", savedId,
                "message", "自定义遥测组修改成功"
        );
    }

    @DeleteMapping("/custom-groups/{id}")
    public Map<String, Object> deleteCustomGroup(@PathVariable Long id) {
        TelemetryCustomGroup entity = new TelemetryCustomGroup();
        entity.setId(id);
        entity.setEnabled(0);

        boolean ok = telemetryCustomGroupMapper.updateById(entity) > 0;
        return Map.of(
                "success", ok,
                "message", ok ? "自定义遥测组删除成功" : "自定义遥测组删除失败"
        );
    }

    private Long saveCustomGroup(TelemetryCustomGroupRequest request) {
        validateCustomGroupRequest(request);

        TelemetryCustomGroup entity = new TelemetryCustomGroup();
        entity.setGroupName(request.getGroupName().trim());
        entity.setSatelliteCode(request.getSatelliteCode().trim());
        entity.setRemark(request.getRemark());
        entity.setCreatedBy(StringUtils.hasText(request.getCreatedBy()) ? request.getCreatedBy().trim() : null);
        entity.setEnabled(1);

        try {
            entity.setItemsJson(objectMapper.writeValueAsString(Map.of(
                    "view", normalizedView(request.getView()), "items", request.getItems())));
        } catch (Exception e) {
            throw new IllegalArgumentException("自定义遥测组内容序列化失败: " + e.getMessage(), e);
        }

        if (request.getId() == null) {
            telemetryCustomGroupMapper.insert(entity);
            return entity.getId();
        }

        TelemetryCustomGroup old = telemetryCustomGroupMapper.selectById(request.getId());
        if (old == null || Integer.valueOf(0).equals(old.getEnabled())) {
            throw new IllegalArgumentException("自定义遥测组不存在");
        }

        entity.setId(request.getId());
        telemetryCustomGroupMapper.updateById(entity);
        return request.getId();
    }

    private void validateCustomGroupRequest(TelemetryCustomGroupRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("自定义遥测组不能为空");
        }

        if (!StringUtils.hasText(request.getGroupName())) {
            throw new IllegalArgumentException("自定义遥测组名称不能为空");
        }

        if (!StringUtils.hasText(request.getSatelliteCode())) {
            throw new IllegalArgumentException("卫星编码不能为空");
        }

        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("自定义遥测组至少需要选择一个工程参数");
        }

        Set<String> allowedApids = informationConnectMapper.selectList(
                        new LambdaQueryWrapper<informationConnect>()
                                .eq(informationConnect::getSatelliteCode, request.getSatelliteCode().trim())
                )
                .stream()
                .map(informationConnect::getApid)
                .filter(StringUtils::hasText)
                .map(this::normalizeApid)
                .collect(Collectors.toSet());

        if (allowedApids.isEmpty()) {
            throw new IllegalArgumentException("该卫星没有配置可选 APID");
        }

        for (TelemetryCustomGroupRequest.CustomTelemetryItem item : request.getItems()) {
            if (item == null || !StringUtils.hasText(item.getApid()) || !StringUtils.hasText(item.getParamCode())) {
                throw new IllegalArgumentException("自定义遥测组中存在空参数");
            }

            String apid = normalizeApid(item.getApid());
            if (!allowedApids.contains(apid)) {
                throw new IllegalArgumentException("APID 不属于该卫星: " + apid);
            }

            Long count = telemetryParamDefMapper.selectCount(
                    new LambdaQueryWrapper<TelemetryParamDef>()
                            .eq(TelemetryParamDef::getApid, apid)
                            .eq(TelemetryParamDef::getParamCode, item.getParamCode().trim())
            );
            if (count == null || count == 0) {
                throw new IllegalArgumentException("工程参数不存在: " + apid + " / " + item.getParamCode());
            }
        }
    }

    private TelemetryCustomGroupResponse toCustomGroupResponse(TelemetryCustomGroup group) {
        TelemetryCustomGroupResponse response = new TelemetryCustomGroupResponse();
        response.setId(group.getId());
        response.setGroupName(group.getGroupName());
        response.setSatelliteCode(group.getSatelliteCode());
        response.setRemark(group.getRemark());
        response.setCreatedBy(group.getCreatedBy());
        response.setEnabled(group.getEnabled());
        response.setCreateTime(group.getCreateTime());
        response.setUpdateTime(group.getUpdateTime());

        JsonNode root = parseGroupJson(group.getItemsJson());
        response.setView(normalizedView(root.path("view").asText()));
        List<TelemetryCustomGroupResponse.CustomTelemetryItem> items = parseCustomGroupItems(root.isArray() ? root : root.path("items"));
        fillCustomGroupParamMeta(items);
        response.setItems(items);
        return response;
    }

    private JsonNode parseGroupJson(String value) {
        try {
            JsonNode result = objectMapper.readTree(value);
            return result == null ? objectMapper.createArrayNode() : result;
        } catch (Exception e) {
            return objectMapper.createArrayNode();
        }
    }

    private static String normalizedView(String value) {
        return "table".equals(value) || "chart".equals(value) ? value : "both";
    }

    private List<TelemetryCustomGroupResponse.CustomTelemetryItem> parseCustomGroupItems(JsonNode root) {
        if (!root.isArray()) return Collections.emptyList();
        List<TelemetryCustomGroupResponse.CustomTelemetryItem> items = new ArrayList<>();
        for (JsonNode node : root) {
            String apid = normalizeApid(node.path("apid").asText(""));
            String paramCode = node.path("paramCode").asText("");
            if (!StringUtils.hasText(apid) || !StringUtils.hasText(paramCode)) continue;
            var item = new TelemetryCustomGroupResponse.CustomTelemetryItem();
            item.setApid(apid);
            item.setParamCode(paramCode);
            items.add(item);
        }
        return items;
    }

    private void fillCustomGroupParamMeta(List<TelemetryCustomGroupResponse.CustomTelemetryItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }

        Set<String> apids = items.stream()
                .map(TelemetryCustomGroupResponse.CustomTelemetryItem::getApid)
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> paramCodes = items.stream()
                .map(TelemetryCustomGroupResponse.CustomTelemetryItem::getParamCode)
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<TelemetryParamDef> defs = telemetryParamDefMapper.selectList(
                new LambdaQueryWrapper<TelemetryParamDef>()
                        .in(TelemetryParamDef::getApid, apids)
                        .in(TelemetryParamDef::getParamCode, paramCodes)
                        .select(
                                TelemetryParamDef::getApid,
                                TelemetryParamDef::getParamCode,
                                TelemetryParamDef::getParamName,
                                TelemetryParamDef::getSourcePacketName,
                                TelemetryParamDef::getUnit
                        )
        );

        Map<String, TelemetryParamDef> defByKey = new LinkedHashMap<>();
        for (TelemetryParamDef def : defs) {
            defByKey.put(normalizeApid(def.getApid()) + "::" + def.getParamCode(), def);
        }

        for (TelemetryCustomGroupResponse.CustomTelemetryItem item : items) {
            TelemetryParamDef def = defByKey.get(item.getApid() + "::" + item.getParamCode());
            if (def == null) {
                continue;
            }

            item.setParamName(def.getParamName());
            item.setSourcePacketName(def.getSourcePacketName());
            item.setUnit(def.getUnit());
        }
    }

    private SatelliteTelemetryMeta buildSatelliteMeta(satellite sat,
                                                      List<informationConnect> connections,
                                                      Map<String, List<String>> sourcePacketNamesByApid) {
        SatelliteTelemetryMeta meta = new SatelliteTelemetryMeta();
        meta.setId(sat.getSatelliteCode());
        meta.setSatelliteId(sat.getSatelliteId());
        meta.setSatelliteName(sat.getSatelliteName());
        meta.setSatelliteCode(sat.getSatelliteCode());
        meta.setBucket(sat.getSatelliteCode());

        List<ApidTelemetryMeta> apidInfos = connections.stream()
                .map(informationConnect::getApid)
                .filter(StringUtils::hasText)
                .map(this::normalizeApid)
                .distinct()
                .map(apid -> {
                    ApidTelemetryMeta apidMeta = new ApidTelemetryMeta();
                    apidMeta.setApid(apid);
                    apidMeta.setSourcePacketNames(
                            sourcePacketNamesByApid.getOrDefault(apid, Collections.emptyList())
                    );
                    apidMeta.setSourcePacketName(apidMeta.getSourcePacketNames().isEmpty()
                            ? ""
                            : apidMeta.getSourcePacketNames().get(0));
                    return apidMeta;
                })
                .sorted(Comparator.comparing(ApidTelemetryMeta::getApid))
                .collect(Collectors.toList());

        meta.setApids(apidInfos);
        return meta;
    }

    private Map<String, List<String>> querySourcePacketNamesByApid(Set<String> apids) {
        if (apids == null || apids.isEmpty()) {
            return Collections.emptyMap();
        }

        List<TelemetryParamDef> defs = telemetryParamDefMapper.selectList(
                new LambdaQueryWrapper<TelemetryParamDef>()
                        .in(TelemetryParamDef::getApid, apids)
                        .select(TelemetryParamDef::getApid, TelemetryParamDef::getSourcePacketName)
        );

        Map<String, Set<String>> grouped = new LinkedHashMap<>();
        for (TelemetryParamDef def : defs) {
            if (!StringUtils.hasText(def.getApid())) {
                continue;
            }

            String apid = normalizeApid(def.getApid());
            if (!StringUtils.hasText(def.getSourcePacketName())) {
                grouped.computeIfAbsent(apid, key -> new LinkedHashSet<>());
                continue;
            }

            grouped.computeIfAbsent(apid, key -> new LinkedHashSet<>())
                    .add(def.getSourcePacketName().trim());
        }

        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String apid : apids) {
            result.put(apid, new ArrayList<>(grouped.getOrDefault(apid, Collections.emptySet())));
        }

        return result;
    }

    private String normalizeApid(String apid) {
        return apid == null ? "" : apid.trim().toUpperCase();
    }

    public static class SatelliteTelemetryMeta {
        private Long satelliteId;
        private String id;
        private String satelliteName;
        private String satelliteCode;
        private String bucket;
        private List<ApidTelemetryMeta> apids = Collections.emptyList();

        public Long getSatelliteId() {
            return satelliteId;
        }

        public void setSatelliteId(Long satelliteId) {
            this.satelliteId = satelliteId;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getSatelliteName() {
            return satelliteName;
        }

        public void setSatelliteName(String satelliteName) {
            this.satelliteName = satelliteName;
        }

        public String getSatelliteCode() {
            return satelliteCode;
        }

        public void setSatelliteCode(String satelliteCode) {
            this.satelliteCode = satelliteCode;
        }

        public String getBucket() {
            return bucket;
        }

        public void setBucket(String bucket) {
            this.bucket = bucket;
        }

        public List<ApidTelemetryMeta> getApids() {
            return apids;
        }

        public void setApids(List<ApidTelemetryMeta> apids) {
            this.apids = apids;
        }
    }

    public static class ApidTelemetryMeta {
        private String apid;
        private String sourcePacketName;
        private List<String> sourcePacketNames = Collections.emptyList();

        public String getApid() {
            return apid;
        }

        public void setApid(String apid) {
            this.apid = apid;
        }

        public String getSourcePacketName() {
            return sourcePacketName;
        }

        public void setSourcePacketName(String sourcePacketName) {
            this.sourcePacketName = sourcePacketName;
        }

        public List<String> getSourcePacketNames() {
            return sourcePacketNames;
        }

        public void setSourcePacketNames(List<String> sourcePacketNames) {
            this.sourcePacketNames = sourcePacketNames;
        }
    }

    public static class TelemetryParamMeta {
        private String apid;
        private String sourcePacketName;
        private String paramCode;
        private String paramName;
        private String unit;

        public String getApid() {
            return apid;
        }

        public void setApid(String apid) {
            this.apid = apid;
        }

        public String getSourcePacketName() {
            return sourcePacketName;
        }

        public void setSourcePacketName(String sourcePacketName) {
            this.sourcePacketName = sourcePacketName;
        }

        public String getParamCode() {
            return paramCode;
        }

        public void setParamCode(String paramCode) {
            this.paramCode = paramCode;
        }

        public String getParamName() {
            return paramName;
        }

        public void setParamName(String paramName) {
            this.paramName = paramName;
        }

        public String getUnit() {
            return unit;
        }

        public void setUnit(String unit) {
            this.unit = unit;
        }
    }
}
