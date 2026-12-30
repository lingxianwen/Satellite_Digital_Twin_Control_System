package org.example.satellite.controller;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.InfluxDBClientFactory;
import com.influxdb.client.QueryApi;
import com.influxdb.client.WriteApi;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.client.write.Point;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import org.example.satellite.common.IntelligentDecoder;
import org.example.satellite.common.DictionaryManager;
import org.example.satellite.config.TelemetryWebSocketHandler;
import org.example.satellite.dto.TelemetryExcelExportRequest;
import org.example.satellite.entity.satellite;
import org.example.satellite.mapper.satelliteMapper;
import org.example.satellite.telemetry.pojo.TelemetryParamDef;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/telemetry")
@CrossOrigin
public class InfluxTelemetryRealtimeController {
    private final Set<String> parsedFrameKeys = ConcurrentHashMap.newKeySet();

    private static final String URL = "http://192.10.84.217:305";

    private static final String TOKEN =
            "PCI98fsdBNyG7vDFP97lose2psXnIDVUbVHJ0saR3Tr4bLia_6_-vN0n04sagXfWuG-Ll9iO1RmdLtNLh0ifCA==";

    private static final String ORG = "satilite_test";

    private static final String BUCKET = "xw_test";

    private static final String MEASUREMENT = "raw_tm";

    private static final String FIELD_FRAME_HEX = "frame_hex";

    private static final String PARSED_MEASUREMENT = "parsed_telemetry";

    private static final long POLL_INTERVAL_MS = 1000L;

    private static final long PARSING_BUCKET_REFRESH_INTERVAL_MS = 60000L;

    private static final int DEFAULT_HISTORY_LIMIT = 5000;

    private static final int MAX_HISTORY_LIMIT = 20000;

    private static final int MAX_EXPORT_FRAME_LIMIT = 100000;

    /**
     * Influx Flux 的字段过滤会将每个参数展开成 raw/eng 两个条件。
     * 控制每次查询的参数数量，避免大批量导出生成过长的 or 表达式。
     */
    private static final int MAX_EXPORT_PARAM_CODES_PER_QUERY = 80;

    private static final boolean FILTER_O2 = false;

    private static final boolean FILTER_FRAME_TYPE = false;

    private static final String FRAME_TYPE_VALUE = "sattwin";

    @Autowired
    private TelemetryWebSocketHandler telemetryWebSocketHandler;

    @Autowired
    private IntelligentDecoder intelligentDecoder;

    @Autowired
    private satelliteMapper satelliteMapper;

    private InfluxDBClient influxDBClient;

    private WriteApi parsedTelemetryWriteApi;

    private volatile boolean running = true;

    private final Set<String> realtimeBuckets = ConcurrentHashMap.newKeySet();

    private final Set<String> parsingBuckets = ConcurrentHashMap.newKeySet();

    private final Map<String, Instant> lastQueryTimeByBucket = new ConcurrentHashMap<>();

    private volatile long nextParsingBucketRefreshMillis;

