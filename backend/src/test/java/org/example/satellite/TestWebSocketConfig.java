package org.example.satellite;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@TestConfiguration
public class TestWebSocketConfig {
    @Bean
    @Primary
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        // 返回一个什么都不做的 mock 对象，避免真实初始化
        return new ServletServerContainerFactoryBean() {
            @Override
            public void afterPropertiesSet() {
                // 空实现，避免检查 ServletContext
            }
        };
    }
}