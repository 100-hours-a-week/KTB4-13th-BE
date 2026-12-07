package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import com.book.core.product.application.service.ProductCouponReader;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;

@Tag("integration")
@Testcontainers
class ProductCouponCacheIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    @Test
    void 두_인스턴스가_쿠폰_ID와_빈_목록을_공유한다() {
        try (final var first = newInstance(); final var second = newInstance()) {
            final var firstTargets = first.getBean(GetCouponTargetsUseCase.class);
            final var firstCoupons = first.getBean(GetCouponsUseCase.class);
            final var coupon = mock(CouponResult.class);
            final long couponId = 3_000_000_000L;
            when(coupon.id()).thenReturn(couponId);
            when(firstTargets.execute(List.of(20L))).thenReturn(Set.of(couponId));
            when(firstCoupons.execute(Set.of(couponId))).thenReturn(List.of(coupon));
            when(firstTargets.execute(List.of(21L))).thenReturn(Set.of());
            when(firstCoupons.execute(Set.of())).thenReturn(List.of());

            assertThat(first.getBean(ProductCouponReader.class).getCouponIds(20L)).containsExactly(couponId);
            assertThat(first.getBean(ProductCouponReader.class).getCouponIds(21L)).isEmpty();
            final var template = new StringRedisTemplate(first.getBean(RedisConnectionFactory.class));
            assertThat(template.opsForValue().get(ProductCouponReader.CACHE_NAME + "::21")).isEqualTo("[]");
            assertThat(template.getExpire(ProductCouponReader.CACHE_NAME + "::20")).isBetween(1L, 10L);
            assertThat(second.getBean(ProductCouponReader.class).getCouponIds(20L)).containsExactly(couponId);
            assertThat(second.getBean(ProductCouponReader.class).getCouponIds(21L)).isEmpty();
            verify(second.getBean(GetCouponTargetsUseCase.class), never()).execute(anyCollection());
            verify(second.getBean(GetCouponsUseCase.class), never()).execute(anyCollection());
        }
    }

    private AnnotationConfigApplicationContext newInstance() {
        final var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources()
            .addFirst(new MapPropertySource("test", Map.of("app.product.coupon-cache.enabled", "true")));
        context.registerBean(RedisConnectionFactory.class, () -> new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379)));
        context.registerBean(ObjectMapper.class, () -> JsonMapper.builder().build());
        context.registerBean(GetCouponTargetsUseCase.class, () -> mock(GetCouponTargetsUseCase.class));
        context.registerBean(GetCouponsUseCase.class, () -> mock(GetCouponsUseCase.class));
        context.register(ProductCouponReader.class, ProductCouponCacheConfig.class);
        context.refresh();
        return context;
    }
}
