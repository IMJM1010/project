# 예약 관리 v1.1

11월 30일 공통 구현 명세 §5.1·§8·§9·§10의 2번 담당 코드입니다. 1번 Spring Boot 앱에서 같은 DataSource, JdbcTemplate 및 트랜잭션 관리자를 사용합니다. 이 폴더의 Maven 프로젝트는 예약 패키지만 빌드하고 검증할 수 있는 JAR 모듈입니다.

## 통합 환경

1. Java 21을 사용합니다. 팀 `bowling_demo2/pom.xml`의 Spring Boot 4.2.0 버전에 맞췄습니다. 앱에 이 JAR을 의존성으로 추가하거나 `src/main/java/db_bowling/reservation`을 같은 패키지 위치로 가져옵니다. 두 방식 중 하나만 적용합니다.
2. Oracle에 공통 v1.1 스키마와 1~10번 레인이 필요합니다. [팀의 v1.1 기준 DDL](https://github.com/IMJM1010/project/blob/c7f3ad301fcf34b6f097bb6f90845e6b04958c8c/bowling-reservation-system/roles/03-lane-usage/starter/sql/03_v11_schema_fresh_only.sql)을 대조했습니다. 같은 시점의 1번 `bowling_demo2` 초기화 SQL은 v1.0이므로 예약 v1.1과 호환되지 않습니다. [00_inspect.sql](sql/00_inspect.sql)은 기존 Oracle 스키마를 읽기만 합니다. [01_reservation_ddl_reference.sql](sql/01_reservation_ddl_reference.sql)은 부모 테이블이 있는 빈 개인 스키마에서 예약 테이블 2개를 만들 때 사용하는 참고 SQL입니다. 공통 스키마 설치 후에는 중복 실행하지 않습니다.
3. 로그인 성공 시 공통 인증 코드가 서버 세션에 `memberId`를 `Long`으로 저장합니다. 예약 API는 매 요청마다 이 번호로 현재 MEMBER, 역할, MEMBER_IDENTITY의 차단 여부를 확인합니다. 삭제한 계정의 로그인 ID를 재사용해도 옛 세션은 거부됩니다. 같은 식별 ID로 재가입하면 기존 본인 예약을 조회할 수 있습니다. 세션 생성·만료와 CSRF 처리는 통합 앱의 인증 설정을 사용합니다.
4. 업무 시각은 Asia/Seoul입니다. 통합 앱에 Clock 빈이 있으면 그 시계를 사용하며, Oracle 세션 시간대도 맞춥니다. 쓰기는 READ COMMITTED에서 전체 레인 → 관련 식별 행 → 계정 → 예약 → 배정 → 이용 순으로 잠급니다. 각 단계는 ID 오름차순입니다.

## 4번 화면에서 호출하는 API

기본 경로는 `/api/reservations`입니다. 시간은 한국 현지시각을 `2026-12-01T13:00:00`처럼 전달합니다.

| 방식 | 경로 | 요청과 응답 |
|---|---|---|
| GET | `/available-lanes?start=…&end=…&people=6` | 회원·시간·인원을 검사한 뒤 선택 가능한 레인 목록 반환. 확정 시 다시 검사 |
| POST | 기본 경로 | `{"startTime":"…","endTime":"…","personCount":6,"laneIds":[1,2]}` → 201과 `reservationId` |
| GET | 기본 경로 또는 `/{id}` | 본인 예약 목록 또는 상세. 예약에 배정 레인과 이용 상태를 포함 |
| POST | `/{id}/cancel` | 본인 예약 전날까지 취소, 성공 또는 이미 취소된 경우 204 |
| POST | `/{id}/admin-cancel` | 관리자 운영 취소. 예시 본문 `{"reason":"LANE_FAILURE"}`. 성공 시 204 |

회원 ID·식별 ID·역할은 요청 본문에 넣지 않습니다. 예약 가능 시간은 D~D+7, 13:00~24:00, 30분 단위, 최대 2시간입니다. 레인당 4명이며 최소 필요 개수를 초과해 선택할 수 있습니다. 예를 들어 6명은 2개 또는 3개 레인을 예약할 수 있습니다. 예약/배정 저장, 취소/배정 미사용 전환은 각각 단일 트랜잭션입니다. 취소는 배정 이력을 보존하고 동일 요청을 다시 처리해도 최초 취소 사유와 시간을 유지합니다.

## 1번·3번 서비스 연동

- **시간 충돌 검사** · `ReservationDao.hasMemberConflict(identityId, start, end, excludedId)`와 `hasLaneConflict(laneId, start, end, excludedId)`를 제공합니다. 신규 예약은 `excludedId=null`, 연장·재배정에서는 자기 예약 ID를 전달합니다. 회원은 전체 예약 시간, 레인은 배정 시작부터 유효 예약 종료까지 비교합니다. 양쪽 시간대의 끝점이 맞닿으면 허용합니다. COMPLETED 및 일부 UNUSED는 예정 종료까지 점유하며 CANCELLED·NO_SHOW는 즉시 해제됩니다.
- **강제 탈퇴 자동취소** · 1번 노쇼 서비스의 쓰기 트랜잭션에서 V1 공통 순서로 잠급니다. 처리할 노쇼와 잔여 예약을 함께 잠글 때는 예약 ID들의 합집합에 대해 `lockReservations(ids)`를 호출해 대상들을 단계별로 정렬합니다. `is_banned=1` 반영 후 Spring 빈의 `cancelRemainingReservations(identityId, NO_SHOW_WITHDRAWAL, processedAt)`를 호출하고 계정을 삭제합니다. 동일 업무 시각을 전달할 수 있고, 이미 트랜잭션이 있어야 호출됩니다. 미이용 CONFIRMED·REALLOCATION_FAILED만 취소하고 WAITING 배정을 UNUSED로 바꿉니다. 이미 시작된 이용은 계속 종료할 수 있으며 바깥 업무가 실패하면 취소도 롤백됩니다.
- **노쇼 정정** · NO_SHOW_CORRECTED는 1번 정정 서비스의 전용 사유입니다. 일반 관리자 취소 API를 통해 이 사유를 기록할 수 없습니다. 재개와 실제 이용 기록은 3번이 처리합니다. 회원 조회 응답에는 정정 관리자와 내부 정정 사유를 담지 않습니다.

## 검증

이 폴더에서 `mvn test`를 실행합니다. 정책, Spring MVC 요청, 팀 v1.1 H2 스키마의 JDBC 통합 테스트, V1·V2 혼합 경합을 확인합니다. 로컬 DB는 테스트마다 새로 생성합니다.

`mvn test -Dreservation.lockComparison=true`는 격리된 H2에서 동시 요청 1·2·5·10·100개, 한 레인 집중과 10개 레인 분산을 각각 세 번 측정합니다. 앱에서 사용하는 방식은 V1 전체 레인 잠금입니다. V0 무잠금과 V2 선택 레인 잠금은 테스트 코드에서만 실행합니다.

Java 21·Spring Boot 의존성 4.2.0·H2 2.5.252(Oracle 모드)에서 비교 실험 포함 테스트 30개가 통과했습니다. 동일 레인에 100명이 요청한 경우 V1은 세 번 모두 한 건만 확정했고 V0는 중복을 허용했습니다. [실측 CSV](test-results/lock-comparison-h2.csv)에 실행별 성공·거부·오류·중복 수, 평균/p95 응답시간과 초당 완료 요청 수를 기록했습니다. 새 실행 결과는 `target/reservation-lock-comparison.csv`에 생성됩니다.

1번 프로젝트의 Java 소스 및 pom과 결합한 컴파일을 확인했습니다. 실제 학교 Oracle 19c의 JDBC 키 반환·잠금 대기·롤백, 1번 로그인/스케줄러와 4번 화면을 연결한 시연은 통합 검증 대상입니다. [02_readonly_validation.sql](sql/02_readonly_validation.sql)에서 저장된 중복·배정 상태를 조회할 수 있습니다.
