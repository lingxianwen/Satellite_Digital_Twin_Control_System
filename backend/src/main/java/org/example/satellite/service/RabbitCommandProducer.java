package org.example.satellite.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.example.satellite.config.RabbitMqConfig;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import static jakarta.xml.bind.DatatypeConverter.parseHexBinary;

@Service
@RequiredArgsConstructor
public class RabbitCommandProducer {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

//    /**
//     * 将遥控指令发送到目标卫星对应的 RabbitMQ 路由。
//     * exchange 固定为 xw，routing key 根据 satelliteName 在后端白名单中解析。
//     */
//    public void sendTelecommand(String message,
//                                RabbitMqConfig.SatelliteRabbitRoute route) {
//        try {
//            String json = objectMapper.writeValueAsString(message);
//
////            JsonNode root = objectMapper.readTree(json);
////            String finalHex = root.path("finalHex").asText();
////
////            if (finalHex == null || finalHex.isBlank()) {
////                throw new RuntimeException("finalHex为空，无法发送到RabbitMQ");
////            }
//
//            rabbitTemplate.convertAndSend(
//                    route.getExchangeName(),
//                    route.getRoutingKey(),
//                    json
//            );
//
//            System.out.println("[RabbitMQ] 遥控指令已发送: exchange="
//                    + route.getExchangeName()
//                    + ", routingKey="
//                    + route.getRoutingKey()
//                    + ", queue="
//                    + route.getQueueName()
//                    + ", finalHex="
//                    + message);
//        } catch (Exception e) {
//            throw new RuntimeException("RabbitMQ发送遥控指令失败: " + e.getMessage(), e);
//        }
//    }

    /**
     * 将遥控指令发送到目标卫星对应的 RabbitMQ 路由。
     * exchange 固定为 xw，routing key 根据 satelliteName 在后端白名单中解析。
     */
    public void sendTelecommand(String message,
                                RabbitMqConfig.SatelliteRabbitRoute route) {
        String hex = message;
        byte[] body = parseHexBinary (hex);
        try {
            // 直接发送原始字符串，避免被序列化成 JSON 格式（额外加上双引号）
            rabbitTemplate.convertAndSend(
                    route.getExchangeName(),
                    route.getRoutingKey(),
                    body   // 直接发送原始的十六进制字符串
            );

            System.out.println("[RabbitMQ] 遥控指令已发送: exchange="
                    + route.getExchangeName()
                    + ", routingKey="
                    + route.getRoutingKey()
                    + ", queue="
                    + route.getQueueName()
                    + ", hex="
                    + body);
        } catch (Exception e) {
            throw new RuntimeException("RabbitMQ发送遥控指令失败: " + e.getMessage(), e);
        }
    }


}