    /**
     * Spring 容器初始化完成后创建 InfluxDB 客户端，并启动后台实时轮询线程。
     * 默认先监听 BUCKET 常量配置的桶，前端后续可以通过接口切换为多个 bucket。
     */
    @PostConstruct
    public void start() {
        System.out.println("InfluxTelemetryRealtimeController started");

        influxDBClient = InfluxDBClientFactory.create(
                URL,
                TOKEN.toCharArray(),
                ORG,
                BUCKET
        );

        parsedTelemetryWriteApi = influxDBClient.getWriteApi();
        refreshParsingBuckets();

        Thread worker = new Thread(this::runLoop, "influx-telemetry-realtime-thread");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * 应用关闭时停止后台轮询，并释放 InfluxDB 客户端连接。
     */
    @PreDestroy
    public void stop() {
        running = false;

        if (parsedTelemetryWriteApi != null) {
            parsedTelemetryWriteApi.close();
        }

        if (influxDBClient != null) {
            influxDBClient.close();
        }

        System.out.println("InfluxTelemetryRealtimeController stopped");
    }

    /**
     * 按前端传入的时间范围查询历史遥测数据。
     * buckets 参数可选，格式为 xw01,xw02；不传时使用默认 BUCKET。
     * 返回的数据会在解码后补充 Satellite 字段，值为当前查询的 bucket 名。
     */
    /**
     * 历史查询接口：一次查询完成后整体返回给前端。
     *
     * 前端 TelemetryMonitor 会将返回结果缓存在浏览器本地，
     * 通过时间滑动条切换显示，因此这里不要逐条向页面推送，
     * 避免大量响应式更新和图表重绘造成页面卡顿。
     *
     * buckets 参数可选，格式为 xw_test,xw01；不传时使用默认 BUCKET。
     */
    @GetMapping("/query")
    public List<Map<String, Object>> queryByTimeRange(
            @RequestParam String startTime,
            @RequestParam String endTime,
            @RequestParam(required = false) String buckets,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String paramCodes
    ) {
        Instant startInstant = parseFrontendTime(startTime);
        Instant endInstant = parseFrontendTime(endTime);
        Set<String> queryBuckets = parseBucketsOrDefault(buckets);
        int queryLimit = normalizeLimit(limit, DEFAULT_HISTORY_LIMIT, MAX_HISTORY_LIMIT);
        Set<String> selectedParamCodes = parseParamCodes(paramCodes);

        validateTimeRange(startInstant, endInstant);

        long beginMillis = System.currentTimeMillis();
        System.out.println("History telemetry query: start=" + startInstant
                + ", end=" + endInstant
                + ", buckets=" + queryBuckets
                + ", limit=" + queryLimit);

        List<Map<String, Object>> decodedList = new ArrayList<>();

        for (String bucket : queryBuckets) {
            int remaining = queryLimit - decodedList.size();
            if (remaining <= 0) {
                break;
            }
            decodedList.addAll(queryParsedTelemetry(
                    bucket, startInstant, endInstant, remaining, selectedParamCodes, true));
        }

        // 多 bucket 或多个 APID 返回时，前端时间滑动条需要统一时间顺序。
        decodedList.sort(Comparator.comparing(this::getPacketTimeOrEpoch));

        long costMillis = System.currentTimeMillis() - beginMillis;
        System.out.println("History telemetry query finished, decoded count="
                + decodedList.size()
                + ", costMs="
                + costMillis);

        return decodedList;
    }

    @PostMapping("/export/excel")
    public void exportExcel(@RequestBody TelemetryExcelExportRequest request,
                            HttpServletResponse response) throws IOException {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("at least one telemetry parameter must be selected");
        }

        Instant startInstant = parseFrontendTime(request.getStartTime());
        Instant endInstant = parseFrontendTime(request.getEndTime());
        validateTimeRange(startInstant, endInstant);

        Map<String, List<TelemetryExcelExportRequest.TelemetryExportItem>> itemsByApid =
                groupExportItemsByApid(request.getItems());
        if (itemsByApid.isEmpty()) {
            throw new IllegalArgumentException("at least one valid telemetry parameter must be selected");
        }

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String filename = URLEncoder.encode("telemetry-history.xlsx", StandardCharsets.UTF_8)
                .replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + filename);

