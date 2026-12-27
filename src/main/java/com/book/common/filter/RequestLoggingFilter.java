package com.book.common.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * API 요청 처리 결과를 기록하며, 요청 정보는 구조화된 로그에 MDC 필드로 전달합니다.
 */
@Component
public class RequestLoggingFilter extends OncePerRequestFilter {
    static final long SLOW_REQUEST_THRESHOLD_MS = 500L;
    private static final int ERROR_STATUS_THRESHOLD = 400;
    private static final String LOG_MESSAGE = "[HTTP_REQUEST] 요청 처리가 완료되었습니다. method={} uri={} status={} requestDurationMs={}";
    private static final Logger LOGGER = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(
        final HttpServletRequest request,
        final HttpServletResponse response,
        final FilterChain filterChain
    ) throws ServletException, IOException {
        final long startTime = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            logCompletion(request, response, (System.nanoTime() - startTime) / 1_000_000L);
        }
    }

    private static void logCompletion(
        final HttpServletRequest request,
        final HttpServletResponse response,
        final long requestDurationMs
    ) {
        final int status = response.getStatus();
        final boolean infoTarget = status >= ERROR_STATUS_THRESHOLD || requestDurationMs >= SLOW_REQUEST_THRESHOLD_MS;
        if (infoTarget) {
            if (!LOGGER.isInfoEnabled()) {
                return;
            }
            writeWithMdc(request, status, requestDurationMs, true);
            return;
        }
        if (LOGGER.isDebugEnabled()) {
            writeWithMdc(request, status, requestDurationMs, false);
        }
    }

    private static void writeWithMdc(
        final HttpServletRequest request,
        final int status,
        final long requestDurationMs,
        final boolean infoLevel
    ) {
        MDC.put("requestDurationMs", Long.toString(requestDurationMs));
        MDC.put("responseStatus", Integer.toString(status));
        try {
            if (infoLevel) {
                LOGGER.info(LOG_MESSAGE, request.getMethod(), request.getRequestURI(), status, requestDurationMs);
            } else {
                LOGGER.debug(LOG_MESSAGE, request.getMethod(), request.getRequestURI(), status, requestDurationMs);
            }
        } finally {
            MDC.remove("requestDurationMs");
            MDC.remove("responseStatus");
        }
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) throws ServletException {
        final String uri = request.getRequestURI();
        return uri.startsWith("/actuator") || uri.startsWith("/swagger-ui") || uri.startsWith("/v3/api-docs");
    }
}
