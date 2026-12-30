package org.example.satellite.telemetry;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/telemetry/local")
public class LocalTelemetryController {
    private final LocalTelemetryStore store;

    public LocalTelemetryController(LocalTelemetryStore store) {
        this.store = store;
    }

    @GetMapping("/satellites")
    public List<LocalTelemetryStore.Satellite> satellites() {
        return LocalTelemetryStore.satellites();
    }

    @GetMapping("/snapshot")
    public Map<String, LocalTelemetryStore.Snapshot> snapshot(
            @RequestParam(required = false) String satellite,
            @RequestParam(defaultValue = "0") long after,
            @RequestParam(defaultValue = "60") int limit) throws SQLException, IOException {
        if (satellite != null && !LocalTelemetryStore.validSatellite(satellite) || after < 0 || limit < 1 || limit > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的卫星、游标或读取条数");
        }
        long now = System.currentTimeMillis();
        var ids = LocalTelemetryStore.satellites().stream()
                .map(LocalTelemetryStore.Satellite::id)
                .filter(id -> satellite == null || satellite.equals(id))
                .toList();
        return store.readAll(ids, after, now, limit);
    }

    @GetMapping("/stats")
    public LocalTelemetryStore.DbStats stats() throws SQLException {
        return store.stats();
    }

    @PostMapping("/benchmark")
    public LocalTelemetryStore.BenchmarkResult benchmark(
            @RequestParam(defaultValue = "10000") int samples,
            @RequestParam(defaultValue = "500") int batchSize) throws SQLException, IOException {
        return store.runBenchmark(samples, batchSize);
    }

    @GetMapping("/history")
    public LocalTelemetryStore.Snapshot history(@RequestParam String satellite,
            @RequestParam long start, @RequestParam long end) throws SQLException, IOException {
        if (!LocalTelemetryStore.validSatellite(satellite) || start < 0 || end <= start || end - start > 3_600_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "本地库按卫星查询，每次最多一小时");
        }
        return store.read(satellite, start - 1, end, 3601);
    }

    public record ExportItem(String apid, String paramCode) {}
    public record ExportRequest(String satellite, long start, long end, List<ExportItem> items) {}

    @PostMapping("/excel")
    public void excel(@RequestBody ExportRequest request, HttpServletResponse response) throws SQLException, IOException {
        if (request.items() == null || request.items().isEmpty() || request.items().size() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 1 至 64 个遥测参数");
        }
        var packets = history(request.satellite(), request.start(), request.end()).packets();
        Map<String, Set<String>> selected = request.items().stream().collect(Collectors.groupingBy(
                ExportItem::apid, Collectors.mapping(ExportItem::paramCode, Collectors.toSet())));
        SXSSFWorkbook workbook = new SXSSFWorkbook(200);
        try {
            var sheet = workbook.createSheet("遥测记录");
            var header = sheet.createRow(0);
            var titles = List.of("时间 UTC", "APID", "参数代号", "参数名称", "工程值", "单位");
            for (int col = 0; col < titles.size(); col++) {
                header.createCell(col).setCellValue(titles.get(col));
            }
            int index = 1;
            for (var packet : packets) {
                String apid = packet.path("_APID").asText();
                for (String code : selected.getOrDefault(apid, Set.of())) {
                    var param = packet.path("_PARAMS").path(code);
                    if (!param.path("value").isNumber()) continue;
                    var row = sheet.createRow(index++);
                    row.createCell(0).setCellValue(packet.path("_TIME").asText());
                    row.createCell(1).setCellValue(apid);
                    row.createCell(2).setCellValue(code);
                    row.createCell(3).setCellValue(param.path("paramName").asText());
                    row.createCell(4).setCellValue(param.path("value").asDouble());
                    row.createCell(5).setCellValue(param.path("unit").asText());
                }
            }
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setHeader("Content-Disposition", "attachment; filename=" + request.satellite() + "-telemetry.xlsx");
            workbook.write(response.getOutputStream());
        } finally {
            try { workbook.close(); } finally { workbook.dispose(); }
        }
    }
}

