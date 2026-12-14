package com.book.core.product.application.service;

import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.product.application.command.GetProductCouponPriceCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.result.ProductCouponPriceResult;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import com.book.core.product.application.usecase.CreateProductRestockUseCase;
import com.book.core.product.application.usecase.GetProductDetailCouponIdsUseCase;
import com.book.core.product.application.usecase.GetProductDetailForDisplayUseCase;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import com.book.core.product.application.usecase.GetProductDisplayStockUseCase;
import com.book.core.product.application.usecase.GetProductsUseCase;
import com.book.core.product.application.usecase.GetReceivableRestocksUseCase;
import com.book.core.product.application.usecase.GetRestockCandidatesUseCase;
import com.book.core.product.application.usecase.ReceiveProductRestockUseCase;
import com.book.core.product.application.usecase.RefreshProductPopularitySnapshotUseCase;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProductService {
    private final GetProductDetailForDisplayUseCase getProductDetailForDisplayUseCase;
    private final GetProductDetailCouponIdsUseCase getProductDetailCouponIdsUseCase;
    private final GetProductsUseCase getProductsUseCase;
    private final RefreshProductPopularitySnapshotUseCase refreshProductPopularitySnapshotUseCase;
    private final GetCouponTargetsUseCase couponTargetReader;
    private final GetBestCouponUseCase bestCouponReader;
    private final GetProductDetailUseCase getProductDetailUseCase;
    private final GetRestockCandidatesUseCase getRestockCandidatesUseCase;
    private final CreateProductRestockUseCase createProductRestockUseCase;
    private final GetReceivableRestocksUseCase getReceivableRestocksUseCase;
    private final ReceiveProductRestockUseCase receiveProductRestockUseCase;
    private final GetProductDisplayStockUseCase getProductDisplayStockUseCase;

    public GetProductDetailResult getProductDetail(final GetProductDetailCommand command) {
        final var productId = command.productId();
        final var detail = getProductDetailForDisplayUseCase.execute(productId);
        final int stockQuantity = getProductDisplayStockUseCase.execute(productId);
        return GetProductDetailResult.from(detail, stockQuantity).withCouponIds(getProductDetailCouponIdsUseCase.execute(productId));
    }

    public ProductDetailWithoutStock getProductDetailWithoutStock(final GetProductDetailCommand command) {
        final var productId = command.productId();
        final var detail = getProductDetailForDisplayUseCase.execute(productId);
        return new ProductDetailWithoutStock(detail, getProductDetailCouponIdsUseCase.execute(productId));
    }

    public int getProductDisplayStock(final GetProductDetailCommand command) {
        return getProductDisplayStockUseCase.execute(command.productId());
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
