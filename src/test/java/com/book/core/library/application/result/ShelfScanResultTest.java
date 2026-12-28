package com.book.core.library.application.result;

import static org.assertj.core.api.Assertions.assertThat;

import com.book.core.library.application.result.ShelfScanResult.Book;
import com.book.core.library.application.result.ShelfScanResult.Item;
import com.book.core.library.application.result.ShelfScanResult.Spine;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ShelfScanResultTest {
    @Test
    void ISBN으로_BE_도서_ID를_덮어쓰고_나머지_결과와_순서를_유지한다() {
        final List<Spine> spines = List.of(new Spine(1, List.of(List.of(0.1, 0.2))));
        final Item first = new Item("FOUND", "첫 책", book(900L, "9788900000011"), spines);
        final Item second = new Item("FOUND", "두 번째 책", book(901L, "9788900000028"), List.of());
        final ShelfScanResult scan = new ShelfScanResult("shelf", List.of(first, second));

        final ShelfScanResult result = scan.withBookIds(Map.of("9788900000011", 101L, "9788900000028", 102L));

        assertThat(result).isEqualTo(new ShelfScanResult("shelf", List.of(
            new Item("FOUND", "첫 책", book(101L, "9788900000011"), spines),
            new Item("FOUND", "두 번째 책", book(102L, "9788900000028"), List.of()))));
        assertThat(scan.items()).containsExactly(first, second);
    }

    @Test
    void 책이_없으면_인식_상태와_읽은_글자를_그대로_전달한다() {
        final Item item = new Item("NOT_FOUND", "읽은 글자", null, List.of());
        final ShelfScanResult scan = new ShelfScanResult("cover", List.of(item));

        assertThat(scan.withBookIds(Map.of())).isEqualTo(scan);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "9788900000011")
    void ISBN이_없거나_연결되지_않으면_기존_AI_bookId를_비운다(final String isbn) {
        final ShelfScanResult scan = new ShelfScanResult("cover", List.of(new Item("FOUND", "책", book(900L, isbn), List.of())));

        assertThat(scan.withBookIds(Map.of())).isEqualTo(
            new ShelfScanResult("cover", List.of(new Item("FOUND", "책", book(null, isbn), List.of()))));
    }

    @Test
    void 빈_인식_목록은_그대로_전달한다() {
        final ShelfScanResult scan = new ShelfScanResult("none", List.of());

        assertThat(scan.withBookIds(Map.of())).isEqualTo(scan);
    }

    private static Book book(final Long bookId, final String isbn) {
        return new Book(bookId, isbn, "제목", "저자", "출판사", 2020, "https://example.com/cover.jpg");
    }
}
