package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

class AppWarmupRunnerTest {
    @Test
    void 설정된_경로를_라운드로빈으로_요청한다() throws Exception {
        final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            hits.computeIfAbsent(exchange.getRequestURI().toString(), (final String key) -> new AtomicInteger()).incrementAndGet();
            writeResponse(exchange, 200, "{\"success\":true}");
        }, null);

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                12,
                3,
                Duration.ofSeconds(5),
                Duration.ofSeconds(1),
                List.of("/api/v1/categories", "/api/v1/items?limit=20"));
            final AppWarmupRunner runner = new AppWarmupRunner(properties, new MockEnvironment());

            runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(hits.get("/api/v1/categories").get()).isEqualTo(6);
            assertThat(hits.get("/api/v1/items?limit=20").get()).isEqualTo(6);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 오류_응답이나_리다이렉트가_발생해도_기동을_막지_않고_리다이렉트를_따라가지_않는다() throws Exception {
        final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            final String path = exchange.getRequestURI().getPath();
            hits.computeIfAbsent(path, (final String key) -> new AtomicInteger()).incrementAndGet();
            if (path.endsWith("/redirect")) {
                exchange.getResponseHeaders().add("Location", "/external-target");
                writeResponse(exchange, 302, "");
                return;
            }
            if (path.endsWith("/fail")) {
                writeResponse(exchange, 500, "error");
                return;
            }
            writeResponse(exchange, 404, "not found");
        }, null);

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                6,
                2,
                Duration.ofSeconds(5),
                Duration.ofSeconds(1),
                List.of("/fail", "/missing", "/redirect"));
            final AppWarmupRunner runner = new AppWarmupRunner(properties, new MockEnvironment());

            assertThatCode(() -> runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort()))
                .doesNotThrowAnyException();

            assertThat(hits.get("/fail").get()).isEqualTo(2);
            assertThat(hits.get("/missing").get()).isEqualTo(2);
            assertThat(hits.get("/redirect").get()).isEqualTo(2);
            assertThat(hits).doesNotContainKey("/external-target");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 최대_소요_시간을_초과하면_남은_요청을_중단하고_반환한다() throws Exception {
        final CountDownLatch releaseSlowHandler = new CountDownLatch(1);
        final ExecutorService serverExecutor = Executors.newFixedThreadPool(2);
        final HttpServer server = startServer((final HttpExchange exchange) -> {
            try {
                releaseSlowHandler.await(3, TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            writeResponse(exchange, 200, "ok");
        }, serverExecutor);

        try {
            final AppWarmupProperties properties = new AppWarmupProperties(
                50,
                2,
                Duration.ofMillis(200),
                Duration.ofSeconds(2),
                List.of("/slow"));
            final AppWarmupRunner runner = new AppWarmupRunner(properties, new MockEnvironment());

            final long startNanos = System.nanoTime();
            runner.executeWarmup("http://127.0.0.1:" + server.getAddress().getPort());
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            assertThat(elapsedMs).isLessThan(1500L);
        } finally {
            releaseSlowHandler.countDown();
            server.stop(0);
            serverExecutor.shutdownNow();
        }
    }

    @Test
    void 내장_HTTP_포트가_없으면_예외_없이_건너뛴다() {
        final AppWarmupProperties properties = new AppWarmupProperties(
            10,
            2,
            Duration.ofSeconds(5),
            Duration.ofSeconds(1),
            List.of("/api/v1/categories"));
        final AppWarmupRunner runner = new AppWarmupRunner(properties, new MockEnvironment());

        assertThatCode(() -> runner.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
    }

    private HttpServer startServer(final HttpHandler handler, final ExecutorService executor) throws IOException {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        if (executor != null) {
            server.setExecutor(executor);
        }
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
