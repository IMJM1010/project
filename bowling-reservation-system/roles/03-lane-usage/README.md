# 3번 담당 — 레인·이용 관리

11월 30일 회의 명세 v1.1 기준으로 레인 현황, 예약별 레인 배정, 실제 이용 기록을 관리합니다. Spring Boot 프로젝트와 실행 방법은 [starter/README.md](starter/README.md)에 있습니다.

| 관리자 화면 | 기능 |
|---|---|
| `/lanes` | 1~10번 레인 상태 조회, 이전 영업일 미종료 경고 |
| `/lanes/{id}` | 배정 일정 조회, 실제 인원 입력과 이용 시작, 고장 재배정·재시도, 레인 추가와 이용 연장, 노쇼 정정 예약 재개 |
| `/usages` | 이용 이력 조회, 개별 이용 종료, 확인된 실제 종료시각 입력 |

예약 소유자는 `RESERVATION.identity_id`로 식별합니다. 레인별 실제 이용은 `USAGE.reservation_lane_id`를 통해 배정에 연결하며, 배정 한 건에 이용 기록을 최대 한 건 저장합니다. 첫 이용은 예약 시작 후 15분 미만에 가능하고, 이미 시작한 예약의 추가 레인은 배정 시간과 예약 종료시각을 확인합니다.

## 코드와 검증

- [레인·이용 서비스](starter/src/main/java/com/example/bowling/service)
- [개인 테스트용 Oracle v1.1 스키마](starter/sql/03_v11_schema_fresh_only.sql)
- [H2 통합 테스트와 웹 테스트](starter/src/test/java/com/example/bowling)

v1.1 코드의 H2 자동 테스트 44개를 통과했습니다. 학교 Oracle 19c에서의 동시 요청·롤백 검증과 1번 담당자의 노쇼 스케줄러 연동은 팀 통합 단계에 남아 있습니다.
