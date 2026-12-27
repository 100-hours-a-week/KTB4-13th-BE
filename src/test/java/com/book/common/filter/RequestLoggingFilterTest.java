package com.book.common.filter;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestLoggingFilterTest {
    private final RequestLoggingFilter filter = new RequestLoggingFilter();
    private Logger logger;
    private Level previousLevel;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
        previousLevel = logger.getLevel();
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
        MDC.clear();
    }

    @Test
    void INFO_레벨에서는_빠른_정상_요청_로그를_생략한다() throws ServletException, IOException {
        logger.setLevel(Level.INFO);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products/1");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, (final ServletRequest req, final ServletResponse res) -> {
        });

        assertThat(appender.list).isEmpty();
        assertThat(MDC.get("requestDurationMs")).isNull();
        assertThat(MDC.get("responseStatus")).isNull();
    }

    @Test
    void INFO_레벨에서도_오류_상태_응답은_기록한다() throws ServletException, IOException {
        logger.setLevel(Level.INFO);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products/1");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(500);

        filter.doFilter(request, response, (final ServletRequest req, final ServletResponse res) -> {
        });

        assertThat(appender.list).hasSize(1);
        final ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        assertThat(event.getFormattedMessage()).contains("[HTTP_REQUEST]").contains("status=500");
        assertThat(event.getMDCPropertyMap()).containsEntry("responseStatus", "500").containsKey("requestDurationMs");
        assertThat(MDC.get("requestDurationMs")).isNull();
        assertThat(MDC.get("responseStatus")).isNull();
    }

    @Test
    void DEBUG_레벨에서는_빠른_정상_요청도_기록한다() throws ServletException, IOException {
        logger.setLevel(Level.DEBUG);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products/1");
        final MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, (final ServletRequest req, final ServletResponse res) -> {
        });

        assertThat(appender.list).hasSize(1);
        final ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
        assertThat(event.getFormattedMessage()).contains("[HTTP_REQUEST]").contains("status=200");
    }
}
