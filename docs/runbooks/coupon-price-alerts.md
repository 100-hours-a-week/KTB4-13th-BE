# 관심 상품 쿠폰 가격 하락 알림

## 배포와 동작

1. Flyway V94를 적용한다. 마이그레이션 시점 이후 시작하는 기존 쿠폰은 스캔 대기열에 등록한다.
2. 쿠폰을 생성하는 모든 서버를 새 버전으로 전환한다. 전환 중에는 관리자 쿠폰 생성을 중지한다.
3. `app.price-alert.enabled` 기본값은 true다. false로 설정하면 대상 조회와 발송이 함께 멈춘다.
4. 관리자 쿠폰 생성 요청의 `productIds`와 `categoryIds`에 적용할 상품과 카테고리를 지정한다. 두 항목을 생략하면 알림을 만들지 않는다.

매분 시작한 쿠폰을 확인해 작업만 등록한다. 발송은 1초 간격 스케줄러가 전담한다. 두 작업은 한 번에 최대 약 10초 동안 실행한다.
상품과 회원 커서는 작업 등록과 함께 커밋한다.
장바구니와 나의 도서관은 작업 생성 시 활성 항목을 사용한다.
회원 커서가 0보다 크면 상품 커서는 처리 중인 상품이다. 0이면 상품 커서는 마지막으로 끝낸 상품이다.
상품 상세 조회는 로그인 회원·상품·날짜별로 처음과 마지막 조회 시각을 저장한다. 시작 시각 기준 직전 30일을 양 끝 포함해 조회한다.
작업 키는 시작 시각, 회원 ID, 상품 ID다. 같은 시각에 시작한 쿠폰은 함께 비교한다.
현재 재고, Redis의 쿠폰 잔여 수량, 보유 상태로 예상 구매가를 다시 계산한다.
발급 접수 후 저장을 기다리는 쿠폰은 보유 쿠폰으로 본다. Redis를 읽지 못하면 작업을 재시도한다.
가격 이력의 역대 최저가를 의미하지 않는다. 쿠폰은 회원이 직접 발급받는다.

## 처리 상태 확인

- `price.alert.delay`는 시작부터 알림 저장까지의 지연 시간이다. `price.alert.saved`는 저장한 건수다.
- `price.alert.failure`의 `result=retry`는 재시도 예약 건수, `result=failed`는 마지막 시도까지 실패한 건수다.
- `SENT`는 알림 저장 완료, `SKIPPED`는 재고나 쿠폰 조건 등으로 발송을 생략한 건이다.
- Redis 발행 실패 시 회원은 알림 목록을 다시 조회할 수 있다. 저장된 알림의 작업 상태는 SENT로 유지한다.

```sql
SELECT coupon_id, starts_at, product_cursor, user_cursor
FROM coupon_alert_scan WHERE completed = FALSE ORDER BY starts_at LIMIT 20;

SELECT state, COUNT(*) AS jobs, MIN(next_attempt_at) AS oldest
FROM price_alert_jobs GROUP BY state;
```

## 실패 건 복구

1. 로그에서 `[PRICE_ALERT]`와 작업 ID를 검색해 원인을 해결한다.
2. 최초 실패 후 10초, 1분, 5분 간격의 재시도를 모두 소진한 FAILED 작업을 확인한다.
3. 아래 쿼리에서 123을 확인한 작업 ID로 바꾼다. 쿠폰 시각과 같은 서비스 현지 시각을 사용한다.
4. UPDATE 결과가 1건인지 확인한다. 다음 처리에서 혜택이 사라진 작업은 SKIPPED로 끝난다.
5. 상태와 실패 지표를 다시 확인한다. 조회 커서는 그대로 유지한다.

```sql
SELECT id, starts_at, product_id, failures FROM price_alert_jobs WHERE id = 123 AND state = 'FAILED';

UPDATE price_alert_jobs
SET state = 'PENDING', failures = 0, next_attempt_at = starts_at
WHERE id = 123 AND state = 'FAILED';
```
