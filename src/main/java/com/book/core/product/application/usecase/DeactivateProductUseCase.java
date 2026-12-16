package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.event.ProductDeactivated;
import com.book.core.product.application.port.ProductRepositoryPort;
import com.book.core.product.domain.Product;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class DeactivateProductUseCase {
    private final ProductRepositoryPort productRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void execute(final DeactivateProductCommand command) {
        final Product product = productRepository.findByIds(List.of(command.productId())).stream().findFirst()
            .orElseThrow(() -> new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
        if (product.isActive()) {
            product.delete();
        }
        eventPublisher.publishEvent(new ProductDeactivated(product.id()));
    }
}
