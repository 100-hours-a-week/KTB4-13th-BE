package com.book.core.coupon.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.port.CouponCacheRepositoryPort;
import com.book.core.coupon.application.port.CouponRepositoryPort;
import com.book.core.coupon.application.port.CouponStockPort.Availability;
import com.book.core.coupon.application.port.CouponStockPort;
import com.book.core.coupon.application.port.OwnedCouponRepositoryPort;
import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponPriceDrop;
import com.book.core.coupon.domain.Coupon;
import com.book.core.coupon.domain.CouponIssuePolicy;
import com.book.core.coupon.domain.OwnedCoupon;
import com.book.core.coupon.domain.enums.CouponType;
import com.book.core.coupon.domain.enums.OwnedCouponStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GetBestCouponUseCaseTest {
    private static final Long USER_ID = 42L;
    private static final BigDecimal SALE_PRICE = new BigDecimal("18000");

    private final CouponRepositoryPort couponRepository = mock(CouponRepositoryPort.class);
    private final OwnedCouponRepositoryPort ownedCouponRepository = mock(OwnedCouponRepositoryPort.class);
    private final CouponCacheRepositoryPort couponCacheRepository = mock(CouponCacheRepositoryPort.class);
    private final CouponStockPort couponStockPort = mock(CouponStockPort.class);
    private final GetBestCouponUseCase useCase =
        new GetBestCouponUseCase(couponRepository, ownedCouponRepository, couponCacheRepository, couponStockPort);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 9, 9, 0);
    private final Set<Long> soldOutCouponIds = new HashSet<>();

    @BeforeEach
    void setUp() {
        when(couponCacheRepository.getOrLoad(anyLong(), any())).thenAnswer((final var invocation) -> {
            final Long couponId = invocation.getArgument(0);
            final CouponIssuePolicy loaded = invocation.<Supplier<CouponIssuePolicy>>getArgument(1).get();
            final CouponIssuePolicy policy =
                new CouponIssuePolicy(loaded.startsAt(), loaded.expiredAt(), loaded.maxUseCount(), soldOutCouponIds.contains(couponId));
            return new CouponIssueState(policy, Stock.UNKNOWN);
        });
        when(ownedCouponRepository.findUsableByCouponIds(eq(USER_ID), any(), eq(now))).thenReturn(List.of());
        when(couponStockPort.availability(anyLong(), eq(USER_ID))).thenReturn(Availability.AVAILABLE);
    }

    @Test
    void 할인액이_가장_큰_쿠폰을_고른다() {
        coupons(fixed(1L, "1000"), percent(2L, "0.10"), fixed(3L, "1500"));

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L, 3L), SALE_PRICE, now)).hasValueSatisfying((final var best) -> {
            assertThat(best.couponId()).isEqualTo(2L);
            assertThat(best.discountAmount()).isEqualByComparingTo("1800");
            assertThat(best.couponName()).isEqualTo("쿠폰2");
            assertThat(best.owned()).isFalse();
        });
    }

    @Test
    void 보유_쿠폰은_보유로_표시한다() {
        coupons(fixed(1L, "1000"));
        owned(1L);

        assertThat(useCase.execute(USER_ID, Set.of(1L), SALE_PRICE, now)).map(BestCouponResult::owned).contains(true);
    }

    @Test
    void 비로그인_사용자는_받을_수_있는_쿠폰만_계산하고_보유_쿠폰을_조회하지_않는다() {
        coupons(fixed(1L, "1000"));

        assertThat(useCase.execute(null, Set.of(1L), SALE_PRICE, now)).map(BestCouponResult::owned).contains(false);
        verifyNoInteractions(ownedCouponRepository);
    }

    @Test
    void 이미_받아서_더_쓸_수_없는_쿠폰은_받을_수_있는_쿠폰이_아니다() {
        coupons(fixed(1L, "1000"));
        when(ownedCouponRepository.existsByUserIdAndCouponId(USER_ID, 1L)).thenReturn(true);

        assertThat(useCase.execute(USER_ID, Set.of(1L), SALE_PRICE, now)).isEmpty();
    }

    @Test
    void 품절이거나_발급_기간이_아닌_쿠폰은_받을_수_있는_쿠폰이_아니다() {
        final Coupon notStarted = coupon(2L, CouponType.FIXED_AMOUNT, "2000", "0", now.plusDays(1), now.plusDays(7));
        coupons(fixed(1L, "3000"), notStarted);
        soldOutCouponIds.add(1L);

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).isEmpty();
    }

    @Test
    void 재고_신호가_소진이거나_발급_기간이_끝난_쿠폰은_받을_수_있는_쿠폰이_아니다() {
        final Coupon expired = coupon(2L, CouponType.FIXED_AMOUNT, "2000", "0", now.minusDays(7), now.minusDays(1));
        coupons(fixed(1L, "3000"), expired);
        doReturn(new CouponIssueState(CouponIssuePolicy.from(fixed(1L, "3000")), Stock.EXHAUSTED)).when(couponCacheRepository)
            .getOrLoad(eq(1L), any());

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).isEmpty();
    }

    @Test
    void 재고가_복구되면_캐시가_품절이어도_DB에서_발급_가능한_쿠폰을_고른다() {
        final Coupon available = fixed(1L, "3000");
        coupons(available);
        final CouponIssuePolicy stale = new CouponIssuePolicy(available.startsAt(), available.expiredAt(), 1L, true);
        doReturn(new CouponIssueState(stale, Stock.AVAILABLE)).when(couponCacheRepository).getOrLoad(eq(1L), any());

        assertThat(useCase.execute(USER_ID, Set.of(1L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(1L);
    }

    @Test
    void 재고_신호가_가용이어도_DB에서_품절이면_쿠폰을_제외한다() {
        final Coupon soldOut = new Coupon(1L, "쿠폰1", CouponType.FIXED_AMOUNT, new BigDecimal("3000"), 1L, BigDecimal.ZERO, null,
            now.plusDays(7), 1, 1, now.minusDays(1));
        coupons(soldOut);
        doReturn(new CouponIssueState(CouponIssuePolicy.from(soldOut), Stock.AVAILABLE)).when(couponCacheRepository).getOrLoad(eq(1L),
            any());

        assertThat(useCase.execute(USER_ID, Set.of(1L), SALE_PRICE, now)).isEmpty();
    }

    @Test
    void 발급_정책_캐시를_읽지_못하면_DB_정책으로_판단해_응답한다() {
        coupons(fixed(1L, "1000"));
        doThrow(new IllegalStateException("redis down")).when(couponCacheRepository).getOrLoad(eq(1L), any());

        assertThat(useCase.execute(USER_ID, Set.of(1L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(1L);
    }

    @Test
    void 판매가가_최소_주문_금액보다_낮은_쿠폰은_뺀다() {
        coupons(coupon(1L, CouponType.FIXED_AMOUNT, "5000", "20000", now.minusDays(1), now.plusDays(7)), fixed(2L, "1000"));

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(2L);
    }

    @Test
    void 판매가를_초과하는_할인액은_판매가까지만_적용한다() {
        coupons(fixed(1L, "15000"), fixed(2L, "1000"));
        owned(1L);

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), new BigDecimal("10000"), now))
            .hasValueSatisfying((final BestCouponResult best) -> {
                assertThat(best.couponId()).isEqualTo(1L);
                assertThat(best.discountAmount()).isEqualByComparingTo("10000");
            });
    }

    @Test
    void 최대_할인_금액을_적용한_할인액으로_쿠폰을_비교한다() {
        final Coupon capped = new Coupon(2L, "쿠폰2", CouponType.PERCENT_RATE, new BigDecimal("0.10"), 1L, BigDecimal.ZERO,
            new BigDecimal("1000"), now.plusDays(7), 100, 0, now.minusDays(1));
        coupons(fixed(1L, "1500"), capped);

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).hasValueSatisfying((final BestCouponResult best) -> {
            assertThat(best.couponId()).isEqualTo(1L);
            assertThat(best.discountAmount()).isEqualByComparingTo("1500");
        });
        assertThat(useCase.execute(USER_ID, Set.of(2L), SALE_PRICE, now)).map(BestCouponResult::discountAmount)
            .hasValueSatisfying((final BigDecimal amount) -> assertThat(amount).isEqualByComparingTo("1000"));
    }

    @Test
    void 할인_상한_적용_후_할인액이_같으면_보유_쿠폰을_먼저_고른다() {
        coupons(fixed(1L, "20000"), fixed(2L, "18000"));
        owned(2L);

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(2L);
    }

    @Test
    void 할인액과_보유_여부가_같으면_사용_기간이_먼저_끝나는_쿠폰을_고른다() {
        coupons(coupon(1L, CouponType.FIXED_AMOUNT, "1000", "0", now.minusDays(1), now.plusDays(7)),
            coupon(2L, CouponType.FIXED_AMOUNT, "1000", "0", now.minusDays(1), now.plusDays(3)));

        assertThat(useCase.execute(USER_ID, Set.of(1L, 2L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(2L);
    }

    @Test
    void 모든_조건이_같으면_쿠폰_ID가_작은_쿠폰을_고른다() {
        coupons(fixed(5L, "1000"), fixed(3L, "1000"));

        assertThat(useCase.execute(USER_ID, Set.of(3L, 5L), SALE_PRICE, now)).map(BestCouponResult::couponId).contains(3L);
    }

    @Test
    void 대상_쿠폰이_없으면_조회하지_않고_빈_결과다() {
        assertThat(useCase.execute(USER_ID, Set.of(), SALE_PRICE, now)).isEmpty();
        verifyNoInteractions(couponRepository);
    }

    @Test
    void 기존_쿠폰보다_유리한_신규_쿠폰만_가격_하락으로_판정한다() {
        coupons(fixed(1L, "1000"), fixed(2L, "1500"), fixed(3L, "2000"));
        final var change = useCase.compare(USER_ID, SALE_PRICE, Set.of(1L), SALE_PRICE, Set.of(1L, 2L, 3L), now);
        assertThat(change).hasValueSatisfying(drop -> {
            assertThat(drop.before()).isEqualByComparingTo("17000");
            assertThat(drop.after()).isEqualByComparingTo("16000");
            assertThat(drop.coupon().couponId()).isEqualTo(3L);
            assertThat(drop.expiredAt()).isEqualTo(now.plusDays(7));
        });
        when(couponStockPort.availability(3L, USER_ID)).thenReturn(Availability.SOLD_OUT);
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(2L), SALE_PRICE, Set.of(1L, 2L, 3L), now)).isEmpty();
        org.mockito.Mockito.reset(couponRepository);
        coupons(fixed(1L, "1000"), fixed(2L, "1000"));
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(1L), SALE_PRICE, Set.of(1L, 2L), now)).isEmpty();
    }

    @Test
    void 발송_직전_마지막_쿠폰을_다른_회원이_받으면_가격_하락을_취소한다() {
        final Coupon last = new Coupon(1L, "마지막", CouponType.FIXED_AMOUNT, BigDecimal.TEN, 1L, BigDecimal.ZERO,
            null, now.plusDays(1), 1, 0, now);
        coupons(last);
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now)).isPresent();
        final CouponIssuePolicy cached = CouponIssuePolicy.from(last);
        last.issue();
        doReturn(new CouponIssueState(cached, Stock.UNKNOWN)).when(couponCacheRepository).getOrLoad(eq(1L), any());
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now)).isEmpty();
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(), now)).isEmpty();
    }

    @Test
    void DB에_재고가_남아도_Redis에서_마감된_쿠폰은_가격_하락으로_알리지_않는다() {
        coupons(fixed(1L, "3000"));
        when(couponStockPort.availability(1L, USER_ID)).thenReturn(Availability.SOLD_OUT);

        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now)).isEmpty();
    }

    @Test
    void 발급을_접수한_쿠폰은_마지막_한_장이어도_보유_쿠폰으로_비교한다() {
        final Coupon accepted = fixed(1L, "3000");
        coupons(accepted, fixed(2L, "2000"));
        doReturn(new CouponIssueState(CouponIssuePolicy.from(accepted), Stock.EXHAUSTED)).when(couponCacheRepository)
            .getOrLoad(eq(1L), any());
        when(couponStockPort.availability(1L, USER_ID)).thenReturn(Availability.RESERVED);

        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(1L), SALE_PRICE, Set.of(1L, 2L), now)).isEmpty();
        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now))
            .hasValueSatisfying((final CouponPriceDrop drop) -> assertThat(drop.coupon().owned()).isTrue());
    }

    @Test
    void 이미_사용한_쿠폰은_접수_기록이_남아도_비교하지_않는다() {
        coupons(fixed(1L, "3000"));
        when(ownedCouponRepository.findIssuedCouponIds(USER_ID, Set.of(1L))).thenReturn(Set.of(1L));
        when(couponStockPort.availability(1L, USER_ID)).thenReturn(Availability.RESERVED);

        assertThat(useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now)).isEmpty();
    }

    @Test
    void 실시간_재고를_읽지_못하면_작업을_재시도하도록_예외를_전파한다() {
        coupons(fixed(1L, "3000"));
        when(couponStockPort.availability(1L, USER_ID)).thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> useCase.compare(USER_ID, SALE_PRICE, Set.of(), SALE_PRICE, Set.of(1L), now))
            .isInstanceOf(IllegalStateException.class);
    }

    private void coupons(final Coupon... coupons) {
        when(couponRepository.findActiveByIds(any())).thenAnswer((final var invocation) -> {
            final Collection<Long> ids = invocation.getArgument(0);
            return List.of(coupons).stream().filter((final Coupon coupon) -> ids.contains(coupon.id())).toList();
        });
    }

    private void owned(final Long couponId) {
        final OwnedCoupon ownedCoupon = ownedCoupon(couponId);
        when(ownedCouponRepository.findUsableByCouponIds(eq(USER_ID), any(), eq(now))).thenReturn(List.of(ownedCoupon));
        when(ownedCouponRepository.existsByUserIdAndCouponId(USER_ID, couponId)).thenReturn(true);
    }

    private OwnedCoupon ownedCoupon(final Long couponId) {
        return new OwnedCoupon(USER_ID, couponId, OwnedCouponStatus.ISSUED, 1L, 0L);
    }

    private Coupon fixed(final Long id, final String discount) {
        return coupon(id, CouponType.FIXED_AMOUNT, discount, "0", now.minusDays(1), now.plusDays(7));
    }

    private Coupon percent(final Long id, final String rate) {
        return coupon(id, CouponType.PERCENT_RATE, rate, "0", now.minusDays(1), now.plusDays(7));
    }

    private Coupon coupon(
        final Long id,
        final CouponType type,
        final String discount,
        final String minOrderAmount,
        final LocalDateTime startsAt,
        final LocalDateTime expiredAt
    ) {
        return new Coupon(id, "쿠폰" + id, type, new BigDecimal(discount), 1L, new BigDecimal(minOrderAmount), null, expiredAt, 100, 0,
            startsAt);
    }
}
