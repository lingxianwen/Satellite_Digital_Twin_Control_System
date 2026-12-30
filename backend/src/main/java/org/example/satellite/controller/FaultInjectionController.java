package org.example.satellite.controller;

import lombok.RequiredArgsConstructor;
import org.example.satellite.config.RabbitMqConfig;
import org.example.satellite.dto.FaultInjectionRequest;
import org.example.satellite.service.FaultInjectionService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.MediaType;

import java.util.Map;

@RestController
@RequestMapping("/api/fault-injection")
@RequiredArgsConstructor
@CrossOrigin
public class FaultInjectionController {

    private final FaultInjectionService faultInjectionService;

    @GetMapping("/rabbit/route")
    public RabbitMqConfig.SatelliteRabbitRoute rabbitRoute() {
        return RabbitMqConfig.faultRoute();
    }

    @PostMapping(value = "/execute", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> execute(@RequestBody FaultInjectionRequest request) {
        return faultInjectionService.execute(request);
    }

    @PostMapping(value = "/execute", consumes = MediaType.TEXT_PLAIN_VALUE)
    public Map<String, Object> executeRawHex(@RequestBody String rawHex) {
        return faultInjectionService.executeRawHex(rawHex);
    }
}
