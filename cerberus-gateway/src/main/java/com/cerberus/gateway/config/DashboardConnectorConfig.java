package com.cerberus.gateway.config;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DashboardConnectorConfig {

    @Value("${cerberus.dashboard.port:8080}")
    private int dashboardPort;

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> dashboardConnector() {
        return factory -> factory.addAdditionalTomcatConnectors(createDashboardConnector());
    }

    private Connector createDashboardConnector() {
        Connector connector = new Connector();
        connector.setPort(dashboardPort);
        connector.setSecure(false);
        connector.setScheme("http");
        return connector;
    }
}
