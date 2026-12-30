package org.example.satellite.telemetry.controller;


import org.example.satellite.telemetry.pojo.OrbitDynamics;
import org.example.satellite.telemetry.server.InfluxDBService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cesium")
// 【重要】允许所有来源访问（解决跨域问题），否则前端会报错
@CrossOrigin(origins = "*")
public class CesiumVisController {

    @Autowired
    private InfluxDBService influxService;

    // 接口：获取卫星最新状态
    // 访问地址：http://localhost:8080/api/cesium/monitor/latest?satId=SAT_TIANHE
    @GetMapping("/monitor/latest")
    public OrbitDynamics getSatelliteStatus(@RequestParam String satId) {
        System.out.println("收到前端请求，正在查询卫星: " + satId);
        return influxService.getLatestPosition(satId);
    }
}