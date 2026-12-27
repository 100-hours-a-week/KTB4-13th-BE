package com.book.common.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * API 요청에 대한 MDC(Mapped Diagnostic Context)를 설정하는 필터입니다. 요청 ID, HTTP 메서드, 요청 URI를 로깅에 활용합니다.
 */
@Component
public class RequestMdcFilter extends OncePerRequestFilter {
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String REQUEST_ID_MDC_KEY = "requestId";
    public static final String REQUEST_METHOD_MDC_KEY = "requestMethod";
    public static final String REQUEST_URI_MDC_KEY = "requestUri";
    private static final int MAX_REQUEST_ID_LENGTH = 64;
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    @Override
    protected void doFilterInternal(
        final HttpServletRequest request,
        final HttpServletResponse response,
        final FilterChain filterChain
    ) throws ServletException, IOException {
        final String requestId = resolveRequestId(request);
        MDC.put(REQUEST_ID_MDC_KEY, requestId);
        MDC.put(REQUEST_METHOD_MDC_KEY, request.getMethod());
        MDC.put(REQUEST_URI_MDC_KEY, request.getRequestURI());

        try {
            response.setHeader(REQUEST_ID_HEADER, requestId);
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(REQUEST_URI_MDC_KEY);
            MDC.remove(REQUEST_METHOD_MDC_KEY);
            MDC.remove(REQUEST_ID_MDC_KEY);
        }
    }

    private static String resolveRequestId(final HttpServletRequest request) {
        final String header = request.getHeader(REQUEST_ID_HEADER);
        if (isValidRequestId(header)) {
            return header;
        }
        final ThreadLocalRandom random = ThreadLocalRandom.current();
        return HEX_FORMAT.toHexDigits(random.nextLong()) + HEX_FORMAT.toHexDigits(random.nextLong());
    }

    private static boolean isValidRequestId(final String header) {
        if (header == null || header.isEmpty() || header.length() > MAX_REQUEST_ID_LENGTH) {
            return false;
        }
        for (int index = 0; index < header.length(); index++) {
            if (!isAllowedChar(header.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllowedChar(final char ch) {
        final boolean isDigit = ch >= '0' && ch <= '9';
        final boolean isLower = ch >= 'a' && ch <= 'z';
        final boolean isUpper = ch >= 'A' && ch <= 'Z';
        return isDigit || isLower || isUpper || ch == '-' || ch == '_' || ch == '.';
    }
}
