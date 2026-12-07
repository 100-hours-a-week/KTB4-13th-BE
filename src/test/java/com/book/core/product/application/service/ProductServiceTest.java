package com.book.core.product.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import java.math.BigDecimal;

import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.command.ProductListCursor;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.usecase.GetProductsUseCase;
import com.book.core.product.application.usecase.CreateProductRestockUseCase;
import com.book.core.product.application.usecase.GetReceivableRestocksUseCase;
import com.book.core.product.application.usecase.GetRestockCandidatesUseCase;
import com.book.core.product.application.usecase.ReceiveProductRestockUseCase;
import com.book.core.product.application.usecase.RefreshProductPopularitySnapshotUseCase;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProductServiceTest {
    private final ProductDetailReader productDetailReader = mock(ProductDetailReader.class);
    private final GetProductsUseCase getProductsUseCase = mock(GetProductsUseCase.class);
    private final RefreshProductPopularitySnapshotUseCase refreshProductPopularitySnapshotUseCase =
        mock(RefreshProductPopularitySnapshotUseCase.class);
    private final ProductCouponReader productCouponReader = mock(ProductCouponReader.class);
    private final ProductService productService = new ProductService(productDetailReader, getProductsUseCase,
        refreshProductPopularitySnapshotUseCase, productCouponReader, mock(GetRestockCandidatesUseCase.class),
        mock(CreateProductRestockUseCase.class),
        mock(GetReceivableRestocksUseCase.class), mock(ReceiveProductRestockUseCase.class));

    @Test
    void 상품_상세에_관련_활성_쿠폰_ID만_연결한다() {
        final var command = new GetProductDetailCommand(20L);
        final var result = new GetProductDetailResult(20L, "상품명", null, "작가", "출판사", java.time.LocalDate.of(2026, 1, 1), "소설", null,
            java.math.BigDecimal.TEN, java.math.BigDecimal.ONE, 0L, java.math.BigDecimal.ZERO, 1, List.of());
        when(productDetailReader.getProductDetail(command)).thenReturn(result);
        when(productCouponReader.getCouponIds(20L)).thenReturn(List.of(10L));
        final var actual = productService.getProductDetail(command);
        assertThat(actual).usingRecursiveComparison().ignoringFields("couponIds").isEqualTo(result);
        assertThat(actual.couponIds()).containsExactly(10L);
        final var order = inOrder(productDetailReader, productCouponReader);
        order.verify(productDetailReader).getProductDetail(command);
        order.verify(productCouponReader).getCouponIds(20L);
    }

    @Test
    void 상품이_없으면_쿠폰을_조회하지_않는다() {
        final var command = new GetProductDetailCommand(20L);
        when(productDetailReader.getProductDetail(command)).thenThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
        assertThatThrownBy(() -> productService.getProductDetail(command)).isInstanceOf(CoreException.class);
        verifyNoInteractions(productCouponReader);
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
    void 인기_스냅샷_갱신을_UseCase에_위임한다() {
        productService.refreshProductPopularitySnapshot();

        verify(refreshProductPopularitySnapshotUseCase).execute();
    }
}
