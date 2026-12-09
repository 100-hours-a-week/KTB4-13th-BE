package com.book.common.api;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Idempotency-Key 헤더의 형식을 검증합니다. 값이 없으면 통과하므로 필수 여부는 {@code @RequestHeader}로 정합니다. */
@Documented
@Pattern(regexp = "[A-Za-z0-9_-]{1,100}")
@Constraint(validatedBy = {})
@ReportAsSingleViolation
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface IdempotencyKey {
    String message() default "요청 키 형식이 올바르지 않습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
