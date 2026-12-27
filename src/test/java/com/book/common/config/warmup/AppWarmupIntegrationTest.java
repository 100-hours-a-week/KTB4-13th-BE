package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpRequest;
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
@Import(AppWarmupIntegrationTest.ProbeStatusRecorderConfig.class)
@ActiveProfiles("test")
@Tag("integration")
class AppWarmupIntegrationTest {
    @LocalServerPort
    private int port;

    @Autowired
    private ProbeStatusRecorder probeStatusRecorder;

    @Test
    void 웜업_중에는_503을_반환하고_완료_후_프로브_200과_웜업_성공_메트릭을_기록한다() {
        assertThat(probeStatusRecorder.healthStatusDuringStartup()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(probeStatusRecorder.readinessStatusDuringStartup()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());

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
            .contains("status=\"200\",uri=\"/api/v1/categories\"")
            .contains("status=\"200\",uri=\"/api/v1/items\"")
            .contains("status=\"200\",uri=\"/api/v1/coupons\"")
            .contains("status=\"200\",uri=\"/api/v1/reviews\"")
            .contains("status=\"200\",uri=\"/api/v1/reviews/count\"");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeStatusRecorderConfig {
        @Bean
        ProbeStatusRecorder probeStatusRecorder(final Environment environment) {
            return new ProbeStatusRecorder(environment);
        }
    }

    static class ProbeStatusRecorder implements ApplicationRunner {
        private final Environment environment;
        private final AtomicInteger healthStatus = new AtomicInteger(-1);
        private final AtomicInteger readinessStatus = new AtomicInteger(-1);

        ProbeStatusRecorder(final Environment environment) {
            this.environment = environment;
        }

        @Override
        public void run(final ApplicationArguments args) {
            final Integer localPort = environment.getProperty("local.server.port", Integer.class);
            if (localPort == null) {
                return;
            }
            final RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + localPort).build();
            healthStatus.set(fetchStatus(client, "/actuator/health"));
            readinessStatus.set(fetchStatus(client, "/actuator/health/readiness"));
        }

        int healthStatusDuringStartup() {
            return healthStatus.get();
        }

        int readinessStatusDuringStartup() {
            return readinessStatus.get();
        }

        private int fetchStatus(final RestClient client, final String path) {
            return client.get().uri(path).exchangeForRequiredValue(
                (final HttpRequest request, final RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) -> response
                    .getStatusCode()
                    .value());
        }
    }
}
