package com.book.common.config.warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 내장 웹 서버 기동 직후 트래픽 투입({@code ReadinessState.ACCEPTING_TRAFFIC}) 전에 읽기 전용 자체 HTTP 요청을 보내 JVM·스프링
 * 경로를 예열합니다.
 */
@RequiredArgsConstructor
public class AppWarmupRunner implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(AppWarmupRunner.class);

    private final AppWarmupProperties properties;
    private final AppWarmupHealthIndicator healthIndicator;
    private final AtomicInteger localServerPort = new AtomicInteger(0);

    @EventListener
    public void onWebServerInitialized(final WebServerInitializedEvent event) {
        localServerPort.set(event.getWebServer().getPort());
    }

    @Override
    public void run(final ApplicationArguments args) {
        final int port = localServerPort.get();
        if (port <= 0) {
            LOGGER.info("[APP_WARMUP] 내장 HTTP 포트가 없어 웜업을 건너뜁니다.");
            healthIndicator.markCompleted();
            return;
        }
        executeWarmup("http://127.0.0.1:" + port);
    }

    void executeWarmup(final String baseUrl) {
        final long startNanos = System.nanoTime();
        final long deadlineNanos = startNanos + properties.maxDuration().toNanos();
        final int totalRequests = properties.totalRequests();
        final int workerCount = Math.min(properties.concurrency(), totalRequests);
        final List<String> paths = properties.paths();

        final AtomicInteger issuedCount = new AtomicInteger(0);
        final AtomicInteger completedCount = new AtomicInteger(0);
        final AtomicInteger succeededCount = new AtomicInteger(0);
        final AtomicInteger failedCount = new AtomicInteger(0);
        final AtomicBoolean timedOut = new AtomicBoolean(false);

        final RestClient restClient = buildRestClient(baseUrl);
        LOGGER.info("[APP_WARMUP] 웜업을 시작합니다. totalRequests={} concurrency={} paths={} maxDurationMs={}",
            totalRequests, workerCount, paths.size(), properties.maxDuration().toMillis());

        try {
            runWorkers(
                restClient,
                paths,
                totalRequests,
                workerCount,
                deadlineNanos,
                issuedCount,
                completedCount,
                succeededCount,
                failedCount,
                timedOut);
        } catch (final RuntimeException exception) {
            LOGGER.warn("[APP_WARMUP] 웜업 실행 중 예기치 않은 오류가 발생해 기동을 계속합니다. message={}", exception.getMessage());
        } finally {
            healthIndicator.markCompleted();
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            LOGGER.info("[APP_WARMUP] 웜업을 종료합니다. completed={} succeeded2xx={} failed={} timedOut={} elapsedMs={}",
                completedCount.get(), succeededCount.get(), failedCount.get(), timedOut.get(), elapsedMs);
        }
    }

    private RestClient buildRestClient(final String baseUrl) {
        final SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.requestTimeout());
        requestFactory.setReadTimeout(properties.requestTimeout());
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    private void runWorkers(
        final RestClient restClient,
        final List<String> paths,
        final int totalRequests,
        final int workerCount,
        final long deadlineNanos,
        final AtomicInteger issuedCount,
        final AtomicInteger completedCount,
        final AtomicInteger succeededCount,
        final AtomicInteger failedCount,
        final AtomicBoolean timedOut
    ) {
        final ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        final List<Future<?>> futures = new ArrayList<>(workerCount);
        try {
            for (int workerIndex = 0; workerIndex < workerCount; workerIndex++) {
                futures.add(executor.submit(() -> executeWorkerLoop(
                    restClient,
                    paths,
                    totalRequests,
                    deadlineNanos,
                    issuedCount,
                    completedCount,
                    succeededCount,
                    failedCount,
                    timedOut)));
            }
            awaitWorkers(futures, deadlineNanos, timedOut);
        } finally {
            executor.shutdownNow();
        }
    }

    private void executeWorkerLoop(
        final RestClient restClient,
        final List<String> paths,
        final int totalRequests,
        final long deadlineNanos,
        final AtomicInteger issuedCount,
        final AtomicInteger completedCount,
        final AtomicInteger succeededCount,
        final AtomicInteger failedCount,
        final AtomicBoolean timedOut
    ) {
        final int pathCount = paths.size();
        while (!Thread.currentThread().isInterrupted()) {
            if (System.nanoTime() >= deadlineNanos) {
                timedOut.set(true);
                return;
            }
            final int requestIndex = issuedCount.getAndIncrement();
            if (requestIndex >= totalRequests) {
                return;
            }
            final String path = paths.get(requestIndex % pathCount);
            sendWarmupRequest(restClient, path, completedCount, succeededCount, failedCount);
        }
    }

    private void sendWarmupRequest(
        final RestClient restClient,
        final String path,
        final AtomicInteger completedCount,
        final AtomicInteger succeededCount,
        final AtomicInteger failedCount
    ) {
        try {
            final Boolean is2xx = restClient.get().uri(path).exchange(
                (final HttpRequest request, final RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) -> {
                    response.getBody().readAllBytes();
                    return response.getStatusCode().is2xxSuccessful();
                });
            completedCount.incrementAndGet();
            if (Boolean.TRUE.equals(is2xx)) {
                succeededCount.incrementAndGet();
            } else {
                failedCount.incrementAndGet();
            }
        } catch (final RuntimeException exception) {
            completedCount.incrementAndGet();
            failedCount.incrementAndGet();
        }
    }

    private void awaitWorkers(
        final List<Future<?>> futures,
        final long deadlineNanos,
        final AtomicBoolean timedOut
    ) {
        for (final Future<?> future : futures) {
            final long remainingNanos = Math.max(0L, deadlineNanos - System.nanoTime());
            try {
                future.get(remainingNanos, TimeUnit.NANOSECONDS);
            } catch (final TimeoutException exception) {
                timedOut.set(true);
                future.cancel(true);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (final ExecutionException exception) {
                LOGGER.warn("[APP_WARMUP] 웜업 작업자 실행 중 오류가 발생했습니다. message={}", exception.getCause().getMessage());
            }
        }
    }
}
