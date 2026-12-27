package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.warmup.enabled=true",
        "app.warmup.total-requests=14",
        "app.warmup.concurrency=2",
        "app.warmup.max-duration=10s",
        "app.warmup.request-timeout=2s"
    })
@ActiveProfiles("test")
@Tag("integration")
class AppWarmupIntegrationTest {
    @LocalServerPort
    private int port;

    @Autowired
    private AppWarmupHealthIndicator healthIndicator;

    @Autowired
    private ApplicationAvailability availability;

    @Test
    void 웜업이_완료된_후_헬스와_레디니스_프로브가_200_UP을_반환한다() {
        assertThat(healthIndicator.isCompleted()).isTrue();
        assertThat(availability.getReadinessState()).isEqualTo(ReadinessState.ACCEPTING_TRAFFIC);

        final RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
        final ResponseEntity<String> healthResponse = client.get().uri("/actuator/health").retrieve().toEntity(String.class);
        final ResponseEntity<String> readinessResponse =
            client.get().uri("/actuator/health/readiness").retrieve().toEntity(String.class);
        final ResponseEntity<String> metricsResponse = client.get().uri("/actuator/prometheus").retrieve().toEntity(String.class);

        assertThat(healthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResponse.getBody()).contains("\"status\":\"UP\"");
        assertThat(readinessResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(readinessResponse.getBody()).contains("\"status\":\"UP\"");
        assertThat(metricsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(metricsResponse.getBody())
            .contains("uri=\"/api/v1/categories\"")
            .contains("uri=\"/api/v1/items\"")
            .contains("uri=\"/api/v1/coupons\"")
            .contains("uri=\"/api/v1/reviews/count\"");
    }
}
