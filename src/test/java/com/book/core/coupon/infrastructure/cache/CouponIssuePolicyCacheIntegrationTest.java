package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.domain.CouponIssuePolicy;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
class CouponIssuePolicyCacheIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    private static final CouponIssuePolicy POLICY =
        new CouponIssuePolicy(LocalDateTime.of(2099, 1, 1, 0, 0), LocalDateTime.of(2100, 1, 1, 0, 0), 1, false);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void 같은_쿠폰의_동시_미스는_한_번_로딩하고_다른_쿠폰은_독립적으로_로딩한다() throws Exception {
        final var firstInstance = cache();
        final var secondInstance = cache();
        final String key = "coupon:1:issue-policy";
        firstInstance.getOrLoad(1L, () -> POLICY);
        redisTemplate.expire(key, Duration.ofMillis(30));
        awaitExpiry(key);

        final var loads = new AtomicInteger();
        final var ownerLoading = new CountDownLatch(1);
        final var finishLoad = new CountDownLatch(1);

        try (final var executor = Executors.newFixedThreadPool(4)) {
            final var owner = executor.submit(() -> firstInstance.getOrLoad(1L, () -> {
                loads.incrementAndGet();
                ownerLoading.countDown();
                await(finishLoad);
                return POLICY;
            }));
            try {
                await(ownerLoading);
                final var waiter = executor.submit(() -> secondInstance.getOrLoad(1L, () -> {
                    loads.incrementAndGet();
                    return POLICY;
                }));
                assertThatThrownBy(() -> waiter.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

                final var otherKey = executor.submit(() -> secondInstance.getOrLoad(2L, () -> POLICY));
                assertThat(otherKey.get(2, TimeUnit.SECONDS).policy()).isEqualTo(POLICY);
                finishLoad.countDown();

                assertThat(List.of(owner.get(2, TimeUnit.SECONDS).policy(), waiter.get(2, TimeUnit.SECONDS).policy())).containsOnly(POLICY);
                assertThat(loads).hasValue(1);
            } finally {
                finishLoad.countDown();
            }
        } finally {
            firstInstance.stopRefreshExecutor();
            secondInstance.stopRefreshExecutor();
        }
    }

    @Test
    void 다른_인스턴스가_캐시를_저장하면_구독한_대기_요청에_알림이_전달된다() throws Exception {
        final String cacheKey = "coupon:201:issue-policy";
        final CouponPolicyLoadSignal followerSignal = new CouponPolicyLoadSignal();
        final LettuceConnectionFactory followerConnection = connect(redis.getMappedPort(6379));
        final RedisMessageListenerContainer listener = startListener(followerConnection, followerSignal, new CountDownLatch(1));
        final CouponIssuePolicyCacheAdapter owner = pubsubCache(redisTemplate, new CouponPolicyLoadSignal());

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            final long startedAt = System.nanoTime();
            final Future<?> waiting = executor.submit(() -> followerSignal.await(cacheKey, 5_000));
            awaitWaiting(followerSignal, cacheKey);

            owner.getOrLoad(201L, () -> POLICY);

            waiting.get(1, TimeUnit.SECONDS);
            assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(1));
        } finally {
            listener.destroy();
            followerConnection.destroy();
            owner.stopRefreshExecutor();
        }
    }

    @Test
    void 구독을_켜면_애플리케이션_준비_뒤_구독을_시작해_다른_인스턴스의_저장_알림을_받는다() {
        final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(CouponPolicyLoadSignalConfig.class)
            .withBean(CouponPolicyLoadSignal.class)
            .withBean(RedisConnectionFactory.class, () -> connect(redis.getMappedPort(6379)))
            .withBean("notificationRedisListener", RedisMessageListenerContainer.class, () -> {
                final RedisMessageListenerContainer other = new RedisMessageListenerContainer();
                other.setConnectionFactory(connectionFactory);
                other.setAutoStartup(false);
                return other;
            })
            .withPropertyValues("coupon.cache.pubsub-enabled=true");

        contextRunner.run((final AssertableApplicationContext context) -> {
            final RedisMessageListenerContainer listener = context.getBean("couponPolicyLoadListener", RedisMessageListenerContainer.class);
            final CouponPolicyLoadSignal signal = context.getBean(CouponPolicyLoadSignal.class);
            final CouponIssuePolicyCacheAdapter owner = pubsubCache(redisTemplate, new CouponPolicyLoadSignal());
            assertThat(listener.isRunning()).isFalse();

            context.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], context.getSourceApplicationContext(),
                Duration.ZERO));
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!listener.isListening() && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(listener.isListening()).isTrue();

            try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
                final long startedAt = System.nanoTime();
                final Future<?> waiting = executor.submit(() -> signal.await("coupon:206:issue-policy", 5_000));
                awaitWaiting(signal, "coupon:206:issue-policy");

                owner.getOrLoad(206L, () -> POLICY);

                waiting.get(1, TimeUnit.SECONDS);
                assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(1));
            } finally {
                owner.stopRefreshExecutor();
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"202,true", "203,false"})
    void 알림_구독_여부와_관계없이_대기_요청은_한_번_로딩한_정책을_읽는다(final long couponId, final boolean subscribed) throws Exception {
        final String cacheKey = "coupon:" + couponId + ":issue-policy";
        final CouponPolicyLoadSignal followerSignal = new CouponPolicyLoadSignal();
        RedisMessageListenerContainer listener = null;
        if (subscribed) {
            listener = startListener(connectionFactory, followerSignal, new CountDownLatch(1));
        }
        final CouponIssuePolicyCacheAdapter owner = pubsubCache(redisTemplate, new CouponPolicyLoadSignal());
        final CouponIssuePolicyCacheAdapter follower = pubsubCache(redisTemplate, followerSignal);
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch ownerLoading = new CountDownLatch(1);
        final CountDownLatch finishLoad = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<CouponIssueState> loading = executor.submit(() -> owner.getOrLoad(couponId, () -> {
                loads.incrementAndGet();
                ownerLoading.countDown();
                await(finishLoad);
                return POLICY;
            }));
            await(ownerLoading);
            final Future<CouponIssueState> waiting = executor.submit(() -> follower.getOrLoad(couponId, () -> {
                throw new AssertionError("대기 요청은 DB를 다시 읽지 않아야 합니다.");
            }));
            awaitWaiting(followerSignal, cacheKey);
            finishLoad.countDown();

            assertThat(List.of(loading.get(2, TimeUnit.SECONDS).policy(), waiting.get(2, TimeUnit.SECONDS).policy())).containsOnly(POLICY);
            assertThat(loads).hasValue(1);
            assertThat(followerSignal.isWaiting(cacheKey)).isFalse();
        } finally {
            finishLoad.countDown();
            if (listener != null) {
                listener.destroy();
            }
            owner.stopRefreshExecutor();
            follower.stopRefreshExecutor();
        }
    }

    @Test
    void 대기_중_소유자의_로딩이_실패하면_대기_요청이_로딩을_이어받는다() throws Exception {
        final String cacheKey = "coupon:204:issue-policy";
        final CouponPolicyLoadSignal followerSignal = new CouponPolicyLoadSignal();
        final RedisMessageListenerContainer listener = startListener(connectionFactory, followerSignal, new CountDownLatch(1));
        final CouponIssuePolicyCacheAdapter owner = pubsubCache(redisTemplate, new CouponPolicyLoadSignal());
        final CouponIssuePolicyCacheAdapter follower = pubsubCache(redisTemplate, followerSignal);
        final CoreException failure = new CoreException(ErrorCode.COUPON_NOT_FOUND_OR_EXPIRED);
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch ownerLoading = new CountDownLatch(1);
        final CountDownLatch failLoad = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<CouponIssueState> loading = executor.submit(() -> owner.getOrLoad(204L, () -> {
                loads.incrementAndGet();
                ownerLoading.countDown();
                await(failLoad);
                throw failure;
            }));
            await(ownerLoading);
            final Future<CouponIssueState> waiting = executor.submit(() -> follower.getOrLoad(204L, () -> {
                loads.incrementAndGet();
                return POLICY;
            }));
            awaitWaiting(followerSignal, cacheKey);
            failLoad.countDown();

            assertThatThrownBy(() -> loading.get(2, TimeUnit.SECONDS)).hasCause(failure);
            assertThat(waiting.get(2, TimeUnit.SECONDS).policy()).isEqualTo(POLICY);
            assertThat(loads).hasValue(2);
        } finally {
            failLoad.countDown();
            listener.destroy();
            owner.stopRefreshExecutor();
            follower.stopRefreshExecutor();
        }
    }

    @Test
    void 저장_알림을_보내지_못해도_저장한_정책을_반환하고_락을_해제한다() {
        final StringRedisTemplate failingRedis = spy(redisTemplate);
        doThrow(new RedisConnectionFailureException("Redis 발행 실패")).when(failingRedis).convertAndSend(anyString(), any());
        final CouponIssuePolicyCacheAdapter cache = pubsubCache(failingRedis, new CouponPolicyLoadSignal());

        assertThat(cache.getOrLoad(205L, () -> POLICY).policy()).isEqualTo(POLICY);
        assertThat(redisTemplate.opsForHash().get("coupon:205:issue-policy", "value")).isNotNull();
        assertThat(redisTemplate.hasKey("coupon:205:issue-policy:lock")).isFalse();
    }

    @Test
    void 구독_연결이_끊기면_다시_구독해_알림을_받는다() throws Exception {
        final CountDownLatch redelivery = new CountDownLatch(2);
        final LettuceConnectionFactory listenerConnection = connect(redis.getMappedPort(6379));
        final RedisMessageListenerContainer listener = startListener(listenerConnection, new CouponPolicyLoadSignal(), redelivery);

        try {
            publishUntil(redelivery, 1);
            assertThat(redis.execInContainer("redis-cli", "CLIENT", "KILL", "TYPE", "pubsub").getStdout().trim()).isEqualTo("1");

            publishUntil(redelivery, 0);
            assertThat(redelivery.getCount()).isZero();
        } finally {
            listener.destroy();
            listenerConnection.destroy();
        }
    }

    @Test
    void 로더_예외를_그대로_전파하고_다음_요청이_다시_로딩할_수_있다() {
        final var cache = cache();
        final var failure = new CoreException(ErrorCode.COUPON_NOT_FOUND_OR_EXPIRED);

        assertThatThrownBy(() -> cache.getOrLoad(3L, () -> {
            throw failure;
        })).isSameAs(failure);
        assertThat(cache.getOrLoad(3L, () -> POLICY).policy()).isEqualTo(POLICY);
        assertThat(redisTemplate.getExpire("coupon:3:issue-policy", TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
    }

    @Test
    void 로더와_락_해제가_모두_실패하면_원래_로더_예외를_전파한다() {
        final StringRedisTemplate failingRedis = mock(StringRedisTemplate.class);
        final CoreException loadFailure = new CoreException(ErrorCode.COUPON_NOT_FOUND_OR_EXPIRED);
        final IllegalStateException releaseFailure = new IllegalStateException("락 해제 실패");
        doReturn(List.of("LOAD", "")).when(failingRedis).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());
        doThrow(releaseFailure).when(failingRedis).execute(any(), anyList(), anyString());
        final CouponIssuePolicyCacheAdapter cache =
            new CouponIssuePolicyCacheAdapter(failingRedis, JsonMapper.builder().build(), new CacheProperties(10_000, 5_000, false),
                new CouponPolicyLoadSignal());

        assertThatThrownBy(() -> cache.getOrLoad(6L, () -> {
            throw loadFailure;
        })).isSameAs(loadFailure);
    }

    @Test
    void 캐시를_저장한_뒤_락_해제_결과가_null이면_예외를_던진다() {
        final StringRedisTemplate failingRedis = mock(StringRedisTemplate.class);
        doReturn(List.of("LOAD", "")).when(failingRedis).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());
        doReturn(mock(HashOperations.class)).when(failingRedis).opsForHash();
        doReturn(true).when(failingRedis).expire(anyString(), any(Duration.class));
        doReturn(null).when(failingRedis).execute(any(), anyList(), anyString());
        final CouponIssuePolicyCacheAdapter cache =
            new CouponIssuePolicyCacheAdapter(failingRedis, JsonMapper.builder().build(), new CacheProperties(10_000, 5_000, false),
                new CouponPolicyLoadSignal());

        assertThatThrownBy(() -> cache.getOrLoad(8L, () -> POLICY)).isInstanceOf(IllegalStateException.class).hasMessage("Lua 결과 null");
    }

    @Test
    void 저장에_실패하면_자기_락을_해제해_다음_요청이_다시_로딩할_수_있다() {
        final StringRedisTemplate failingRedis = spy(redisTemplate);
        final IllegalStateException saveFailure = new IllegalStateException("캐시 저장 실패");
        doThrow(saveFailure).when(failingRedis).opsForHash();
        final CouponIssuePolicyCacheAdapter cache =
            new CouponIssuePolicyCacheAdapter(failingRedis, JsonMapper.builder().build(), new CacheProperties(10_000, 5_000, false),
                new CouponPolicyLoadSignal());

        assertThatThrownBy(() -> cache.getOrLoad(7L, () -> POLICY)).isSameAs(saveFailure);
        assertThat(redisTemplate.opsForValue().get("coupon:7:issue-policy:lock")).isNull();
        assertThat(cache().getOrLoad(7L, () -> POLICY).policy()).isEqualTo(POLICY);
    }

    @Test
    void 만료된_소유자도_정책을_저장하지만_새_소유자의_락은_지우지_못한다() {
        final var cache = cache();
        final String policyKey = "coupon:4:issue-policy";
        final String lockKey = policyKey + ":lock";

        assertThat(cache.getOrLoad(4L, () -> {
            assertThat(redisTemplate.getExpire(lockKey, TimeUnit.MILLISECONDS)).isBetween(1L, 3_000L);
            assertThat(redisTemplate.expire(lockKey, Duration.ZERO)).isTrue();
            assertThat(redisTemplate.opsForValue().setIfAbsent(lockKey, "next-owner", Duration.ofSeconds(3))).isTrue();
            return POLICY;
        }).policy()).isEqualTo(POLICY);
        assertThat(redisTemplate.opsForHash().get(policyKey, "value")).isEqualTo(JsonMapper.builder().build().writeValueAsString(POLICY));
        assertThat(redisTemplate.opsForValue().get(lockKey)).isEqualTo("next-owner");
    }

    @Test
    @Timeout(4)
    void 대기_한도를_넘으면_DB를_읽거나_락을_해제하지_않고_예외를_던진다() {
        final String lockKey = "coupon:5:issue-policy:lock";
        redisTemplate.opsForValue().set(lockKey, "owner", Duration.ofSeconds(10));

        assertThatThrownBy(() -> cache().getOrLoad(5L, () -> {
            throw new AssertionError("대기 한도를 넘은 요청은 DB를 읽지 않아야 합니다.");
        })).isInstanceOf(IllegalStateException.class).hasMessageContaining("timeout");
        assertThat(redisTemplate.opsForValue().get(lockKey)).isEqualTo("owner");
        assertThat(redisTemplate.hasKey("coupon:5:issue-policy")).isFalse();
    }

    @Test
    void 빈_캐시_값은_적중으로_분기하고_JSON_변환에_실패한다() {
        redisTemplate.opsForHash().put("coupon:9:issue-policy", "value", "");
        redisTemplate.opsForHash().put("coupon:9:issue-policy", "fetchedAtMs", Long.toString(System.currentTimeMillis()));

        assertThatThrownBy(() -> cache().getOrLoad(9L, () -> {
            throw new AssertionError("캐시 적중 시 DB를 읽지 않아야 합니다.");
        })).isInstanceOf(JacksonException.class);
    }

    @Test
    void 예상하지_못한_상태가_오면_재시도하지_않고_즉시_실패한다() {
        final StringRedisTemplate redis = mock(StringRedisTemplate.class);
        final JsonMapper mapper = JsonMapper.builder().build();
        doReturn(List.of("UNKNOWN", ""), List.of("HIT", mapper.writeValueAsString(POLICY), Stock.UNKNOWN.name())).when(redis).execute(any(),
            anyList(), anyString(), anyString(), anyString(), anyString());
        final CouponIssuePolicyCacheAdapter cache =
            new CouponIssuePolicyCacheAdapter(redis, mapper, new CacheProperties(10_000, 5_000, false), new CouponPolicyLoadSignal());

        assertThatThrownBy(() -> cache.getOrLoad(10L, () -> {
            throw new AssertionError("알 수 없는 Lua 상태에서는 DB를 읽지 않아야 합니다.");
        })).isInstanceOf(IllegalStateException.class).hasMessage("예상치 못한 Lua 결과: UNKNOWN");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -1_000L, -2L, -2_000L})
    void TTL이_0_이하면_조회_값은_반환하되_Hash를_즉시_만료하고_락을_해제한다(final long ttlMs) {
        final long couponId = 20L - ttlMs;
        final String cacheKey = "coupon:" + couponId + ":issue-policy";

        assertThat(cache(ttlMs).getOrLoad(couponId, () -> POLICY).policy()).isEqualTo(POLICY);
        assertThat(redisTemplate.hasKey(cacheKey)).isFalse();
        assertThat(redisTemplate.hasKey(cacheKey + ":lock")).isFalse();
    }

    @Test
    void 기존_문자열_캐시가_만료되어야_같은_키를_Hash로_저장할_수_있다() {
        final String key = "coupon:50:issue-policy";
        final String json = JsonMapper.builder().build().writeValueAsString(POLICY);
        redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(10));

        assertThatThrownBy(() -> cache().getOrLoad(50L, () -> POLICY)).isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("WRONGTYPE");

        assertThat(redisTemplate.expire(key, Duration.ZERO)).isTrue();
        assertThat(cache().getOrLoad(50L, () -> POLICY).policy()).isEqualTo(POLICY);
        assertThat(redisTemplate.opsForHash().get(key, "value")).isEqualTo(json);
    }

    @Test
    void Hash는_fresh_구간에는_로딩하지_않고_stale_동시_요청에는_한_번만_갱신한다() throws Exception {
        final var first = cache();
        final var second = cache();
        final String key = "coupon:100:issue-policy";
        final var freshPolicy = new CouponIssuePolicy(POLICY.startsAt(), POLICY.expiredAt(), 2, false);
        final var loading = new CountDownLatch(1);
        final var finish = new CountDownLatch(1);
        final var loads = new AtomicInteger();
        final Supplier<CouponIssuePolicy> loader = () -> {
            loads.incrementAndGet();
            loading.countDown();
            await(finish);
            return freshPolicy;
        };

        try (final var callers = Executors.newFixedThreadPool(4)) {
            final String json = JsonMapper.builder().build().writeValueAsString(POLICY);
            assertThat(first.getOrLoad(100L, () -> POLICY).policy()).isEqualTo(POLICY);
            assertThat(redisTemplate.opsForHash().get(key, "value")).isEqualTo(json);
            assertThat(Long.parseLong((String) redisTemplate.opsForHash().get(key, "fetchedAtMs"))).isPositive();
            assertThat(redisTemplate.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
            assertThat(first.getOrLoad(100L, loader).policy()).isEqualTo(POLICY);
            assertThat(loads).hasValue(0);
            markStale(key);

            assertThat(first.getOrLoad(100L, loader).policy()).isEqualTo(POLICY);
            await(loading);
            final var requests = callers.<CouponIssueState>invokeAll(Collections.nCopies(8, () -> second.getOrLoad(100L, loader)));
            for (final var request : requests) {
                assertThat(request.get().policy()).isEqualTo(POLICY);
            }
            assertThat(loads).hasValue(1);

            finish.countDown();
            awaitUnlock(key);
            assertThat(first.getOrLoad(100L, loader).policy()).isEqualTo(freshPolicy);
            assertThat(redisTemplate.opsForHash().get(key, "value"))
                .isEqualTo(JsonMapper.builder().build().writeValueAsString(freshPolicy));
            assertThat(redisTemplate.opsForHash().get(key, "fetchedAtMs")).isNotEqualTo("0");
        } finally {
            finish.countDown();
            first.stopRefreshExecutor();
            second.stopRefreshExecutor();
        }
    }

    @Test
    void 갱신_실패_후_stale을_유지하고_실제_TTL_만료_후에는_삭제_오류를_전파한다() throws Exception {
        final var cache = cache();
        final String key = "coupon:101:issue-policy";
        final var failures = new AtomicInteger();
        final CoreException missing = new CoreException(ErrorCode.COUPON_NOT_FOUND_OR_EXPIRED);
        final Supplier<CouponIssuePolicy> loader = () -> {
            failures.incrementAndGet();
            throw missing;
        };
        try {
            cache.getOrLoad(101L, () -> POLICY);
            markStale(key);
            assertThat(cache.getOrLoad(101L, loader).policy()).isEqualTo(POLICY);
            awaitUnlock(key);
            assertThat(cache.getOrLoad(101L, loader).policy()).isEqualTo(POLICY);
            awaitUnlock(key);
            assertThat(failures).hasValue(2);

            redisTemplate.expire(key, Duration.ofMillis(30));
            awaitExpiry(key);
            assertThatThrownBy(() -> cache.getOrLoad(101L, loader)).isSameAs(missing);
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 재고_복구_후에도_갱신이_완료될_때까지_stale_매진_정책을_반환한다() throws Exception {
        final var cache = cache();
        final var soldOut = new CouponIssuePolicy(POLICY.startsAt(), POLICY.expiredAt(), 1, true);
        final String key = "coupon:103:issue-policy";
        try {
            cache.getOrLoad(103L, () -> soldOut);
            markStale(key);

            assertThat(cache.getOrLoad(103L, () -> POLICY).policy().soldOut()).isTrue();
            awaitUnlock(key);
            assertThat(cache.getOrLoad(103L, () -> POLICY).policy().soldOut()).isFalse();
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 다른_인스턴스의_늦은_매진_정책_저장이_복구된_재고_신호를_덮어쓰지_않는다() throws Exception {
        final var first = cache();
        final var second = cache();
        final var soldOut = new CouponIssuePolicy(POLICY.startsAt(), POLICY.expiredAt(), 1, true);
        final String key = "coupon:104:issue-policy";
        final String stockKey = "coupon:104:stock";
        final var refreshStarted = new CountDownLatch(1);
        final var finishRefresh = new CountDownLatch(1);
        try {
            redisTemplate.opsForValue().set(stockKey, "0");
            first.getOrLoad(104L, () -> soldOut);
            markStale(key);

            assertThat(first.getOrLoad(104L, () -> {
                refreshStarted.countDown();
                await(finishRefresh);
                return soldOut;
            }).stock()).isEqualTo(Stock.EXHAUSTED);
            await(refreshStarted);

            redisTemplate.opsForValue().set(stockKey, "1");
            assertThat(second.getOrLoad(104L, () -> POLICY)).isEqualTo(new CouponIssueState(soldOut, Stock.AVAILABLE));
            finishRefresh.countDown();
            awaitUnlock(key);

            assertThat(second.getOrLoad(104L, () -> POLICY)).isEqualTo(new CouponIssueState(soldOut, Stock.AVAILABLE));
        } finally {
            finishRefresh.countDown();
            first.stopRefreshExecutor();
            second.stopRefreshExecutor();
        }
    }

    private static void markStale(final String key) {
        redisTemplate.opsForHash().put(key, "fetchedAtMs", "0");
    }

    private static void awaitUnlock(final String key) throws InterruptedException {
        awaitExpiry(key + ":lock");
    }

    private static void awaitExpiry(final String key) throws InterruptedException {
        for (int attempt = 0; attempt < 100 && Boolean.TRUE.equals(redisTemplate.hasKey(key)); attempt++) {
            Thread.sleep(10);
        }
        assertThat(redisTemplate.hasKey(key)).isFalse();
    }

    private CouponIssuePolicyCacheAdapter cache() {
        return cache(10_000);
    }

    private CouponIssuePolicyCacheAdapter cache(final long ttlMs) {
        return new CouponIssuePolicyCacheAdapter(redisTemplate, JsonMapper.builder().build(), new CacheProperties(ttlMs, 5_000, false),
            new CouponPolicyLoadSignal());
    }

    private static CouponIssuePolicyCacheAdapter pubsubCache(final StringRedisTemplate redis, final CouponPolicyLoadSignal signal) {
        return new CouponIssuePolicyCacheAdapter(redis, JsonMapper.builder().build(), new CacheProperties(10_000, 5_000, true), signal);
    }

    private static LettuceConnectionFactory connect(final int port) {
        final LettuceConnectionFactory factory = new LettuceConnectionFactory(redis.getHost(), port);
        factory.afterPropertiesSet();
        return factory;
    }

    private static RedisMessageListenerContainer startListener(
        final LettuceConnectionFactory factory,
        final CouponPolicyLoadSignal signal,
        final CountDownLatch deliveries
    ) throws Exception {
        final RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(factory);
        listener.setRecoveryInterval(100);
        listener.addMessageListener(signal, new ChannelTopic(CouponPolicyLoadSignal.CHANNEL));
        listener.addMessageListener((final Message message, final byte[] pattern) -> deliveries.countDown(),
            new ChannelTopic(CouponPolicyLoadSignal.CHANNEL));
        listener.afterPropertiesSet();
        listener.start();
        return listener;
    }

    private static void publishUntil(final CountDownLatch deliveries, final long remaining) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (deliveries.getCount() > remaining && System.nanoTime() < deadline) {
            redisTemplate.convertAndSend(CouponPolicyLoadSignal.CHANNEL, "coupon:0:issue-policy");
            deliveries.await(100, TimeUnit.MILLISECONDS);
        }
        assertThat(deliveries.getCount()).isEqualTo(remaining);
    }

    private static void awaitWaiting(final CouponPolicyLoadSignal signal, final String cacheKey) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!signal.isWaiting(cacheKey) && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(signal.isWaiting(cacheKey)).isTrue();
    }


    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }
}
