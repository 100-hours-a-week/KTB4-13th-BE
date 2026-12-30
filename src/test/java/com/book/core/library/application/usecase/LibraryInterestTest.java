package com.book.core.library.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.library.application.command.AddLibraryBooksCommand;
import com.book.core.library.application.command.DeleteLibraryBooksCommand;
import com.book.core.library.application.port.UserLibraryBookRepositoryPort;
import com.book.core.library.domain.UserLibraryBook;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class LibraryInterestTest {
    private final UserLibraryBookRepositoryPort books = mock(UserLibraryBookRepositoryPort.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC);
    private final AddLibraryBooksUseCase add = new AddLibraryBooksUseCase(books, clock);

    @Test
    void 도서관을_비운_후_다시_담은_책만_활성_관심_상품으로_복구한다() {
        final LocalDateTime added = LocalDateTime.now(clock).minusMonths(1);
        final UserLibraryBook first = new UserLibraryBook(91L, 42L, 10L, added);
        final UserLibraryBook second = new UserLibraryBook(92L, 42L, 11L, added);
        when(books.findActiveByUserIdAndIds(42L, List.of(91L))).thenReturn(List.of(first));
        new DeleteLibraryBooksUseCase(books).execute(new DeleteLibraryBooksCommand(42L, List.of(91L, 91L)));
        assertThat(first.isActive()).isFalse();
        assertThat(second.isActive()).isTrue();

        when(books.findActiveByUserId(42L)).thenReturn(List.of(second));
        new DeleteAllLibraryBooksUseCase(books).execute(42L);
        assertThat(second.isActive()).isFalse();

        when(books.findByUserIdAndBookIds(42L, List.of(10L))).thenReturn(List.of(first));
        add.execute(new AddLibraryBooksCommand(42L, List.of(10L, 10L)));
        assertThat(first.isActive()).isTrue();
        assertThat(first.addedAt()).isEqualTo(LocalDateTime.now(clock));
        assertThat(second.isActive()).isFalse();
        verify(books).saveAll(List.of());
    }

    @Test
    void 관심_도서_추가_시_이미_활성인_책의_추가_시각을_보존한다() {
        final LocalDateTime added = LocalDateTime.now(clock).minusDays(1);
        final UserLibraryBook active = new UserLibraryBook(91L, 42L, 10L, added);
        when(books.findByUserIdAndBookIds(42L, List.of(10L, 11L))).thenReturn(List.of(active));
        add.execute(new AddLibraryBooksCommand(42L, List.of(11L, 10L)));
        assertThat(active.addedAt()).isEqualTo(added);
        verify(books).saveAll(org.mockito.ArgumentMatchers.argThat((final List<UserLibraryBook> saved) -> saved.size() == 1
            && saved.getFirst().bookId().equals(11L) && saved.getFirst().userId().equals(42L)));
    }
}
