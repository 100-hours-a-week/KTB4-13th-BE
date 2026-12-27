package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.health.contributor.Status;

class AppWarmupRunnerTest {
    @Test
    void 설정된_경로를_라운드로빈으로_요청한_뒤_헬스_상태를_UP으로_전환한다() throws Exception {
        final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
        final AppWarmupHealthIndicator healthIndicator = new AppWarmupHealthIndicator();
        final AtomicInteger outOfServiceObservations = new AtomicInteger(0);
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            if (healthIndicator.health().getStatus().equals(Status.OUT_OF_SERVICE)) {
                outOfServiceObservations.incrementAndGet();
            }
            hits.computeIfAbsent(exchange.getRequestURI().toString(), (final String key) -> new AtomicInteger()).incrementAndGet();
            writeResponse(exchange, 200, "{\"success\":true}");
        });

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                true,
                12,
                3,
                Duration.ofSeconds(5),
                Duration.ofSeconds(1),
                List.of("/api/v1/categories", "/api/v1/items?limit=20"));
            final AppWarmupRunner runner = new AppWarmupRunner(properties, healthIndicator);

            assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);

            runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(outOfServiceObservations.get()).isEqualTo(12);
            assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.UP);
            assertThat(hits.get("/api/v1/categories").get()).isEqualTo(6);
            assertThat(hits.get("/api/v1/items?limit=20").get()).isEqualTo(6);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 웜업_대상에서_오류_응답이나_연결_실패가_발생해도_기동을_막지_않는다() throws Exception {
        final AtomicInteger requestCount = new AtomicInteger(0);
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            requestCount.incrementAndGet();
            if (exchange.getRequestURI().getPath().endsWith("/fail")) {
                writeResponse(exchange, 500, "error");
                return;
            }
            writeResponse(exchange, 404, "not found");
        });

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                true,
                6,
                2,
                Duration.ofSeconds(5),
                Duration.ofSeconds(1),
                List.of("/fail", "/missing"));
            final AppWarmupHealthIndicator healthIndicator = new AppWarmupHealthIndicator();
            final AppWarmupRunner runner = new AppWarmupRunner(properties, healthIndicator);

            runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(requestCount.get()).isEqualTo(6);
            assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.UP);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 최대_소요_시간을_초과하면_남은_요청을_중단하고_완료로_전환한다() throws Exception {
        final CountDownLatch releaseSlowHandler = new CountDownLatch(1);
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            try {
                releaseSlowHandler.await(3, TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            writeResponse(exchange, 200, "ok");
        });

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                true,
                50,
                2,
                Duration.ofMillis(200),
                Duration.ofSeconds(2),
                List.of("/slow"));
            final AppWarmupHealthIndicator healthIndicator = new AppWarmupHealthIndicator();
            final AppWarmupRunner runner = new AppWarmupRunner(properties, healthIndicator);

            final long startNanos = System.nanoTime();
            runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort());
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.UP);
            assertThat(elapsedMs).isLessThan(1500L);
        } finally {
            releaseSlowHandler.countDown();
            server.stop(0);
        }
    }

    @Test
    void 내장_HTTP_포트가_없으면_요청을_보내지_않고_완료로_전환한다() {
        final AppWarmupProperties properties = new AppWarmupProperties(
            true,
            10,
            2,
            Duration.ofSeconds(5),
            Duration.ofSeconds(1),
            List.of("/api/v1/categories"));
        final AppWarmupHealthIndicator healthIndicator = new AppWarmupHealthIndicator();
        final AppWarmupRunner runner = new AppWarmupRunner(properties, healthIndicator);

        runner.run(new DefaultApplicationArguments());

        assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.UP);
    }

    private HttpServer startServer(final HttpHandler handler) throws IOException {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        return server;
    }

    private void writeResponse(final HttpExchange exchange, final int statusCode, final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
