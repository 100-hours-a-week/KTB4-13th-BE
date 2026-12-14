package com.book.common.config.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

class AiConfigurationLoadingTest {
    @Test
    void 기본_프로파일에서_AI_기본값과_persistence_import를_함께_읽는다() {
        final MockEnvironment environment = environment();

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        assertDefaults(environment);
        assertThat(environment.getDefaultProfiles()).containsExactly("local");
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(environment.getProperty("spring.flyway.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:mysql://localhost:3306/book");
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "dev", "prod", "test"})
    void 프로파일별_설정이_AI_기본값을_유지한다(final String profile) {
        final MockEnvironment environment = environment().withProperty("spring.profiles.active", profile);

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        assertDefaults(environment);
        if (!"test".equals(profile)) {
            assertThat(environment.getProperty("app.profile-sync.kafka-group-id")).isEqualTo("book-profile-sync-v1-" + profile);
        } else {
            assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("create-drop");
        }
    }

    @Test
    void 기존_환경변수_이름으로_AI_설정을_덮어쓴다() {
        final MockEnvironment environment = environment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("testEnvironment", Map.of(
            "AI_BASE_URL", "http://environment-ai:8000", "AI_SERVICE_TOKEN", "test-token", "AI_FEED_REQUEST_TARGET_MAX_BYTES", "8192")));

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        final AiServerProperties properties = Binder.get(environment).bind("ai", AiServerProperties.class).get();
        assertThat(properties.baseUrl()).isEqualTo("http://environment-ai:8000");
        assertThat(properties.serviceToken()).isEqualTo("test-token");
        assertThat(environment.getProperty("ai.feed-request-target-max-bytes", Integer.class)).isEqualTo(8192);
    }

    @Test
    void 명시적_property가_YAML_기본값보다_우선한다() {
        final MockEnvironment environment = environment().withProperty("ai.base-url", "http://explicit-ai:8000")
            .withProperty("ai.service-token", "explicit-token").withProperty("ai.feed-request-target-max-bytes", "2048");

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        assertThat(environment.getProperty("ai.base-url")).isEqualTo("http://explicit-ai:8000");
        assertThat(environment.getProperty("ai.service-token")).isEqualTo("explicit-token");
        assertThat(environment.getProperty("ai.feed-request-target-max-bytes", Integer.class)).isEqualTo(2048);
    }

    @Test
    void 외부_프로파일_YAML이_AI_설정을_덮어쓴다(@TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("application-review.yml"), """
            ai:
              base-url: http://profile-ai:8000
              service-token: profile-token
              feed-request-target-max-bytes: 1024
            """);
        final MockEnvironment environment = environment().withProperty("spring.profiles.active", "review")
            .withProperty("spring.config.additional-location", directory.toUri().toString());

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        assertThat(environment.getProperty("ai.base-url")).isEqualTo("http://profile-ai:8000");
        assertThat(environment.getProperty("ai.service-token")).isEqualTo("profile-token");
        assertThat(environment.getProperty("ai.feed-request-target-max-bytes", Integer.class)).isEqualTo(1024);
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @ParameterizedTest
    @ValueSource(strings = {"first,second", "second,first"})
    void 여러_프로파일에서는_뒤에_명시한_AI_설정이_우선한다(final String profiles, @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("application-first.yml"), "ai:\n  base-url: http://first-ai:8000\n");
        Files.writeString(directory.resolve("application-second.yml"), "ai:\n  base-url: http://second-ai:8000\n");
        final MockEnvironment environment = environment().withProperty("spring.profiles.active", profiles)
            .withProperty("spring.config.additional-location", directory.toUri().toString());

        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        final String lastProfile = profiles.substring(profiles.lastIndexOf(',') + 1);
        assertThat(environment.getProperty("ai.base-url")).isEqualTo("http://" + lastProfile + "-ai:8000");
    }

    private MockEnvironment environment() {
        return new MockEnvironment().withProperty("spring.config.location", "classpath:/");
    }

    private void assertDefaults(final MockEnvironment environment) {
        final AiServerProperties properties = Binder.get(environment).bind("ai", AiServerProperties.class).get();
        assertThat(properties.baseUrl()).isEmpty();
        assertThat(properties.serviceToken()).isEmpty();
        assertThat(environment.getProperty("ai.feed-request-target-max-bytes", Integer.class)).isEqualTo(4096);
    }
}
