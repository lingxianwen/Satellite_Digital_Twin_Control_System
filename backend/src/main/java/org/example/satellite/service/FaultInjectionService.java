package org.example.satellite.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.example.satellite.config.RabbitMqConfig;
import org.example.satellite.dto.FaultInjectionRequest;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static jakarta.xml.bind.DatatypeConverter.parseHexBinary;

@Service
@RequiredArgsConstructor
public class FaultInjectionService {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    private static final Map<String, FaultFileSpec> FAULT_FILES = buildFaultFiles();

    public Map<String, Object> executeRawHex(String rawHex) {
        String hex = cleanAndValidateHex(rawHex);
        RabbitMqConfig.SatelliteRabbitRoute route = RabbitMqConfig.faultRoute();

        try {
            byte[] body = parseHexBinary(hex);
            rabbitTemplate.convertAndSend(
                    route.getExchangeName(),
                    route.getRoutingKey(),
                    body,
                    message -> {
                        MessageProperties properties = message.getMessageProperties();
                        properties.setContentType(MessageProperties.CONTENT_TYPE_BYTES);
                        properties.setContentEncoding("binary");
                        properties.setHeader("payloadType", "fault-injection-hex");
                        properties.setHeader("hexLength", hex.length());
                        return message;
                    }
            );

            System.out.println("[RabbitMQ] 故障注入HEX已发送: exchange="
                    + route.getExchangeName()
                    + ", routingKey="
                    + route.getRoutingKey()
                    + ", queue="
                    + route.getQueueName()
                    + ", hex="
                    + hex);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "故障注入HEX已发送到RabbitMQ");
            result.put("exchange", route.getExchangeName());
            result.put("routingKey", route.getRoutingKey());
            result.put("queueName", route.getQueueName());
            result.put("hex", hex);
            result.put("byteLength", body.length);
            return result;
        } catch (Exception e) {
            throw new RuntimeException("RabbitMQ发送故障注入HEX失败: " + e.getMessage(), e);
        }
    }

    public Map<String, Object> execute(FaultInjectionRequest request) {
        validateRequest(request);

        RabbitMqConfig.SatelliteRabbitRoute route = RabbitMqConfig.faultRoute();

        try {
            String json = objectMapper.writeValueAsString(request);
            rabbitTemplate.convertAndSend(
                    route.getExchangeName(),
                    route.getRoutingKey(),
                    json.getBytes(StandardCharsets.UTF_8),
                    message -> {
                        MessageProperties properties = message.getMessageProperties();
                        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                        properties.setContentEncoding(StandardCharsets.UTF_8.name());
                        properties.setHeader("system", request.getSystem());
                        properties.setHeader("fileName", request.getFileName());
                        properties.setHeader("caseName", request.getCaseName());
                        return message;
                    }
            );

            System.out.println("[RabbitMQ] 故障注入已发送: exchange="
                    + route.getExchangeName()
                    + ", routingKey="
                    + route.getRoutingKey()
                    + ", queue="
                    + route.getQueueName()
                    + ", body="
                    + json);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "故障注入请求已发送到RabbitMQ");
            result.put("exchange", route.getExchangeName());
            result.put("routingKey", route.getRoutingKey());
            result.put("queueName", route.getQueueName());
            result.put("payload", request);
            return result;
        } catch (Exception e) {
            throw new RuntimeException("RabbitMQ发送故障注入失败: " + e.getMessage(), e);
        }
    }

    private void validateRequest(FaultInjectionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("故障注入请求不能为空");
        }

        if (!"GNC".equalsIgnoreCase(String.valueOf(request.getSystem()).trim())) {
            throw new IllegalArgumentException("system 只能为 GNC");
        }

        if (!StringUtils.hasText(request.getFileName()) || request.getFileCode() == null) {
            throw new IllegalArgumentException("注入文件不能为空");
        }

        FaultFileSpec fileSpec = FAULT_FILES.get(request.getFileName().trim());
        if (fileSpec == null || fileSpec.code != request.getFileCode()) {
            throw new IllegalArgumentException("注入文件不匹配: " + request.getFileName());
        }

        if (!StringUtils.hasText(request.getCaseName()) || request.getCaseCode() == null) {
            throw new IllegalArgumentException("故障 case 不能为空");
        }

        FaultCaseSpec caseSpec = fileSpec.cases.get(request.getCaseName().trim());
        if (caseSpec == null || caseSpec.code != request.getCaseCode()) {
            throw new IllegalArgumentException("故障 case 不匹配: " + request.getCaseName());
        }

        if (request.getParameters() == null) {
            throw new IllegalArgumentException("parameters 不能为空");
        }

        for (FaultVariableSpec variable : caseSpec.variables.values()) {
            Object raw = request.getParameters().get(variable.name);
            if (!(raw instanceof Number)) {
                throw new IllegalArgumentException("参数必须为数值: " + variable.name);
            }

            double value = ((Number) raw).doubleValue();
            if (!Double.isFinite(value) || value <= variable.min || value >= variable.max) {
                throw new IllegalArgumentException(
                        variable.name + " 必须位于 (" + variable.min + ", " + variable.max + ")"
                );
            }
        }
    }

    private String cleanAndValidateHex(String rawHex) {
        if (!StringUtils.hasText(rawHex)) {
            throw new IllegalArgumentException("故障注入HEX不能为空");
        }

        String hex = rawHex.replaceAll("\\s+", "").toUpperCase();
        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException("故障注入HEX长度必须为偶数");
        }

        if (!hex.matches("^[0-9A-F]+$")) {
            throw new IllegalArgumentException("故障注入HEX只能包含0-9和A-F");
        }

        return hex;
    }

    private static Map<String, FaultFileSpec> buildFaultFiles() {
        Map<String, FaultFileSpec> files = new LinkedHashMap<>();

        files.put("sensor_gyro", new FaultFileSpec(1)
                .addCase("case1", 1, new FaultVariableSpec("fixed_bias_degs", -5, 5))
                .addCase("case2", 2, new FaultVariableSpec("fixed_gain", 0, 1)));

        files.put("sensor_gnss", new FaultFileSpec(2)
                .addCase("case1", 1, new FaultVariableSpec("a", 0, 2))
                .addCase("case2", 2,
                        new FaultVariableSpec("b", 0, 2),
                        new FaultVariableSpec("c", 0, 2)));

        return files;
    }

    private static class FaultFileSpec {
        private final int code;
        private final Map<String, FaultCaseSpec> cases = new LinkedHashMap<>();

        private FaultFileSpec(int code) {
            this.code = code;
        }

        private FaultFileSpec addCase(String name, int code, FaultVariableSpec... variables) {
            FaultCaseSpec caseSpec = new FaultCaseSpec(code);
            for (FaultVariableSpec variable : variables) {
                caseSpec.variables.put(variable.name, variable);
            }
            cases.put(name, caseSpec);
            return this;
        }
    }

    private static class FaultCaseSpec {
        private final int code;
        private final Map<String, FaultVariableSpec> variables = new LinkedHashMap<>();

        private FaultCaseSpec(int code) {
            this.code = code;
        }
    }

    private static class FaultVariableSpec {
        private final String name;
        private final double min;
        private final double max;

        private FaultVariableSpec(String name, double min, double max) {
            this.name = name;
            this.min = min;
            this.max = max;
        }
    }
}
