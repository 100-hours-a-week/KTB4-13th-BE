# 신간 도서 등록 배치 운영

신간 등록 배치는 매일 새벽 3시(Asia/Seoul)에 국립중앙도서관 목록에서 최근 30일 신간 후보를 모으고, 정보나루에서 상세를 조회해 도서를 등록합니다. 서버가 여러 대여도 ShedLock으로 한 서버만 실행합니다. 상세 조회는 일시 실패일 때 한 번만 다시 시도하며, 다시 시도한 호출도 하루 호출 한도에서 차감합니다. [스케줄러](../../src/main/java/com/book/core/book/infrastructure/scheduler/NewBookImportScheduler.java), [상세 조회](../../src/main/java/com/book/core/book/application/usecase/FindNewBookDetailUseCase.java)

## 환경변수

배포 스크립트는 서버의 `<deploy-dir>/.env.production`을 `docker compose --env-file`로 읽습니다. `--env-file`은 compose 파일의 `${...}` 치환에만 쓰이므로, 운영 compose의 백엔드 서비스 `environment:` 또는 `env_file:`로 아래 변수가 컨테이너에 전달되는지 확인합니다. [배포 스크립트](../../scripts/deploy_backend.sh), [설정](../../src/main/resources/application.yaml)

| 변수 | 운영 값 | 기본값 | 설명 |
|---|---|---|---|
| `NEW_BOOK_IMPORT_ENABLED` | `true` | `false` | `false`면 스케줄러 빈을 만들지 않습니다. |
| `NATIONAL_LIBRARY_ISBN_API_KEY` | 국립중앙도서관 키 | 없음 | 배치를 켠 상태에서 비어 있으면 앱이 시작되지 않습니다. |
| `JEONGBO_NARU_API_KEY` | 정보나루 키 | 없음 | 이전 이름 `DATA_FOR_LIBRARY_API_KEY`도 읽습니다. 배치를 켠 상태에서 비어 있으면 앱이 시작되지 않습니다. |
| `JEONGBO_NARU_DAILY_LIMIT` | `30000` | `500` | 하루 상세 호출 한도입니다. 이전 이름 `DATA_FOR_LIBRARY_DAILY_LIMIT`도 읽습니다. 기본값 500은 서버 IP를 등록하지 않은 로컬용입니다. |
| `NEW_BOOK_IMPORT_DISCORD_WEBHOOK_URL` | 선택 | 비어 있음 | 실행 결과 알림을 보낼 웹훅입니다. 비우면 전송을 건너뜁니다. |
| `APP_NEWBOOK_COLLECTIONCRON` | 선택 | `0 0 3 * * *` | 실행 시각을 바꿀 때만 넣습니다. |
| `APP_NEWBOOK_LOCKATMOSTFOR` | 선택 | `PT6H` | 락 최대 유지 시간입니다. 하루 한도를 30,000건보다 올릴 때만 다시 계산합니다. |

API 키와 웹훅 URL은 로그, 문서, 스크린샷에 남기지 않습니다.

`lockAtMostFor` 6시간은 하루 한도 30,000건 × 상세 응답 약 0.35초(약 2.9시간)에 재시도 대기와 목록 조회를 더해도 남는 값입니다. 새벽 3시에 시작하면 6시간을 다 써도 자정을 넘지 않으므로, 배치 중간에 하루 호출 한도의 날짜가 바뀌지 않습니다.

## 배포 전 확인

- 정보나루 마이페이지에 모든 서버의 외부 공인 IP를 등록했는지 확인합니다. 매일 어느 서버가 실행할지는 정해져 있지 않으므로, 등록하지 않은 IP에서 실행되면 하루 30,000건을 쓰지 못할 수 있습니다.
- 앱 시작 시 Flyway가 V80(재시도 대기 테이블 생성), V81(같은 테이블 삭제), V82(`shedlock` 생성)를 적용합니다. 같은 버전 번호의 다른 마이그레이션이 이미 적용되지 않았는지, DB 계정에 CREATE·DROP 권한이 있는지 확인합니다.

```sql
SELECT version, description, success FROM flyway_schema_history WHERE version >= 80 ORDER BY installed_rank;
```

## 배포 후 확인

- 시작 로그에 `Both new book catalog API keys are required` 오류가 없어야 합니다.
- `shedlock` 테이블이 생겼는지 확인합니다. 첫 실행 뒤에는 `name = 'new-book-import'` 행이 생깁니다.
- 첫 실행(다음 날 새벽 3시) 뒤 `[BOOK] 신간 도서 등록 배치가 ...` 완료 로그와 디스코드 알림이 한 번만 있어야 합니다. 다른 서버에는 `[SCHEDULER]` 건너뜀 로그가 남습니다.

`/actuator/prometheus`에서 아래 지표를 확인합니다. [배치 지표](../../src/main/java/com/book/core/book/infrastructure/observability/NewBookImportMetrics.java), [락 지표](../../src/main/java/com/book/common/config/scheduler/SchedulerLockListener.java)

| 지표 | 기대값 |
|---|---|
| `book_new_import_detail_daily_limit` | `30000`. `500`이면 환경변수가 컨테이너에 전달되지 않은 것입니다. |
| `scheduler_lock_attempts_total{lock_name="new-book-import"}` | 하루에 `result="acquired"` 1회(한 서버), 나머지 서버는 `not_acquired` |
| `book_new_import_detail_calls_total` | 하루 증가량이 30,000 이하. 재시도한 호출도 포함합니다. |
| `book_new_import_runs_total{result}` | 실행 결과별 횟수 |
| `book_new_import_outcomes_total{outcome}` | 후보별 결과(등록, 이미 등록, 상세 없음, 한도 소진 등) |
| `book_new_import_external_errors_total{provider, code}` | 외부 API 본문 오류 코드 |

## 주의

`shedlock` 행을 손으로 지우지 않습니다. ShedLock은 한 번 만든 락 이름을 메모리에 캐시하고 이후에는 UPDATE만 실행하므로, 행이 없으면 앱을 재시작할 때까지 락을 잡지 못합니다.

## 중단과 롤백

- 배치만 멈출 때는 `NEW_BOOK_IMPORT_ENABLED=false`로 바꾸고 재시작합니다.
- 이미지를 되돌릴 때는 배포 스크립트의 이전 릴리스(`previous-release.env`)를 사용합니다.
- V80~V82는 되돌리지 않습니다. 남는 것은 `shedlock` 테이블뿐이며 이전 이미지에 영향을 주지 않습니다.
