package com.book.core.product.application.service;

import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetProductDetailCouponIdsUseCase;
import com.book.core.product.application.command.GetProductCouponPriceCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.result.ProductCouponPriceResult;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.usecase.CreateProductRestockUseCase;
import com.book.core.product.application.usecase.DeactivateProductUseCase;
import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import com.book.core.product.application.usecase.GetProductDetailForDisplayUseCase;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import com.book.core.product.application.usecase.GetProductStockUseCase;
import com.book.core.product.application.usecase.GetProductsUseCase;
import com.book.core.product.application.usecase.GetReceivableRestocksUseCase;
import com.book.core.product.application.usecase.InvalidateProductCacheUseCase;
import com.book.core.product.application.usecase.InvalidateProductPopularityListCacheUseCase;
import com.book.core.product.application.usecase.GetRestockCandidatesUseCase;
import com.book.core.product.application.usecase.ReceiveProductRestockUseCase;
import com.book.core.product.application.usecase.RefreshProductPopularitySnapshotUseCase;
import com.book.core.product.application.usecase.RecordProductViewUseCase;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {
    private final GetProductDetailUseCase getProductDetailUseCase;
    private final GetProductsUseCase getProductsUseCase;
    private final RefreshProductPopularitySnapshotUseCase refreshProductPopularitySnapshotUseCase;
    private final GetCouponTargetsUseCase couponTargetReader;
    private final GetProductDetailCouponIdsUseCase detailCouponIdReader;
    private final GetBestCouponUseCase bestCouponReader;
    private final GetRestockCandidatesUseCase getRestockCandidatesUseCase;
    private final CreateProductRestockUseCase createProductRestockUseCase;
    private final GetReceivableRestocksUseCase getReceivableRestocksUseCase;
    private final ReceiveProductRestockUseCase receiveProductRestockUseCase;
    private final GetProductDetailForDisplayUseCase getProductDetailForDisplayUseCase;
    private final GetProductStockUseCase getProductStockUseCase;
    private final DeactivateProductUseCase deactivateProductUseCase;
    private final InvalidateProductCacheUseCase invalidateProductCacheUseCase;
    private final InvalidateProductPopularityListCacheUseCase invalidateProductPopularityListCacheUseCase;
    private final RecordProductViewUseCase recordProductViewUseCase;

    public ProductDetailWithoutStock getProductDetail(final GetProductDetailCommand command) {
        final ProductDetail detail = getProductDetailForDisplayUseCase.execute(command.productId());
        final ProductDetailWithoutStock result = new ProductDetailWithoutStock(detail, detailCouponIdReader.execute(detail.productId()));
        if (command.userId() != null) {
            try {
                recordProductViewUseCase.execute(command.userId(), command.productId());
            } catch (final RuntimeException exception) {
                log.warn("[PRODUCT] 상세 조회 기록 실패. productId={}, cause={}", command.productId(), exception.getClass().getSimpleName());
            }
        }
        return result;
    }

    public int getProductStock(final GetProductDetailCommand command) {
        return getProductStockUseCase.execute(command.productId());
    }

    public void deactivateProduct(final DeactivateProductCommand command) {
        deactivateProductUseCase.execute(command);
        // 커밋 후 지웁니다. 지우기 전에 조회를 시작한 요청은 세대 키가 없어 캐시에 저장하지 못합니다.
        invalidateProductCacheUseCase.execute(command.productId());
    }

    public ProductCouponPriceResult getCouponPrice(final GetProductCouponPriceCommand command) {
        final GetProductDetailResult product = getProductDetailUseCase.execute(new GetProductDetailCommand(command.productId()));
        final Set<Long> couponIds = couponTargetReader.execute(List.of(product.productId()));
        final BigDecimal discountedPrice = product.discountedPrice();
        return bestCouponReader.execute(command.userId(), couponIds, discountedPrice, LocalDateTime.now())
            .map((final BestCouponResult coupon) -> ProductCouponPriceResult.of(discountedPrice, coupon))
            .orElseGet(() -> ProductCouponPriceResult.withoutCoupon(discountedPrice));
    }

    public GetProductsResult getProducts(final GetProductsCommand command) {
        return getProductsUseCase.execute(command);
    }

    public void refreshProductPopularitySnapshot() {
        refreshProductPopularitySnapshotUseCase.execute();
        // 커밋 후 인기순 목록 세대 키를 지워 다음 조회부터 새 스냅샷을 반영합니다.
        invalidateProductPopularityListCacheUseCase.execute();
    }

    public List<Long> getRestockCandidates() {
        return getRestockCandidatesUseCase.execute();
    }

    public boolean createRestock(final Long productId) {
        return createProductRestockUseCase.execute(productId);
    }

    public List<Long> getReceivableRestocks() {
        return getReceivableRestocksUseCase.execute(LocalDateTime.now());
    }

    public boolean receiveRestock(final Long restockId) {
        return receiveProductRestockUseCase.execute(restockId, LocalDateTime.now());
    }
}
