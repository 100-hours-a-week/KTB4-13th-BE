package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.command.ProductListCursor;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.port.ProductPopularityListCache;
import com.book.core.product.application.port.ProductRepositoryPort;
import com.book.core.product.application.result.GetProductItemResult;
import com.book.core.product.application.result.GetProductsResult;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@UseCase
@RequiredArgsConstructor
public class GetProductsUseCase {
    private final ProductRepositoryPort productRepository;
    private final ProductPopularityListCache popularityListCache;
    private final PlatformTransactionManager transactionManager;

    public GetProductsResult execute(final GetProductsCommand command) {
        final int pageSize = command.pageSize();
        final int fetchSize;
        try {
            fetchSize = Math.addExact(pageSize, 1);
        } catch (ArithmeticException exception) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }

        if (isCacheablePopularityFirstPage(command)) {
            return popularityListCache.getFirstPage(command.categoryId(), pageSize, () -> loadProducts(command, pageSize, fetchSize));
        }
        return loadProducts(command, pageSize, fetchSize);
    }

    private boolean isCacheablePopularityFirstPage(final GetProductsCommand command) {
        return command.sort() == ProductListSort.POPULARITY && command.cursor() == null && command.publishedFrom() == null
            && command.publishedTo() == null;
    }

    private GetProductsResult loadProducts(final GetProductsCommand command, final int pageSize, final int fetchSize) {
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        return transaction.execute((final TransactionStatus status) -> queryProducts(command, pageSize, fetchSize));
    }

    private GetProductsResult queryProducts(final GetProductsCommand command, final int pageSize, final int fetchSize) {
        final var products = productRepository.findActiveProducts(command.categoryId(), command.publishedFrom(), command.publishedTo(),
            command.sort(), command.cursor(), fetchSize);
        final boolean hasNext = products.size() > pageSize;
        final var page = products.stream().limit(pageSize).toList();
        final var items = page.stream().map(item -> GetProductItemResult.from(item.product())).toList();
        final String nextCursor;
        if (!hasNext) {
            nextCursor = null;
        } else {
            final var lastItem = page.getLast();
            if (command.sort() == ProductListSort.POPULARITY) {
                nextCursor =
                    new ProductListCursor(lastItem.product().id(), lastItem.salesQuantity(), lastItem.reviewCount(), lastItem.reviewRate())
                        .toPopularityToken();
            } else {
                nextCursor = String.valueOf(lastItem.product().id());
            }
        }
        return GetProductsResult.of(items, nextCursor);
    }
}
