# 신간 도서 등록 배치 운영

신간 등록 배치는 매일 새벽 3시(Asia/Seoul)에 시작해 국립중앙도서관 목록에서 최근 30일 신간 후보를 모으고, 정보나루에서 상세를 조회해 도서를 등록합니다. 서버가 여러 대여도 ShedLock으로 한 서버만 실행합니다. 실행 중이던 서버가 종료되면 같은 날 다른 서버가 이어받습니다. 상세 조회는 일시 실패일 때 한 번만 다시 시도하며, 다시 시도한 호출도 하루 호출 한도에서 차감합니다. [스케줄러](../../src/main/java/com/book/core/book/infrastructure/scheduler/NewBookImportScheduler.java), [상세 조회](../../src/main/java/com/book/core/book/application/usecase/FindNewBookDetailUseCase.java)

## 환경변수

배포 스크립트는 서버의 `<deploy-dir>/.env.production`을 `docker compose --env-file`로 읽습니다. `--env-file`은 compose 파일의 `${...}` 치환에만 쓰이므로, 운영 compose의 백엔드 서비스 `environment:` 또는 `env_file:`로 아래 변수가 컨테이너에 전달되는지 확인합니다. [배포 스크립트](../../scripts/deploy_backend.sh), [설정](../../src/main/resources/application.yaml)

| 변수 | 운영 값 | 기본값 | 설명 |
|---|---|---|---|
| `NEW_BOOK_IMPORT_ENABLED` | `true` | `false` | `false`면 스케줄러 빈을 만들지 않습니다. |
| `NATIONAL_LIBRARY_ISBN_API_KEY` | 국립중앙도서관 키 | 없음 | 배치를 켠 상태에서 비어 있으면 앱이 시작되지 않습니다. |
| `JEONGBO_NARU_API_KEY` | 정보나루 키 | 없음 | 이전 이름 `DATA_FOR_LIBRARY_API_KEY`도 읽습니다. 배치를 켠 상태에서 비어 있으면 앱이 시작되지 않습니다. |
| `JEONGBO_NARU_DAILY_LIMIT` | `30000` | `500` | 하루 상세 호출 한도입니다. 이전 이름 `DATA_FOR_LIBRARY_DAILY_LIMIT`도 읽습니다. 기본값 500은 서버 IP를 등록하지 않은 로컬용입니다. |
| `NEW_BOOK_IMPORT_DISCORD_WEBHOOK_URL` | 선택 | 비어 있음 | 실행 결과 알림을 보낼 웹훅입니다. 비우면 전송을 건너뜁니다. |
| `APP_NEWBOOK_COLLECTIONCRON` | 선택 | `0 0/30 3-6 * * *` | 실행을 시도하는 시각입니다. 마지막 시도에 실행 상한 3시간을 더해도 자정을 넘지 않게 정합니다. |
| `APP_NEWBOOK_LOCKATMOSTFOR` | 선택 | `PT10M` | 서버가 종료된 뒤 락이 남는 최대 시간입니다. 실행 중에는 자동으로 연장합니다. 30초보다 짧으면 배치가 실행되지 않습니다. |

API 키와 웹훅 URL은 로그, 문서, 스크린샷에 남기지 않습니다.

운영 환경에 `APP_NEWBOOK_COLLECTIONCRON`이나 `APP_NEWBOOK_LOCKATMOSTFOR`를 이미 넣었다면 새 기본값이 적용되지 않으므로 지웁니다.

## 이어받기

1. 배치를 실행하는 서버는 `lockAtMostFor`(10분)의 절반마다 락을 연장합니다. 배치가 10분보다 길어도 다른 서버는 시작하지 못합니다.
2. 서버가 종료되면 연장이 멈추고, 최대 10분 뒤 락이 만료됩니다.
3. 모든 서버는 3시부터 6시 30분까지 30분마다 실행을 시도합니다. 락이 만료된 뒤 첫 시도에서 다른 서버가 이어받습니다. 6시 30분 시도 이후 서버가 종료되면 다음 날 실행합니다.
4. 배치가 끝나면 `new_book_import_completion`에 날짜를 기록하고, 그날 남은 시도는 건너뜁니다.

이어받은 서버는 첫 후보부터 다시 확인합니다. 등록된 도서는 건너뛰지만, 상세가 없던 ISBN은 다시 조회하므로 하루 호출 한도를 더 씁니다.

| 결과 | 같은 날 다시 시도 |
|---|---|
| 정상 종료, 하루 한도 소진 | 안 함 |
| 인증키 오류(국립중앙도서관 `010`·`011`, 정보나루 `authErr`) | 안 함. 원인을 고친 뒤 아래 방법으로 다시 실행합니다. |
| 외부 API 호출 제한(HTTP 429) | 함. 제한이 계속되면 시도마다 실패 알림을 보냅니다. |
| 서버 종료, 일시 오류(그 밖의 HTTP 오류와 본문 오류 코드 포함), 연속 5회 조회 실패, DB 오류, 실행 시간 상한(3시간) 초과 | 함 |

