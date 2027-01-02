package com.book.core.coupon.infrastructure.cache;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

/**
 * 다른 요청이 발급 정책 캐시를 채웠다는 Redis Pub/Sub 알림을 받아 대기 중인 요청을 깨웁니다.<br>
 * 알림은 보조 신호이므로 대기는 항상 제한 시간 안에 끝나고, 호출자는 Redis를 다시 조회합니다.
 */
@Component
class CouponPolicyLoadSignal implements MessageListener {
    static final String CHANNEL = "coupon:issue-policy:loaded";

    private final ConcurrentHashMap<String, Set<CountDownLatch>> waiters = new ConcurrentHashMap<>();

    void await(final String cacheKey, final long timeoutMs) {
        final CountDownLatch waiter = new CountDownLatch(1);
        waiters.compute(cacheKey, (final String key, final Set<CountDownLatch> registered) -> {
            if (registered == null) {
                final Set<CountDownLatch> created = ConcurrentHashMap.newKeySet();
                created.add(waiter);
                return created;
            }
            registered.add(waiter);
            return registered;
        });
        try {
            waiter.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        } finally {
            waiters.computeIfPresent(cacheKey, (final String key, final Set<CountDownLatch> registered) -> {
                registered.remove(waiter);
                if (registered.isEmpty()) {
                    return null;
                }
                return registered;
            });
        }
    }

    boolean isWaiting(final String cacheKey) {
        return waiters.containsKey(cacheKey);
    }

    @Override
    public void onMessage(final Message message, final byte[] pattern) {
        final Set<CountDownLatch> registered = waiters.remove(new String(message.getBody(), StandardCharsets.UTF_8));
        if (registered != null) {
            registered.forEach(CountDownLatch::countDown);
        }
    }
}
