# v1.1 DB 및 회원 관리

이 모듈이 예약 및 레인·이용 모듈을 불러와 같은 데이터베이스와 로그인 세션으로 실행합니다. Java 21을 사용하며, 빌드 명령과 Oracle 환경변수는 [통합 실행 안내](../../../README.md)를 참고하세요.

## 스키마

빈 Oracle 스키마를 준비할 때 `sql/01_schema_and_dummy.sql`을 사용합니다. `MEMBER_IDENTITY`는 전화번호와 제재 이력을 보존하고, `MEMBER`는 현재 로그인 계정을 저장합니다. 예약·레인·배정·이용을 포함해 총 6개 테이블입니다.

## 회원 화면

| 기능 | 경로 | 접근 |
|---|---|---|
| 로그인 | `/members/login` | 공개 |
| 회원가입 | `/members/new` | 공개 |
| 회원 목록 | `/members` | 관리자. 일반 회원은 본인 상세로 이동 |
| 회원 상세 | `/members/{id}` | 본인 또는 관리자 |
| 정보 수정 | `POST /members/{id}/edit` | 본인 |
| 자진 탈퇴 | `POST /members/{id}/withdraw` | 본인 비밀번호 확인. 진행 중인 예약이나 이용이 있으면 거절 |
| 노쇼 정정 | `POST /members/noshow/{reservationId}/correct` | 관리자 |
