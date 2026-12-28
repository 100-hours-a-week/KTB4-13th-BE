package com.book.core.auth.api.converter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.BusinessException;
import com.book.common.exception.ErrorCode;
import com.book.core.auth.api.cookie.RefreshTokenCookieFactory;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.junit.jupiter.params.provider.ValueSource;

class AuthCommandConverterTest {
    private final AuthCommandConverter converter = new AuthCommandConverter();
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @Test
    void 다른_쿠키_사이에서_리프레시_토큰을_찾는다() {
        request.setCookies(
            new Cookie("session", "other"), new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, "refresh-token"),
            new Cookie("theme", "dark"));

        assertThat(converter.toAuthReissueCommand(request).refreshToken()).isEqualTo("refresh-token");
    }

    @Test
    void 같은_이름의_쿠키가_여러_개면_첫_값을_사용한다() {
        request.setCookies(
            new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, "first"), new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, "second"));

        assertThat(converter.toAuthReissueCommand(request).refreshToken()).isEqualTo("first");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", " token "})
    void 쿠키_값을_검증하거나_정규화하지_않고_Command로_전달한다(final String token) {
        request.setCookies(new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, token));

        assertThat(converter.toAuthReissueCommand(request).refreshToken()).isEqualTo(token);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestsWithoutRefreshToken")
    void 리프레시_쿠키가_없으면_기존_인증_오류를_던진다(final String scenario, final Cookie[] cookies) {
        request.setCookies(cookies);

        assertThatThrownBy(() -> converter.toAuthReissueCommand(request)).isInstanceOfSatisfying(BusinessException.class,
            (final BusinessException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));
    }

    private static Stream<Arguments> requestsWithoutRefreshToken() {
        return Stream.of(
            Arguments.of("쿠키 배열 null", null),
            Arguments.of("빈 쿠키 배열", new Cookie[0]),
            Arguments.of("다른 이름", new Cookie[] {new Cookie("session", "token")}),
            Arguments.of("첫 글자 대문자", new Cookie[] {new Cookie("RefreshToken", "token")}),
            Arguments.of("모두 소문자", new Cookie[] {new Cookie("refreshtoken", "token")}));
    }
}
