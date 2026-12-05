볼링 예약 시스템 공유 프로젝트
작성일: 2026-12-05

[구성]
- index.php: 일반 예약 화면
- member.js: 회원 및 예약 화면 기능
- api.php: 회원 및 예약 API
- stats_api.php: 통계 API
- admin/: 관리자 화면
- private/bowling/lib/: PHP 백엔드 라이브러리
- css/, js/: 화면 스타일 및 공통 스크립트
- *.sql: DB 초기화 및 테스트용 SQL

[설정 방법]
1. private/bowling/config.example.php를 복사하여
   private/bowling/config.php로 이름을 변경합니다.
2. config.php의 username과 password를
   본인의 Oracle DB 접속 정보로 변경합니다.
3. Oracle DB 테이블과 권한을 환경에 맞게 준비합니다.
4. 웹 서버에 프로젝트를 배치하고 접속을 확인합니다.

주의:
- 실제 DB 접속 비밀번호는 포함되어 있지 않습니다.
- 원본 서버의 설정 및 DB 데이터는 변경하지 않았습니다.
- SQL 스크립트 실행 전 DB 환경을 확인하세요.
