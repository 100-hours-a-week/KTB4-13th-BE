package com.book.common.config.web;

import org.springframework.boot.tomcat.autoconfigure.TomcatVirtualThreadsWebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TomcatConfig {
    @Bean
    TomcatVirtualThreadsWebServerFactoryCustomizer tomcatVirtualThreads() {
        return new TomcatVirtualThreadsWebServerFactoryCustomizer();
    }
}