오류 코드는 [국립중앙도서관 ISBN 서지정보 API 안내](https://www.nl.go.kr/NL/contents/N31101030500.do)에서 확인합니다. 정보나루 API 매뉴얼에는 오류 코드 목록이 없으므로 실제 응답으로 확인한 코드만 구분합니다. 상세 조회의 일시 오류는 한 번 더 시도한 뒤 다음 후보로 넘어가고, 연속 5회 실패하면 중단합니다.

그날 배치를 다시 실행하려면 완료 기록을 지웁니다. 다음 시도 시각에 실행됩니다.

```sql
DELETE FROM new_book_import_completion WHERE import_date = '2026-12-23';
```

`lockAtMostFor` 10분은 일시적인 GC나 DB 지연 여유를 확보하면서 30분 재시도 간격과 겹치지 않도록(1:3 비율) 정한 값입니다. 2026-12-24 출간일 신간 740건 중 로컬 한도인 500건을 실제 API로 조회했을 때 174초가 걸렸습니다(상세 건당 평균 0.342초, 740건 계산 약 4분 16초). 배치는 매번 최근 30일을 확인하고 상세가 없던 ISBN을 다시 조회하므로, 같은 날 기준 30일 후보 19,508건이면 전체 실행은 약 1시간 52분입니다. 실행 상한 3시간은 하루 한도 30,000건을 모두 쓰는 시간(약 2.9시간)을 기준으로 정했습니다.

긴 GC나 DB 장애로 10분 안에 연장하지 못하면 두 서버가 함께 실행될 수 있습니다. 도서 고유 제약과 하루 호출 한도는 그대로 지켜지고, 외부 호출만 중복됩니다.

## 배포 전 확인

- 정보나루 마이페이지에 모든 서버의 외부 공인 IP를 등록했는지 확인합니다. 매일 어느 서버가 실행할지는 정해져 있지 않으므로, 등록하지 않은 IP에서 실행되면 하루 30,000건을 쓰지 못할 수 있습니다.
- 앱 시작 시 Flyway가 V80(재시도 대기 테이블 생성), V81(같은 테이블 삭제), V82(`shedlock` 생성), V92(`new_book_import_completion` 생성)를 적용합니다. 같은 버전 번호의 다른 마이그레이션이 이미 적용되지 않았는지, DB 계정에 CREATE·DROP 권한이 있는지 확인합니다.

```sql
SELECT version, description, success FROM flyway_schema_history WHERE version >= 80 ORDER BY installed_rank;
```

## 배포 후 확인

- 시작 로그에 `Both new book catalog API keys are required` 오류가 없어야 합니다.
- `shedlock` 테이블이 생겼는지 확인합니다. 첫 실행 뒤에는 `name = 'new-book-import'` 행이 생깁니다.
- 첫 실행(다음 날 새벽 3시) 뒤 `[BOOK] 신간 도서 등록 배치가 ...` 완료 로그와 디스코드 알림이 한 번만 있어야 합니다. 실행 중에는 다른 서버에 `[SCHEDULER]` 건너뜀 로그가, 끝난 뒤에는 `이미 끝나 건너뜁니다` 로그가 남습니다.

`/actuator/prometheus`에서 아래 지표를 확인합니다. [배치 지표](../../src/main/java/com/book/core/book/infrastructure/observability/NewBookImportMetrics.java), [락 지표](../../src/main/java/com/book/common/config/scheduler/SchedulerLockListener.java)

| 지표 | 기대값 |
|---|---|
| `book_new_import_detail_daily_limit` | `30000`. `500`이면 환경변수가 컨테이너에 전달되지 않은 것입니다. |
| `scheduler_lock_attempts_total{lock_name="new-book-import"}` | 배치가 끝난 뒤의 시도도 락을 잡으므로 `result="acquired"`는 하루 여러 번 늘 수 있습니다. 실행 횟수는 `book_new_import_runs_total`로 봅니다. |
| `scheduler_lock_extend_failures_total{lock_name="new-book-import"}` | `0`. 늘어나면 `Can't extend lock` 경고 로그와 DB 연결을 확인합니다. 긴 GC처럼 이미 만료된 뒤 연장하려던 경우는 지표에 남지 않으므로 `Can't extend expired lock` 로그도 확인합니다. |
| `book_new_import_detail_calls_total` | 하루 증가량이 30,000 이하. 재시도한 호출도 포함합니다. |
| `book_new_import_runs_total{result}` | 실행 결과별 횟수 |
| `book_new_import_outcomes_total{outcome}` | 후보별 결과(등록, 이미 등록, 상세 없음, 한도 소진 등) |
| `book_new_import_external_errors_total{provider, code}` | 외부 API 본문 오류 코드 |

## 주의

`shedlock` 행을 손으로 지우지 않습니다. ShedLock은 한 번 만든 락 이름을 메모리에 캐시하고 이후에는 UPDATE만 실행하므로, 행이 없으면 앱을 재시작할 때까지 락을 잡지 못합니다.

## 중단과 롤백

- 배치만 멈출 때는 `NEW_BOOK_IMPORT_ENABLED=false`로 바꾸고 재시작합니다.
- 이미지를 되돌릴 때는 배포 스크립트의 이전 릴리스(`previous-release.env`)를 사용합니다.
- V80~V82, V92는 되돌리지 않습니다. 남는 것은 `shedlock`, `new_book_import_completion` 테이블뿐이며 이전 이미지에 영향을 주지 않습니다.
