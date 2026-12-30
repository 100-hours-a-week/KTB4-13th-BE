package com.book.core.product.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetProductDetailCouponIdsUseCase;
import java.math.BigDecimal;
import java.util.Set;

import com.book.core.product.application.command.GetProductCouponPriceCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.command.ProductListCursor;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import com.book.core.product.application.usecase.GetProductDetailForDisplayUseCase;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.usecase.DeactivateProductUseCase;
import com.book.core.product.application.usecase.GetProductStockUseCase;
import com.book.core.product.application.usecase.RecordProductViewUseCase;
import com.book.core.product.application.usecase.InvalidateProductCacheUseCase;
import com.book.core.product.application.usecase.InvalidateProductPopularityListCacheUseCase;
import com.book.core.product.application.usecase.GetProductsUseCase;
import com.book.core.product.application.usecase.CreateProductRestockUseCase;
import com.book.core.product.application.usecase.GetReceivableRestocksUseCase;
import com.book.core.product.application.usecase.GetRestockCandidatesUseCase;
import com.book.core.product.application.usecase.ReceiveProductRestockUseCase;
import com.book.core.product.application.usecase.RefreshProductPopularitySnapshotUseCase;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class ProductServiceTest {
    private final GetProductDetailUseCase useCase = mock(GetProductDetailUseCase.class);
    private final GetProductDetailForDisplayUseCase detailReader = mock(GetProductDetailForDisplayUseCase.class);
    private final GetProductStockUseCase stockReader = mock(GetProductStockUseCase.class);
    private final DeactivateProductUseCase deactivateProductUseCase = mock(DeactivateProductUseCase.class);
    private final InvalidateProductCacheUseCase invalidateProductCacheUseCase = mock(InvalidateProductCacheUseCase.class);
    private final InvalidateProductPopularityListCacheUseCase invalidateProductPopularityListCacheUseCase =
        mock(InvalidateProductPopularityListCacheUseCase.class);
    private final GetProductsUseCase getProductsUseCase = mock(GetProductsUseCase.class);
    private final RefreshProductPopularitySnapshotUseCase refreshProductPopularitySnapshotUseCase =
        mock(RefreshProductPopularitySnapshotUseCase.class);
    private final GetProductDetailCouponIdsUseCase detailCouponIdReader = mock(GetProductDetailCouponIdsUseCase.class);
    private final GetCouponTargetsUseCase couponTargetReader = mock(GetCouponTargetsUseCase.class);
    private final GetBestCouponUseCase bestCouponReader = mock(GetBestCouponUseCase.class);
    private final RecordProductViewUseCase viewRecorder = mock(RecordProductViewUseCase.class);
    private final ProductService productService = new ProductService(useCase, getProductsUseCase, refreshProductPopularitySnapshotUseCase,
        couponTargetReader, detailCouponIdReader, bestCouponReader, mock(GetRestockCandidatesUseCase.class),
        mock(CreateProductRestockUseCase.class),
        mock(GetReceivableRestocksUseCase.class), mock(ReceiveProductRestockUseCase.class),
        detailReader, stockReader, deactivateProductUseCase, invalidateProductCacheUseCase, invalidateProductPopularityListCacheUseCase,
        viewRecorder);

    @Test
    void 상품_상세에_관련_활성_쿠폰_ID만_연결한다() {
        final var command = new GetProductDetailCommand(20L);
        final ProductDetail detail = new ProductDetail(20L, "상품명", null, "작가", "출판사", java.time.LocalDate.of(2026, 1, 1), "소설", null,
            BigDecimal.TEN, BigDecimal.ONE);
        when(detailReader.execute(20L)).thenReturn(detail);
        when(detailCouponIdReader.execute(20L)).thenReturn(List.of(10L));

        assertThat(productService.getProductDetail(command)).isEqualTo(new ProductDetailWithoutStock(detail, List.of(10L)));

        final InOrder order = inOrder(detailReader, detailCouponIdReader);
        order.verify(detailReader).execute(20L);
        order.verify(detailCouponIdReader).execute(20L);
        verifyNoInteractions(stockReader, viewRecorder);
    }

    @Test
    void 로그인_회원의_조회_기록_저장이_실패해도_상세를_반환한다() {
        final ProductDetail detail = new ProductDetail(20L, "상품명", null, "작가", "출판사", java.time.LocalDate.of(2026, 1, 1), "소설", null,
            BigDecimal.TEN, BigDecimal.ONE);
        when(detailReader.execute(20L)).thenReturn(detail);
        org.mockito.Mockito.doThrow(new IllegalStateException()).when(viewRecorder).execute(42L, 20L);

        assertThat(productService.getProductDetail(new GetProductDetailCommand(20L, 42L)).detail()).isEqualTo(detail);
        verify(viewRecorder).execute(42L, 20L);
    }

    @Test
    void 상품을_비활성화한_뒤_캐시를_지운다() {
        final DeactivateProductCommand command = new DeactivateProductCommand(20L);

        productService.deactivateProduct(command);

        final InOrder order = inOrder(deactivateProductUseCase, invalidateProductCacheUseCase);
        order.verify(deactivateProductUseCase).execute(command);
        order.verify(invalidateProductCacheUseCase).execute(20L);
    }

    @Test
    void 비활성화에_실패하면_캐시를_지우지_않는다() {
        final DeactivateProductCommand command = new DeactivateProductCommand(20L);
        doThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND)).when(deactivateProductUseCase).execute(command);

        assertThatThrownBy(() -> productService.deactivateProduct(command)).isInstanceOf(CoreException.class);

        verifyNoInteractions(invalidateProductCacheUseCase);
    }

    @Test
    void 상품이_없으면_쿠폰을_조회하지_않는다() {
        final var command = new GetProductDetailCommand(20L);
        when(detailReader.execute(20L)).thenThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
        assertThatThrownBy(() -> productService.getProductDetail(command)).isInstanceOf(CoreException.class);
        verifyNoInteractions(stockReader, detailCouponIdReader);
    }

    @Test
    void 상품_목록_조회를_UseCase에_위임한다() {
        final var command =
            new GetProductsCommand(null, null, null, ProductListSort.POPULARITY, new ProductListCursor(31L, 4L, 0L, BigDecimal.ZERO), 20);
        final var result = GetProductsResult.of(List.of(), null);
        when(getProductsUseCase.execute(command)).thenReturn(result);

        assertThat(productService.getProducts(command)).isSameAs(result);

        verify(getProductsUseCase).execute(command);
    }

    @Test
    void 인기_스냅샷을_갱신한_뒤_인기순_목록_캐시를_무효화한다() {
        productService.refreshProductPopularitySnapshot();

        final InOrder order = inOrder(refreshProductPopularitySnapshotUseCase, invalidateProductPopularityListCacheUseCase);
        order.verify(refreshProductPopularitySnapshotUseCase).execute();
        order.verify(invalidateProductPopularityListCacheUseCase).execute();
    }

    @Test
    void 인기_스냅샷_갱신에_실패하면_인기순_목록_캐시를_무효화하지_않는다() {
        doThrow(new IllegalStateException("DB 오류")).when(refreshProductPopularitySnapshotUseCase).execute();

        assertThatThrownBy(() -> productService.refreshProductPopularitySnapshot()).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(invalidateProductPopularityListCacheUseCase);
    }

    @Test
    void 쿠폰_적용가는_판매가에서_가장_유리한_쿠폰_할인액을_뺀다() {
        when(useCase.execute(new GetProductDetailCommand(20L))).thenReturn(detail(new BigDecimal("18000")));
        when(couponTargetReader.execute(List.of(20L))).thenReturn(Set.of(10L));
        when(bestCouponReader.execute(eq(42L), eq(Set.of(10L)), eq(new BigDecimal("18000")), any()))
            .thenReturn(Optional.of(new BestCouponResult(10L, "상품 쿠폰", new BigDecimal("1800"), true)));

        final var actual = productService.getCouponPrice(new GetProductCouponPriceCommand(20L, 42L));

        assertThat(actual.discountedPrice()).isEqualByComparingTo("18000");
        assertThat(actual.couponAppliedPrice()).isEqualByComparingTo("16200");
        assertThat(actual.discountAmount()).isEqualByComparingTo("1800");
        assertThat(actual.couponId()).isEqualTo(10L);
        assertThat(actual.couponName()).isEqualTo("상품 쿠폰");
        assertThat(actual.owned()).isTrue();
    }

    @Test
    void 적용할_쿠폰이_없으면_쿠폰_적용가는_판매가와_같다() {
        when(useCase.execute(new GetProductDetailCommand(20L))).thenReturn(detail(new BigDecimal("18000")));
        when(couponTargetReader.execute(List.of(20L))).thenReturn(Set.of());
        when(bestCouponReader.execute(eq(null), eq(Set.of()), eq(new BigDecimal("18000")), any())).thenReturn(Optional.empty());

        final var actual = productService.getCouponPrice(new GetProductCouponPriceCommand(20L, null));

        assertThat(actual.couponAppliedPrice()).isEqualByComparingTo("18000");
        assertThat(actual.discountAmount()).isEqualByComparingTo("0");
        assertThat(actual.couponId()).isNull();
        assertThat(actual.couponName()).isNull();
        assertThat(actual.owned()).isNull();
    }

    @Test
    void 상품이_없으면_쿠폰_적용가를_계산하지_않는다() {
        when(useCase.execute(new GetProductDetailCommand(20L))).thenThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND));

        assertThatThrownBy(() -> productService.getCouponPrice(new GetProductCouponPriceCommand(20L, 42L)))
            .isInstanceOf(CoreException.class);
        verifyNoInteractions(couponTargetReader, bestCouponReader);
    }

    private GetProductDetailResult detail(final BigDecimal discountedPrice) {
        return new GetProductDetailResult(20L, "상품명", null, "작가", "출판사", java.time.LocalDate.of(2026, 1, 1), "소설", null,
            new BigDecimal("20000"), discountedPrice, 0L, BigDecimal.ZERO, 1, List.of());
    }
}
