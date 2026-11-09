package com.yowyob.platform.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.test.context.ActiveProfiles;

class ApiGatewayApplicationTests {

    private static Map<String, String> routeTargets(RouteLocator routeLocator) {
        List<Route> routes = routeLocator.getRoutes().collectList().block();
        assertThat(routes).isNotNull();
        return routes.stream().collect(Collectors.toMap(Route::getId, r -> r.getUri().toString()));
    }

    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = "EUREKA_ENABLED=false")
    class DefaultProfile {

        @Autowired
        private RouteLocator routeLocator;

        @Test
        void fleetRoutesTargetTheRegistry() {
            assertThat(routeTargets(routeLocator))
                    .containsEntry("fleet-api", "lb://fleet-service")
                    .containsEntry("fleet-api-docs", "lb://fleet-service")
                    .containsEntry("fleet-health", "lb://fleet-service");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    @ActiveProfiles("local-static")
    class LocalStaticProfile {

        @Autowired
        private RouteLocator routeLocator;

        @Test
        void fleetRoutesTargetTheStaticUrl() {
            assertThat(routeTargets(routeLocator))
                    .containsEntry("fleet-api", "http://localhost:8081")
                    .containsEntry("fleet-api-docs", "http://localhost:8081")
                    .containsEntry("fleet-health", "http://localhost:8081");
        }
    }
}
