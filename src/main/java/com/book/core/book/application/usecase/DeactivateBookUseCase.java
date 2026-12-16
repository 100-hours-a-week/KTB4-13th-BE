package com.book.core.book.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.book.application.command.DeactivateBookCommand;
import com.book.core.book.application.event.BookDeactivated;
import com.book.core.book.application.port.BookRepositoryPort;
import com.book.core.book.domain.Book;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class DeactivateBookUseCase {
    private final BookRepositoryPort bookRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void execute(final DeactivateBookCommand command) {
        final Book book = bookRepository.findAllByIdIn(List.of(command.bookId())).stream().findFirst()
            .orElseThrow(() -> new CoreException(ErrorCode.BOOK_NOT_FOUND));
        if (book.isActive()) {
            book.delete();
        }
        eventPublisher.publishEvent(new BookDeactivated(book.id()));
    }
}