        SXSSFWorkbook workbook = new SXSSFWorkbook(200);
        try {
            workbook.setCompressTempFiles(true);
            Map<String, Sheet> sheets = new LinkedHashMap<>();
            Map<String, Integer> rowIndexes = new HashMap<>();
            for (Map.Entry<String, List<TelemetryExcelExportRequest.TelemetryExportItem>> entry
                    : itemsByApid.entrySet()) {
                Sheet sheet = workbook.createSheet(toSheetName(entry.getKey()));
                sheets.put(entry.getKey(), sheet);
                rowIndexes.put(entry.getKey(), writeExportHeader(sheet, entry.getValue()));
            }

            int processedFrames = 0;
            Set<String> selectedParamCodes = itemsByApid.values().stream()
                    .flatMap(List::stream)
                    .map(TelemetryExcelExportRequest.TelemetryExportItem::getParamCode)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            for (String bucket : normalizeBucketsOrDefault(request.getBuckets())) {
                int remaining = MAX_EXPORT_FRAME_LIMIT - processedFrames;
                if (remaining <= 0) {
                    break;
                }

                Map<String, Map<String, Object>> rowsByFrame = new LinkedHashMap<>();
                for (Set<String> paramCodeBatch : partitionParamCodes(selectedParamCodes)) {
                    List<Map<String, Object>> rows = queryParsedTelemetry(
                            bucket, startInstant, endInstant, remaining, paramCodeBatch, false);
                    mergeExportRows(rowsByFrame, rows);
                }

                processedFrames += rowsByFrame.size();
                writeParsedExportRows(
                        new ArrayList<>(rowsByFrame.values()), itemsByApid, sheets, rowIndexes);
            }

            workbook.write(response.getOutputStream());
            response.flushBuffer();
        } finally {
            workbook.dispose();
            workbook.close();
        }
    }

    /**
     * 从解码后的包中读取 _TIME，用于历史查询结果排序。
     * 解码异常或缺少时间的包排列在最前方，便于排查数据问题。
     */
    private Instant getPacketTimeOrEpoch(Map<String, Object> packet) {
        Object time = packet.get("_TIME");

        if (time == null) {
            return Instant.EPOCH;
        }

        try {
            return Instant.parse(time.toString());
        } catch (Exception e) {
            return Instant.EPOCH;
        }
    }

    /**
     * 校验查询时间范围。
     */
    private void validateTimeRange(Instant startInstant, Instant endInstant) {
        if (!endInstant.isAfter(startInstant)) {
            throw new IllegalArgumentException("endTime must be after startTime");
        }
    }

    /**
     * 通过 GET 参数更新实时轮询的 bucket 列表。
     * 示例：/api/telemetry/realtime/buckets?buckets=xw01,xw02
     */
    @GetMapping("/realtime/buckets")
    public Set<String> updateRealtimeBucketsByGet(@RequestParam String buckets) {
        return updateRealtimeBuckets(parseBuckets(buckets));
    }

    /**
     * 通过 JSON 数组更新实时轮询的 bucket 列表。
     * 示例请求体：["xw01", "xw02"]
     * 前端默认不选择卫星时不会调用本接口；只有选中卫星后才发送 bucket。
     */
    @PostMapping("/realtime/buckets")
    public Set<String> updateRealtimeBucketsByPost(@RequestBody List<String> buckets) {
        return updateRealtimeBuckets(normalizeBuckets(buckets));
    }

    /**
     * 查询当前正在实时轮询的 bucket 列表，供前端回显当前多星订阅状态。
     */
    @GetMapping("/realtime/buckets/current")
    public Set<String> getRealtimeBuckets() {
        return snapshotRealtimeBuckets();
    }

    /**
     * 统一更新实时 bucket 集合。
     * 更新时会清理旧的查询时间、去重缓存和 WebSocket 缓存，避免切换卫星后继续推旧数据。
     */
    private Set<String> updateRealtimeBuckets(Set<String> newBuckets) {
        if (newBuckets.isEmpty()) {
            throw new IllegalArgumentException("buckets must not be empty");
        }

        realtimeBuckets.clear();
        realtimeBuckets.addAll(newBuckets);

        System.out.println("Realtime telemetry buckets updated: " + realtimeBuckets);
        return new LinkedHashSet<>(newBuckets);
    }

    /**
     * 后台实时轮询主循环。
     * 启动后先查询当天已有数据作为初始化处理，然后按固定间隔持续查询新增数据。
     */
    private void runLoop() {
        try {
            while (running) {
                refreshParsingBucketsIfDue();
                queryNewDataOnce();
                Thread.sleep(POLL_INTERVAL_MS);
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Realtime telemetry thread interrupted");

        } catch (Exception e) {
            System.err.println("Realtime telemetry thread error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 应用启动时查询当天 00:00 到当前时间的数据。
     * 每个实时 bucket 都会单独查询一次，并在解码结果中写入 Satellite 字段。
     */
    /**
     * 实时查询最近 30 秒内的新遥测数据。
     * 对当前订阅的每个 bucket 分别执行查询，避免多颗卫星的数据互相阻塞。
     */
    private void queryNewDataOnce() {
        Instant stopInstant = Instant.now();
        Instant startInstant = stopInstant.minusSeconds(30);

        int count = 0;
        for (String bucket : snapshotParsingBuckets()) {
            try {
                lastQueryTimeByBucket.putIfAbsent(bucket, Instant.now());
                List<FluxTable> tables = queryFrameHex(bucket, startInstant, stopInstant);
                count += decodeAndPersistNewOnly(bucket, tables);
                lastQueryTimeByBucket.put(bucket, stopInstant);
            } catch (Exception e) {
                System.err.println("Parsed telemetry source query failed: bucket="
                        + bucket + ", error=" + e.getMessage());
            }
        }

        if (count > 0) {
            System.out.println("Realtime telemetry found new rows: " + count);
        } else {
            System.out.println("Realtime telemetry found no new rows, range="
                    + startInstant + " ~ " + stopInstant
                    + ", buckets=" + snapshotParsingBuckets());
        }
    }

    /**
     * 解码实时查询到的 frame_hex，并且只推送之前没有推送过的新数据。
     * 去重 key 包含 bucket、时间戳和帧头，避免不同 bucket 下相同帧互相误判重复。
     */
    private int decodeAndPersistNewOnly(String bucket, List<FluxTable> tables) {
        if (tables == null || tables.isEmpty()) {
            return 0;
        }

        int count = 0;

        for (FluxTable table : tables) {
            for (FluxRecord record : table.getRecords()) {
                Object value = record.getValue();

                if (value == null) {
                    continue;
                }

                String frameHex = value.toString().trim();

                if (frameHex.isEmpty()) {
                    continue;
                }

                String timeStr = record.getTime() != null ? record.getTime().toString() : "NO_TIME";
                String hexHead = frameHex.substring(0, Math.min(32, frameHex.length()));
                String uniqueKey = bucket + "_" + timeStr + "_" + hexHead;

                if (!parsedFrameKeys.add(uniqueKey)) {
                    continue;
                }

                try {
                    Map<String, Object> decoded = intelligentDecoder.processHexPacket(frameHex);

                    if (decoded != null) {
                        decoded.put("_TIME", timeStr);
                        decoded.put("Satellite", bucket);

                        writeParsedTelemetry(bucket, record.getTime(), decoded);

                        // 实时页面直接使用刚解码完成的数据，避免异步落库后立即回读造成 raw_* 与 eng_* 不一致。
                        if (realtimeBuckets.contains(bucket) || telemetryWebSocketHandler.hasBucketSubscriber(bucket)) {
                            telemetryWebSocketHandler.pushDecodedTelemetry(decoded);
                        }

                        count++;

                        System.out.println("Realtime telemetry parsed: time="
                                + timeStr
                                + ", Satellite="
                                + bucket
                                + ", APID="
                                + decoded.get("_APID"));
                    }

                } catch (Exception e) {
                    System.err.println("Realtime decode error: bucket="
                            + bucket
                            + ", time="
                            + timeStr
                            + ", error="
                            + e.getMessage());
                }
            }
        }

        if (parsedFrameKeys.size() > 10000) {
            parsedFrameKeys.clear();
            System.out.println("parsedFrameKeys cache cleared");
        }

        return count;
    }

    /**
     * 查询指定 bucket、指定时间范围内的 frame_hex 字段。
     */
    private List<FluxTable> queryFrameHex(String bucket, Instant startInstant, Instant stopInstant) {
        return queryFrameHex(bucket, startInstant, stopInstant, 0);
    }

    private List<FluxTable> queryFrameHex(String bucket, Instant startInstant, Instant stopInstant, int limit) {
        QueryApi queryApi = influxDBClient.getQueryApi();
        String flux = buildFluxQuery(bucket, startInstant, stopInstant, limit);
        return queryApi.query(flux);
    }

    private void refreshParsingBucketsIfDue() {
        if (System.currentTimeMillis() >= nextParsingBucketRefreshMillis) {
            refreshParsingBuckets();
        }
    }

    private synchronized void refreshParsingBuckets() {
        if (System.currentTimeMillis() < nextParsingBucketRefreshMillis) {
            return;
        }
        nextParsingBucketRefreshMillis = System.currentTimeMillis() + PARSING_BUCKET_REFRESH_INTERVAL_MS;

        try {
            Set<String> loadedBuckets = satelliteMapper.selectList(null).stream()
                    .map(satellite::getSatelliteCode)
                    .filter(code -> code != null && code.trim().matches("[A-Za-z0-9_-]+"))
                    .map(String::trim)
                    .collect(Collectors.toCollection(LinkedHashSet::new));

            if (loadedBuckets.isEmpty()) {
                loadedBuckets.add(BUCKET);
            }

            parsingBuckets.clear();
            parsingBuckets.addAll(loadedBuckets);
            lastQueryTimeByBucket.keySet().retainAll(loadedBuckets);
            System.out.println("Parsed telemetry buckets refreshed: " + parsingBuckets);
        } catch (Exception e) {
            if (parsingBuckets.isEmpty()) {
                parsingBuckets.add(BUCKET);
            }
            System.err.println("Parsed telemetry bucket refresh failed: " + e.getMessage());
        }
    }

    private void writeParsedTelemetry(String satellite,
                                      Instant timestamp,
                                      Map<String, Object> decoded) {
        if (parsedTelemetryWriteApi == null || decoded == null) {
            return;
        }

        Object apidValue = decoded.get("_APID");
        Object paramDetailsValue = decoded.get("_PARAMS");
        if (apidValue == null || !(paramDetailsValue instanceof Map<?, ?> paramDetails)) {
            return;
        }

        String apid = apidValue.toString();
        Point point = Point.measurement(PARSED_MEASUREMENT)
                .addTag("satellite", satellite)
                .addTag("apid", apid)
                .addTag("sat_model", String.valueOf(decoded.getOrDefault("_SAT_MODEL", "UNKNOWN")))
                .addTag("subsystem", String.valueOf(decoded.getOrDefault("_SUBSYSTEM", "UNKNOWN")))
                .time(timestamp == null ? Instant.now() : timestamp, WritePrecision.NS);

        int fieldCount = 0;
        for (Map.Entry<?, ?> entry : paramDetails.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> detail)) {
                continue;
            }

            String paramCode = String.valueOf(entry.getKey());
            fieldCount += addParsedField(point, "raw_" + paramCode, detail.get("rawValue"));
            fieldCount += addParsedField(point, "eng_" + paramCode, detail.get("value"));
        }

        if (fieldCount == 0) {
            return;
        }

        try {
            parsedTelemetryWriteApi.writePoint(toParsedBucket(satellite), ORG, point);
        } catch (Exception e) {
            System.err.println("Parsed telemetry write enqueue failed: satellite="
                    + satellite + ", apid=" + apid + ", error=" + e.getMessage());
        }
    }

    private int addParsedField(Point point, String fieldName, Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof Number number) {
            point.addField(fieldName, number);
        } else if (value instanceof Boolean bool) {
            point.addField(fieldName, bool);
        } else if (value instanceof String text) {
            point.addField(fieldName, text);
        } else {
            point.addField(fieldName, value.toString());
        }
        return 1;
    }

    private List<Map<String, Object>> queryParsedTelemetry(String satellite,
                                                             Instant startInstant,
                                                             Instant stopInstant,
                                                             int limit,
                                                             Set<String> selectedParamCodes,
                                                             boolean includeParamDetails) {
        QueryApi queryApi = influxDBClient.getQueryApi();
        List<FluxTable> tables = queryApi.query(
                buildParsedTelemetryQuery(satellite, startInstant, stopInstant, limit, selectedParamCodes));
        List<Map<String, Object>> result = new ArrayList<>();

        for (FluxTable table : tables) {
            for (FluxRecord record : table.getRecords()) {
                if (result.size() >= limit) {
                    return result;
                }
                Map<String, Object> values = record.getValues();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("_TIME", record.getTime() == null ? null : record.getTime().toString());
                row.put("Satellite", String.valueOf(values.getOrDefault("satellite", satellite)));
                copyParsedMetadata(values, row, "apid", "_APID");
                copyParsedMetadata(values, row, "sat_model", "_SAT_MODEL");
                copyParsedMetadata(values, row, "subsystem", "_SUBSYSTEM");

                for (Map.Entry<String, Object> entry : values.entrySet()) {
                    String fieldName = entry.getKey();
                    if (fieldName.startsWith("eng_")) {
                        row.put(fieldName.substring("eng_".length()), entry.getValue());
                    } else if (fieldName.startsWith("raw_")) {
                        row.put("RAW_" + fieldName.substring("raw_".length()), entry.getValue());
                    }
                }
                if (includeParamDetails) {
                    attachParamDetails(row);
                }
                result.add(row);
            }
        }
        return result;
    }

    private void attachParamDetails(Map<String, Object> row) {
        Object apidValue = row.get("_APID");
        if (apidValue == null) {
            return;
        }

        List<TelemetryParamDef> definitions = DictionaryManager.getParamsByApid(apidValue.toString());
        if (definitions == null || definitions.isEmpty()) {
            return;
        }

        Map<String, Object> details = new LinkedHashMap<>();
        for (TelemetryParamDef definition : definitions) {
            String paramCode = definition.getParamCode();
            if (paramCode == null || paramCode.isBlank()) {
                continue;
            }

            Object value = row.get(paramCode);
            Object rawValue = row.get("RAW_" + paramCode);
            if (value == null && rawValue == null) {
                continue;
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("paramCode", paramCode);
            item.put("paramName", definition.getParamName());
            item.put("rawValue", rawValue);
            item.put("value", value);
            item.put("unit", definition.getUnit());
            item.put("byteOffset", definition.getByteOffset());
            item.put("bitOffset", definition.getBitOffset());
            item.put("dataType", definition.getDataType());
            item.put("formula", definition.getRawFormula());
            details.put(paramCode, item);
        }
        row.put("_PARAMS", details);
    }

    private void copyParsedMetadata(Map<String, Object> source,
                                    Map<String, Object> target,
                                    String sourceField,
                                    String targetField) {
        Object value = source.get(sourceField);
        if (value != null) {
            target.put(targetField, value);
        }
    }

    private String buildParsedTelemetryQuery(String satellite,
                                              Instant startInstant,
                                              Instant stopInstant,
                                              int limit,
                                              Set<String> selectedParamCodes) {
        String start = DateTimeFormatter.ISO_INSTANT.format(startInstant);
        String stop = DateTimeFormatter.ISO_INSTANT.format(stopInstant);
        StringBuilder flux = new StringBuilder();
        flux.append("from(bucket: \"").append(toParsedBucket(satellite)).append("\")\n")
                .append("  |> range(start: ").append(start).append(", stop: ").append(stop).append(")\n")
                .append("  |> filter(fn: (r) => r[\"_measurement\"] == \"")
                .append(PARSED_MEASUREMENT).append("\")\n")
                .append("  |> filter(fn: (r) => r[\"satellite\"] == \"")
                .append(satellite).append("\")\n");

        appendParsedFieldFilter(flux, selectedParamCodes);
        flux.append("  |> pivot(rowKey: [\"_time\"], columnKey: [\"_field\"], valueColumn: \"_value\")\n")
                .append("  |> group()\n")
                .append("  |> sort(columns: [\"_time\"], desc: false)\n")
                .append("  |> limit(n: ").append(limit).append(")\n");
        return flux.toString();
    }

    private void appendParsedFieldFilter(StringBuilder flux, Set<String> selectedParamCodes) {
        if (selectedParamCodes == null || selectedParamCodes.isEmpty()) {
            return;
        }

        List<String> fieldNames = new ArrayList<>();
        for (String paramCode : selectedParamCodes) {
            if (!paramCode.matches("[A-Za-z0-9_]+")) {
                throw new IllegalArgumentException("illegal parameter code: " + paramCode);
            }
            fieldNames.add("raw_" + paramCode);
            fieldNames.add("eng_" + paramCode);
        }

        flux.append("  |> filter(fn: (r) => ");
        for (int index = 0; index < fieldNames.size(); index++) {
            if (index > 0) {
                flux.append(" or ");
            }
            flux.append("r[\"_field\"] == \"").append(fieldNames.get(index)).append("\"");
        }
        flux.append(")\n");
    }

    private String toParsedBucket(String satellite) {
        validateBucketName(satellite);
        return satellite + "_data";
    }

    /**
     * 构造 InfluxDB Flux 查询语句。
     * bucket 由前端或默认配置决定，用于支持 xw01、xw02 等多星 bucket 同时查询。
     */
    private String buildFluxQuery(String bucket, Instant startInstant, Instant stopInstant) {
        return buildFluxQuery(bucket, startInstant, stopInstant, 0);
    }

    private String buildFluxQuery(String bucket, Instant startInstant, Instant stopInstant, int limit) {
        String start = DateTimeFormatter.ISO_INSTANT.format(startInstant);
        String stop = DateTimeFormatter.ISO_INSTANT.format(stopInstant);

        StringBuilder flux = new StringBuilder();

        flux.append("from(bucket: \"").append(bucket).append("\")\n")
                .append("  |> range(start: ").append(start).append(", stop: ").append(stop).append(")\n")
                .append("  |> filter(fn: (r) => r[\"_measurement\"] == \"").append(MEASUREMENT).append("\")\n")
                .append("  |> filter(fn: (r) => r[\"_field\"] == \"").append(FIELD_FRAME_HEX).append("\")\n");

        if (FILTER_FRAME_TYPE) {
            flux.append("  |> filter(fn: (r) => r[\"frame_type\"] == \"")
                    .append(FRAME_TYPE_VALUE)
                    .append("\")\n");
        }

        if (FILTER_O2) {
            flux.append("  |> filter(fn: (r) => r[\"satellite\"] == \"O2\")\n");
        }

        // 当前解码仅使用帧十六进制内容与记录时间，裁剪无关列可以降低查询结果体积。
        flux.append("  |> keep(columns: [\"_time\", \"_value\"])\n");
        if (limit > 0) {
            flux.append("  |> group()\n")
                    .append("  |> sort(columns: [\"_time\"], desc: false)\n")
                    .append("  |> limit(n: ").append(limit).append(")\n");
        } else {
            flux.append("  |> sort(columns: [\"_time\"], desc: false)\n");
        }

        return flux.toString();
    }

    /**
     * 启动初始化阶段使用的解码逻辑。
     * 这里只统计和打印当天已有数据，不主动推送到 WebSocket 前端缓存。
     */
    private int decodeFluxTablesOnly(String bucket, List<FluxTable> tables) {
        if (tables == null || tables.isEmpty()) {
            return 0;
        }

        int count = 0;

        for (FluxTable table : tables) {
            for (FluxRecord record : table.getRecords()) {
                Object value = record.getValue();

                if (value == null) {
                    continue;
                }

                String frameHex = value.toString().trim();

                if (frameHex.isEmpty()) {
                    continue;
                }

                try {
                    Map<String, Object> decoded = intelligentDecoder.processHexPacket(frameHex);

                    if (decoded != null) {
                        decoded.put("_TIME", record.getTime() != null ? record.getTime().toString() : null);
                        decoded.put("Satellite", bucket);
                        count++;

                        System.out.println("Startup telemetry decoded: time="
                                + record.getTime()
                                + ", Satellite="
                                + bucket
                                + ", APID="
                                + decoded.get("_APID"));
                    } else {
                        System.out.println("Startup telemetry decoder returned null: time="
                                + record.getTime()
                                + ", hexStart="
                                + frameHex.substring(0, Math.min(16, frameHex.length())));
                    }

                } catch (Exception e) {
                    System.err.println("Startup decode error: bucket="
                            + bucket
                            + ", time="
                            + record.getTime()
                            + ", error="
                            + e.getMessage());
                }
            }
        }

        return count;
    }

    private int normalizeLimit(Integer limit, int defaultLimit, int maxLimit) {
        if (limit == null) {
            return defaultLimit;
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        return Math.min(limit, maxLimit);
    }

    private Set<String> parseParamCodes(String paramCodes) {
        if (paramCodes == null || paramCodes.trim().isEmpty()) {
            return Collections.emptySet();
        }
        return Arrays.stream(paramCodes.split(","))
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<String> normalizeBucketsOrDefault(List<String> buckets) {
        Set<String> normalized = normalizeBuckets(buckets);
        return normalized.isEmpty() ? Collections.singleton(BUCKET) : normalized;
    }

    private Map<String, List<TelemetryExcelExportRequest.TelemetryExportItem>> groupExportItemsByApid(
            List<TelemetryExcelExportRequest.TelemetryExportItem> items) {
        Map<String, List<TelemetryExcelExportRequest.TelemetryExportItem>> result = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>();
        for (TelemetryExcelExportRequest.TelemetryExportItem item : items) {
            if (item == null || item.getApid() == null || item.getParamCode() == null) {
                continue;
            }
            String apid = item.getApid().trim().toUpperCase();
            String paramCode = item.getParamCode().trim();
            if (apid.isEmpty() || paramCode.isEmpty() || !keys.add(apid + "::" + paramCode)) {
                continue;
            }
            item.setApid(apid);
            item.setParamCode(paramCode);
            result.computeIfAbsent(apid, key -> new ArrayList<>()).add(item);
        }
        return result;
    }

    private List<Set<String>> partitionParamCodes(Set<String> paramCodes) {
        List<Set<String>> batches = new ArrayList<>();
        Set<String> currentBatch = new LinkedHashSet<>();
        for (String paramCode : paramCodes) {
            currentBatch.add(paramCode);
            if (currentBatch.size() == MAX_EXPORT_PARAM_CODES_PER_QUERY) {
                batches.add(currentBatch);
                currentBatch = new LinkedHashSet<>();
            }
        }
        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }
        return batches;
    }

    /**
     * 多批查询会返回同一帧的不同参数列；按卫星、APID 和时间合并，确保 Excel 中仍是一帧一行。
     */
    private void mergeExportRows(Map<String, Map<String, Object>> rowsByFrame,
                                 List<Map<String, Object>> rows) {
        for (Map<String, Object> source : rows) {
            String frameKey = String.valueOf(source.get("Satellite"))
                    + "|" + String.valueOf(source.get("_APID"))
                    + "|" + String.valueOf(source.get("_TIME"));
            rowsByFrame.computeIfAbsent(frameKey, key -> new LinkedHashMap<>()).putAll(source);
        }
    }

    private int writeExportHeader(Sheet sheet, List<TelemetryExcelExportRequest.TelemetryExportItem> items) {
        Row header = sheet.createRow(0);
        String[] fixedHeaders = {"Time", "Satellite", "APID"};
        for (int index = 0; index < fixedHeaders.length; index++) {
            header.createCell(index).setCellValue(fixedHeaders[index]);
        }
        for (int index = 0; index < items.size(); index++) {
            TelemetryExcelExportRequest.TelemetryExportItem item = items.get(index);
            String label = item.getParamCode();
            if (item.getParamName() != null && !item.getParamName().trim().isEmpty()) {
                label += " - " + item.getParamName().trim();
            }
            if (item.getUnit() != null && !item.getUnit().trim().isEmpty()) {
                label += " (" + item.getUnit().trim() + ")";
            }
            header.createCell(index + fixedHeaders.length).setCellValue(label);
        }
        return 1;
    }

    private void writeParsedExportRows(List<Map<String, Object>> rows,
                                       Map<String, List<TelemetryExcelExportRequest.TelemetryExportItem>> itemsByApid,
                                       Map<String, Sheet> sheets,
                                       Map<String, Integer> rowIndexes) {
        for (Map<String, Object> source : rows) {
            Object apidValue = source.get("_APID");
            if (apidValue == null) {
                continue;
            }
            String apid = apidValue.toString();
            List<TelemetryExcelExportRequest.TelemetryExportItem> items = itemsByApid.get(apid);
            if (items == null) {
                continue;
            }
            Row row = sheets.get(apid).createRow(rowIndexes.get(apid));
            rowIndexes.put(apid, rowIndexes.get(apid) + 1);
            writeCellValue(row.createCell(0), source.get("_TIME"));
            writeCellValue(row.createCell(1), source.get("Satellite"));
            writeCellValue(row.createCell(2), apid);
            for (int index = 0; index < items.size(); index++) {
                writeCellValue(row.createCell(index + 3), source.get(items.get(index).getParamCode()));
            }
        }
    }

    private void writeCellValue(Cell cell, Object value) {
        if (value == null) {
            cell.setBlank();
        } else if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else if (value instanceof Boolean bool) {
            cell.setCellValue(bool);
        } else {
            cell.setCellValue(value.toString());
        }
    }

    private String toSheetName(String apid) {
        return apid.replaceAll("[\\\\/:*?\"<>|]", "_").substring(0, Math.min(apid.length(), 31));
    }

    /**
     * 解析前端 datetime-local 或 ISO 时间字符串。
     * 支持 2026-05-08T00:00、2026-05-08T00:00:00、2026-05-08T00:00:00Z。
     */
    private Instant parseFrontendTime(String time) {
        if (time == null || time.trim().isEmpty()) {
            throw new IllegalArgumentException("time must not be empty");
        }

        String t = time.trim();

        if (t.endsWith("Z")) {
            return Instant.parse(t);
        }

        LocalDateTime localDateTime = LocalDateTime.parse(t);
        return localDateTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    /**
     * 获取实时 bucket 的线程安全快照。
     * 当集合为空时回退到默认 BUCKET，避免后台轮询没有查询目标。
     */
    private Set<String> snapshotRealtimeBuckets() {
        return new LinkedHashSet<>(realtimeBuckets);
    }

    private Set<String> snapshotParsingBuckets() {
        if (parsingBuckets.isEmpty()) {
            return Collections.singleton(BUCKET);
        }
        return new LinkedHashSet<>(parsingBuckets);
    }

    /**
     * 解析历史查询传入的 buckets 参数。
     * 如果前端未传 bucket，则返回默认 BUCKET。
     */
    private Set<String> parseBucketsOrDefault(String buckets) {
        Set<String> parsed = parseBuckets(buckets);
        if (parsed.isEmpty()) {
            return Collections.singleton(BUCKET);
        }
        return parsed;
    }

    /**
     * 将逗号分隔的 bucket 字符串解析为有序且去重的集合。
     */
    private Set<String> parseBuckets(String buckets) {
        if (buckets == null || buckets.trim().isEmpty()) {
            return Collections.emptySet();
        }

        return normalizeBuckets(Arrays.asList(buckets.split(",")));
    }

    /**
     * 规范化 bucket 列表：去掉空值、裁剪空格、校验名称，并保持前端传入顺序。
     */
    private Set<String> normalizeBuckets(List<String> buckets) {
        if (buckets == null) {
            return Collections.emptySet();
        }

        return buckets.stream()
                .map(bucket -> bucket == null ? "" : bucket.trim())
                .filter(bucket -> !bucket.isEmpty())
                .peek(this::validateBucketName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * 校验 bucket 名称，只允许字母、数字、下划线和中划线，防止拼接 Flux 时出现非法输入。
     */
    private void validateBucketName(String bucket) {
        if (!bucket.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("illegal bucket name: " + bucket);
        }
    }
}
