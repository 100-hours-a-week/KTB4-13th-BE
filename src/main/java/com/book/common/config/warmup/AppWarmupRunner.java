package com.book.common.config.warmup;

import java.io.OutputStream;
import java.net.http.HttpClient;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 내장 웹 서버 기동 직후 트래픽 투입({@code ReadinessState.ACCEPTING_TRAFFIC}) 전에 읽기 전용 자체 HTTP 요청을 보내 JVM·스프링
 * 경로를 예열합니다.
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class AppWarmupRunner implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(AppWarmupRunner.class);

    private final AppWarmupProperties properties;
    private final Environment environment;

    @Override
    public void run(final ApplicationArguments args) {
        final Integer port = environment.getProperty("local.server.port", Integer.class);
        if (port == null || port <= 0) {
            LOGGER.info("[APP_WARMUP] 내장 HTTP 포트가 없어 웜업을 건너뜁니다.");
            return;
        }
        executeWarmup("http://127.0.0.1:" + port);
    }

    void executeWarmup(final String baseUrl) {
        final long startNanos = System.nanoTime();
        final long deadlineNanos = startNanos + properties.maxDuration().toNanos();
        final int workerCount = Math.min(properties.concurrency(), properties.totalRequests());

        final AtomicInteger issuedCount = new AtomicInteger(0);
        final AtomicInteger succeededCount = new AtomicInteger(0);
        final AtomicInteger failedCount = new AtomicInteger(0);
        final AtomicBoolean timedOut = new AtomicBoolean(false);

        final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(properties.requestTimeout())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
        final RestClient restClient = buildRestClient(baseUrl, httpClient);
        LOGGER.info("[APP_WARMUP] 웜업을 시작합니다. totalRequests={} concurrency={} paths={} maxDurationMs={}",
            properties.totalRequests(), workerCount, properties.paths().size(), properties.maxDuration().toMillis());

        final ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        try {
            final Callable<Void> workerTask = () -> {
                executeWorkerLoop(restClient, deadlineNanos, issuedCount, succeededCount, failedCount, timedOut);
                return null;
            };
            final long remainingNanos = Math.max(1L, deadlineNanos - System.nanoTime());
            final List<Future<Void>> futures = executor.invokeAll(
                Collections.nCopies(workerCount, workerTask),
                remainingNanos,
                TimeUnit.NANOSECONDS);
            inspectWorkerResults(futures, timedOut);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (final RuntimeException exception) {
            LOGGER.warn("[APP_WARMUP] 웜업 실행 중 예기치 않은 오류가 발생해 기동을 계속합니다. message={}", exception.getMessage());
        } finally {
            executor.shutdownNow();
            httpClient.shutdownNow();
            logSummary(succeededCount.get(), failedCount.get(), timedOut.get(), startNanos);
        }
    }

    private RestClient buildRestClient(final String baseUrl, final HttpClient httpClient) {
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.requestTimeout());
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    private void executeWorkerLoop(
        final RestClient restClient,
        final long deadlineNanos,
        final AtomicInteger issuedCount,
        final AtomicInteger succeededCount,
        final AtomicInteger failedCount,
        final AtomicBoolean timedOut
    ) {
        final List<String> paths = properties.paths();
        final int pathCount = paths.size();
        while (!Thread.currentThread().isInterrupted()) {
            if (System.nanoTime() >= deadlineNanos) {
                timedOut.set(true);
                return;
            }
            final int requestIndex = issuedCount.getAndIncrement();
            if (requestIndex >= properties.totalRequests()) {
                return;
            }
            sendWarmupRequest(restClient, paths.get(requestIndex % pathCount), succeededCount, failedCount);
        }
    }

    private void sendWarmupRequest(
        final RestClient restClient,
        final String path,
        final AtomicInteger succeededCount,
        final AtomicInteger failedCount
    ) {
        try {
            final boolean is2xx = restClient.get().uri(path).exchangeForRequiredValue(
                (final HttpRequest request, final RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) -> {
                    response.getBody().transferTo(OutputStream.nullOutputStream());
                    return response.getStatusCode().is2xxSuccessful();
                });
            if (is2xx) {
                succeededCount.incrementAndGet();
            } else {
                failedCount.incrementAndGet();
            }
        } catch (final RuntimeException exception) {
            failedCount.incrementAndGet();
        }
    }

    private void inspectWorkerResults(final List<Future<Void>> futures, final AtomicBoolean timedOut) {
        for (final Future<Void> future : futures) {
            if (future.isCancelled()) {
                timedOut.set(true);
                continue;
            }
            try {
                future.get();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (final ExecutionException exception) {
                LOGGER.warn("[APP_WARMUP] 웜업 작업자 실행 중 오류가 발생했습니다. message={}", exception.getCause().getMessage());
            }
        }
    }

    private void logSummary(final int succeeded, final int failed, final boolean timedOut, final long startNanos) {
        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        if (succeeded == 0) {
            LOGGER.warn("[APP_WARMUP] 웜업 성공 요청 없이 종료했습니다. completed={} succeeded2xx={} failed={} timedOut={} elapsedMs={}",
                succeeded + failed, succeeded, failed, timedOut, elapsedMs);
            return;
        }
        LOGGER.info("[APP_WARMUP] 웜업을 종료합니다. completed={} succeeded2xx={} failed={} timedOut={} elapsedMs={}",
            succeeded + failed, succeeded, failed, timedOut, elapsedMs);
    }
}
