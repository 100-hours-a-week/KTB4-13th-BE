package com.book.core.auth.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.config.observation.SecurityObservationSettings;

class SecurityConfigurationTest {
    @Test
    void 필터_메트릭만_끄고_인증과_인가_메트릭은_유지한다() {
        final SecurityObservationSettings settings = new SecurityConfiguration().securityObservationSettings();

        assertThat(settings.shouldObserveRequests()).isFalse();
        assertThat(settings.shouldObserveAuthentications()).isTrue();
        assertThat(settings.shouldObserveAuthorizations()).isTrue();
    }
}
