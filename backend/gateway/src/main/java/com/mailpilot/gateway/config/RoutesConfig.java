package com.mailpilot.gateway.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Routes come from {@code mailpilot.gateway.routes}, one entry per service. Paths are passed through
 * unchanged: services own their full {@code /api/v1/...} paths (ADR 0004).
 */
@Configuration(proxyBeanMethods = false)
public class RoutesConfig {

    @Bean
    public RouteLocator mailpilotRoutes(RouteLocatorBuilder builder, GatewayProperties props) {
        RouteLocatorBuilder.Builder routes = builder.routes();
        props.routes()
                .forEach((name, route) -> routes.route(name, r -> r.path(route.pathPrefix(), route.pathPrefix() + "/**")
                        .uri(route.uri())));
        return routes.build();
    }
}
