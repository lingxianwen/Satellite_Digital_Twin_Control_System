package org.example.satellite.config;

import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    @Autowired
    private TelemetryWebSocketHandler telemetryWebSocketHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(telemetryWebSocketHandler, "/ws/telemetry")
                .addInterceptors(new HttpSessionHandshakeInterceptor() {
                    @Override
                    public boolean beforeHandshake(org.springframework.http.server.ServerHttpRequest request,
                                                   org.springframework.http.server.ServerHttpResponse response,
                                                   org.springframework.web.socket.WebSocketHandler handler,
                                                   java.util.Map<String, Object> attributes) {
                        if (request instanceof ServletServerHttpRequest servlet) {
                            var http = servlet.getServletRequest();
                            String origin = http.getHeader("Origin");
                            var session = http.getSession(false);
                            String base = http.getRequestURL().toString().replaceFirst("/ws/telemetry$", "");
                            if (session != null && base.equals(origin)) attributes.put("commandSession", session);
                        }
                        return true;
                    }
                })
                .setAllowedOrigins("*"); // 允许跨域
    }

    /**
     * 【高吞吐量优化配置】
     * 针对仿真平台高频数据传输，大幅增加缓冲区和超时时间
     */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();

        // 1. 文本/二进制缓冲区：从默认 8KB 提升到 1MB (应对瞬时大数据)
        container.setMaxTextMessageBufferSize(1024 * 1024);
        container.setMaxBinaryMessageBufferSize(1024 * 1024);

        // 2. 异步发送超时：从默认值提升到 60秒 (允许网络短暂拥堵)
        container.setAsyncSendTimeout(60000L);

        // 3. 会话空闲时间：设置为 30分钟
        container.setMaxSessionIdleTimeout(30 * 60 * 1000L);

        return container;
    }
}
