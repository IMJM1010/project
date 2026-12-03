# 2번 담당 · 예약 관리

현재 구현은 11월 30일 공통 명세 v1.1을 따릅니다. 예약 생성, 가능 레인 조회, 본인 예약 목록·상세, 회원·관리자 취소, 강제 탈퇴 시 잔여 예약 취소를 담당합니다.

- [v1.1 실행·연동 안내](v1_1/README.md)
- [예약 서비스](v1_1/src/main/java/db_bowling/reservation/service/ReservationService.java)
- [예약·레인 배정 Oracle DDL](v1_1/sql/01_reservation_ddl_reference.sql)
- [예약 통합 테스트](v1_1/src/test/java/db_bowling/reservation/service/ReservationIntegrationTest.java)

1번 통합 앱에는 `v1_1/src/main/java/db_bowling/reservation` 패키지만 포함합니다.

팀 통합에서 확인할 항목은 1번 로그인 세션 및 학교 Oracle 19c 연결, 3번 이용 시작과 예약 취소의 동시 처리, 4번 예약 화면의 목록·상세·등록·취소 연동입니다.
