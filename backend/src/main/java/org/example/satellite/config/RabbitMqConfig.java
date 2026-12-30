package org.example.satellite.config;


import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
public class RabbitMqConfig {

    /**
     * 遥控指令 direct 类型交换机名称。
     * 前端选择卫星后，后端会使用卫星名作为 routing key 发送到对应队列。
     */
    public static final String TELECOMMAND_EXCHANGE = "xw";

    public static final String XW01_ROUTING_KEY = "xw01";
    public static final String XW02_ROUTING_KEY = "xw02";
    public static final String XW03_ROUTING_KEY = "xw03";
    public static final String XW01_FAULT_ROUTING_KEY = "xw01_fault";

    public static final String XW01_QUEUE = "xw01";
    public static final String XW02_QUEUE = "xw02";
    public static final String XW03_QUEUE = "xw03";
    public static final String XW01_FAULT_QUEUE = "xw01_fault";

    private static final Map<String, SatelliteRabbitRoute> SATELLITE_ROUTE_MAP;

    static {
        Map<String, SatelliteRabbitRoute> routes = new LinkedHashMap<>();
        routes.put("xw01", new SatelliteRabbitRoute("xw01", XW01_ROUTING_KEY, XW01_QUEUE));
        routes.put("xw02", new SatelliteRabbitRoute("xw02", XW02_ROUTING_KEY, XW02_QUEUE));
        routes.put("xw03", new SatelliteRabbitRoute("xw03", XW03_ROUTING_KEY, XW03_QUEUE));
        SATELLITE_ROUTE_MAP = Collections.unmodifiableMap(routes);
    }

    @Bean
    public DirectExchange telecommandExchange() {
        return ExchangeBuilder
                .directExchange(TELECOMMAND_EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    public Queue xw01Queue() {
        return QueueBuilder
                .durable(XW01_QUEUE)
                .build();
    }

    @Bean
    public Queue xw02Queue() {
        return QueueBuilder
                .durable(XW02_QUEUE)
                .build();
    }

    @Bean
    public Queue xw03Queue() {
        return QueueBuilder
                .durable(XW03_QUEUE)
                .build();
    }

    @Bean
    public Queue xw01FaultQueue() {
        return QueueBuilder
                .durable(XW01_FAULT_QUEUE)
                .build();
    }

    @Bean
    public Binding xw01Binding() {
        return BindingBuilder
                .bind(xw01Queue())
                .to(telecommandExchange())
                .with(XW01_ROUTING_KEY);
    }

    @Bean
    public Binding xw02Binding() {
        return BindingBuilder
                .bind(xw02Queue())
                .to(telecommandExchange())
                .with(XW02_ROUTING_KEY);
    }

    @Bean
    public Binding xw03Binding() {
        return BindingBuilder
                .bind(xw03Queue())
                .to(telecommandExchange())
                .with(XW03_ROUTING_KEY);
    }

    @Bean
    public Binding xw01FaultBinding() {
        return BindingBuilder
                .bind(xw01FaultQueue())
                .to(telecommandExchange())
                .with(XW01_FAULT_ROUTING_KEY);
    }

    public static SatelliteRabbitRoute faultRoute() {
        return new SatelliteRabbitRoute("xw01_fault", XW01_FAULT_ROUTING_KEY, XW01_FAULT_QUEUE);
    }

    /**
     * 根据前端传入的卫星名解析 RabbitMQ 路由。
     * 只允许发送到后端白名单中配置过的卫星队列。
     */
    public static SatelliteRabbitRoute resolveRoute(String satelliteName) {
        if (satelliteName == null || satelliteName.trim().isEmpty()) {
            throw new IllegalArgumentException("目标卫星不能为空");
        }

        SatelliteRabbitRoute route = SATELLITE_ROUTE_MAP.get(satelliteName.trim().toLowerCase());
        if (route == null) {
            throw new IllegalArgumentException("未配置目标卫星的RabbitMQ路由: " + satelliteName);
        }

        return route;
    }

    /**
     * 返回可选卫星路由配置，供接口或调试使用。
     */
    public static Map<String, SatelliteRabbitRoute> satelliteRoutes() {
        return SATELLITE_ROUTE_MAP;
    }

    public static class SatelliteRabbitRoute {
        private final String satelliteName;
        private final String routingKey;
        private final String queueName;

        public SatelliteRabbitRoute(String satelliteName, String routingKey, String queueName) {
            this.satelliteName = satelliteName;
            this.routingKey = routingKey;
            this.queueName = queueName;
        }

        public String getSatelliteName() {
            return satelliteName;
        }

        public String getExchangeName() {
            return TELECOMMAND_EXCHANGE;
        }

        public String getRoutingKey() {
            return routingKey;
        }

        public String getQueueName() {
            return queueName;
        }
    }
}
