package com.book.core.auth.infrastructure.security;

import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.observation.SecurityObservationSettings;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    SecurityObservationSettings securityObservationSettings() {
        // 필터마다 메트릭을 기록하면 요청당 CPU 비용이 큽니다. HTTP 요청·인증·인가 메트릭은 그대로 남습니다.
        return SecurityObservationSettings.withDefaults().shouldObserveRequests(false).build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
        final HttpSecurity http,
        @Qualifier("serviceJwtDecoder") final JwtDecoder serviceJwtDecoder,
        final JwtAuthenticationEntryPoint authenticationEntryPoint,
        final CorsConfigurationSource corsConfigurationSource,
        final CheckUserRestrictionUseCase checkUserRestrictionUseCase,
        @Value("${coupon.admin.user-ids:}") final Set<String> couponAdminUserIds,
        @Value("${product.admin.user-ids:}") final Set<String> productAdminUserIds
    ) throws Exception {
        http.cors(cors -> cors.configurationSource(corsConfigurationSource)).csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(authorize -> authorize.requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                .requestMatchers(HttpMethod.GET, "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/items", "/api/v1/categories", "/api/v1/products/*",
                    "/api/v1/products/*/coupon-price",
                    "/api/v1/search")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/products/*/stock").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/coupons", "/api/v1/reviews", "/api/v1/reviews/count").permitAll()
                .requestMatchers(HttpMethod.POST, "/admin-api/v1/coupons").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/*/login", "/api/v1/auth/*/signup", "/api/v1/auth/reissue").permitAll()
                .requestMatchers(HttpMethod.POST, "/admin-api/v1/coupons/issuance-dlt/replay")
                .access((authentication, context) -> new AuthorizationDecision(
                    authentication.get() instanceof JwtAuthenticationToken token && couponAdminUserIds.contains(token.getName())))
                .requestMatchers(HttpMethod.DELETE, "/admin-api/v1/products/*")
                .access((authentication, context) -> new AuthorizationDecision(
                    authentication.get() instanceof JwtAuthenticationToken token && productAdminUserIds.contains(token.getName())))
                .anyRequest().authenticated())
            .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(authenticationEntryPoint))
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.decoder(serviceJwtDecoder)
                    .jwtAuthenticationConverter(new RestrictedUserJwtAuthenticationConverter(checkUserRestrictionUseCase)))
                .authenticationEntryPoint(authenticationEntryPoint));
        return http.build();
    }
}
