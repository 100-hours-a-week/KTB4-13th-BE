package com.book.core.coupon.infrastructure.cache;

import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.listLuaScript;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.longLuaScript;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.runForLong;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.runForStrings;

import com.book.common.config.redis.RedisCircuitBreaker;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "coupon.kafka.worker-enabled", matchIfMissing = true)
@RequiredArgsConstructor
class CouponIssueRedisKafkaRelay {
    static final String GROUP = "coupon-kafka-relay";
    private final RedisScript<Long> initScript = longLuaScript("lua/init-coupon-issue-stream.lua");
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> readScript = listLuaScript("lua/read-coupon-issue-stream.lua");
    private final StringRedisTemplate redis;
    private final KafkaTemplate<String, String> kafka;
    private final RedisCircuitBreaker redisCircuitBreaker;
    private final String consumer = UUID.randomUUID().toString();
    private String claimCursor = "0-0";
    private boolean groupReady;

    @Value("${coupon.issuance.stream}")
    private String stream;
    @Value("${coupon.kafka.topic}")
    private String topic;

    /**
     * Redis 호출은 하나씩 공유 브레이커를 거쳐 실패를 기록합니다. Kafka 전송 대기는 브레이커 밖에 두어 Redis 실패나 느린 호출로 세지 않습니다.<br>
     * 브레이커가 열려 있으면 이번 주기를 건너뜁니다. 어느 경우든 실패한 다음 주기에는 소비자 그룹 초기화부터 다시 합니다.
     */
    @Scheduled(fixedDelayString = "${coupon.kafka.relay-delay-ms:100}", scheduler = "couponKafkaExecutor")
    void relay() {
        try {
            if (!groupReady) {
                callRedis(() -> runForLong(redis, initScript, List.of(stream), GROUP));
                groupReady = true;
            }
            final List<String> entries = callRedis(() -> runForStrings(redis, readScript, List.of(stream), GROUP, consumer, claimCursor));
            claimCursor = entries.getFirst();
            final List<CompletableFuture<?>> deliveries = new ArrayList<>();
            final List<String> ids = new ArrayList<>();
            for (int index = 1; index < entries.size(); index += 2) {
                final String id = entries.get(index);
                deliveries.add(kafka.send(topic, id, entries.get(index + 1)));
                ids.add(id);
            }
            if (!ids.isEmpty()) {
                CompletableFuture.allOf(deliveries.toArray(CompletableFuture<?>[]::new)).orTimeout(12, TimeUnit.SECONDS).join();
                callRedis(() -> redis.opsForStream().acknowledge(stream, GROUP, ids.toArray(String[]::new)));
            }
        } catch (final CallNotPermittedException skipped) {
            groupReady = false;
        } catch (final RuntimeException failure) {
            groupReady = false;
            log.atWarn().addKeyValue("errorType", failure.getClass().getSimpleName()).log("[COUPON] 발행 재시도");
        }
    }

    private <T> T callRedis(final Supplier<T> redisCall) {
        return redisCircuitBreaker.call(redisCall, (final RuntimeException cause) -> {
            throw cause;
        });
    }
}
