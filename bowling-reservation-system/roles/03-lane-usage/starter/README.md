# 볼링장 3번 담당: 레인·이용 관리 (회의 명세 v1.1)

## 개발 환경
- JDK 21, Spring Boot 4.2.0, Maven, Spring JDBC, Spring Security, Thymeleaf, Oracle JDBC (ojdbc17), H2
- 11월 30일 ERD의 6개 테이블·42개 컬럼을 사용합니다. 이 폴더는 3번 담당 기능의 실행·검증 단위입니다.
- 이전 문서의 Java 17, Boot 3.5.7, 한글 DB 상태값 및 USAGE_SEQ 안내는 이전 버전 기준이며 최신 코드에 적용하지 않습니다.

## 로컬 H2 데모 실행 (PowerShell)
```powershell
java -version
javac -version
mvn -version
mvn -U clean compile
mvn clean test
$env:SPRING_PROFILES_ACTIVE="demo"
mvn spring-boot:run
```

java, javac, Maven의 Java version이 모두 21인지 확인합니다. release version 21 not supported 오류는 Maven이 사용하는 JDK를 점검합니다.

- 접속: http://localhost:8080/lanes
- 로컬 데모 계정: admin / local-demo-only (DEMO_ADMIN_PASSWORD 환경변수로 변경 가능)
- 데모는 루프백 주소에만 바인딩되며 서버 재시작 시 메모리 DB가 초기화됩니다.
- 예약 1001: 1번 레인, 3명. 예약 1002: 2·3번 레인, 6명. 예약 1003: 완료 기록.
- 9·10번 레인은 점검중 상태입니다.

## 주요 기능
- 영업시간 13:00~24:00 (Asia/Seoul), Oracle 세션 시간대 통일
- 레인 조회, 고장/점검 처리, 대체 레인 재배정 및 실패 표시, 점검 완료
- 첫 이용과 실제 인원 저장을 같은 트랜잭션에서 처리하고 예약 시작 후 정확히 15분부터 첫 일반 시작을 거부합니다.
- 노쇼 정정 후 재개, 시설 지연 재시도, 미종료 경고 및 종료시각 정정,
  개별 이용 시작/종료, 미사용, 전체 종료, 이용시간 연장, 추가 레인 배정
- RESERVATION_LANE 독립 PK 및 USAGE의 배정 ID FK, 영문 상태값
- Spring Security 관리자 권한, CSRF, Spring JDBC 트랜잭션 및 공통 레인 잠금
- 모든 일정 변경은 레인 1~10을 먼저 잠급니다. 고장 배정 교체는 예약 단위로 처리합니다.

## Oracle 19c 연결
개인용 빈 스키마에서 `sql/03_v11_schema_fresh_only.sql` 실행 후 `sql/05_seed_oracle_test_only.sql`을 실행합니다. 기존 공유 DB에는 1번 담당자가 배포한 v1.1 스키마를 사용합니다. 이전 v1.5 SQL은 이전 버전 재현용입니다.

SSH 터널을 사용하는 경우 학교 정책에 따라 허용된 터널을 먼저 연결합니다.

```powershell
Test-NetConnection 127.0.0.1 -Port 11521
$env:SPRING_PROFILES_ACTIVE="oracle"
$env:DB_URL="jdbc:oracle:thin:@//127.0.0.1:11521/orcl"
$env:DB_USERNAME="<ORACLE_USER>"
$env:DB_PASSWORD="<ORACLE_PASSWORD>"
mvn spring-boot:run
```

Oracle 로그인은 MEMBER_IDENTITY에 연결된 차단되지 않은 ADMIN 계정과 BCrypt 해시를 확인합니다.

## 검증 및 통합
- H2 테스트와 Oracle 테스트는 별도로 수행합니다.
- 1번의 노쇼 스케줄러·관리자 정정 서비스는 같은 트랜잭션에서 공통 잠금 후 `UsageRepository.claimNoShow(reservationId, time)`을 호출합니다. 반환값이 true인 경우에만 제재를 판정합니다. 정정이 커밋된 뒤 관리자가 3번의 `resumeCorrectedReservation`을 호출합니다. 재개 실패는 이미 커밋된 정정에 영향을 주지 않습니다.
- 2번 예약 담당자는 중복 검사 시 interval 끝점이 맞닿는 예약을 허용하고, 수정 중인 예약을 제외합니다. 점유 기간은 배정 시작에서 유효 예약 종료까지입니다.
- 4번 화면 연동은 `UsageController`의 시작·재배정·재개·종료시각 정정 요청과 `findUnfinishedUsages()`를 사용합니다.

## Oracle 테스트 데이터 준비
DDL 및 초기 레인 생성 이후, 별도의 개인 테스트 스키마에서만 실행합니다. 이미 입력된 데이터가 있으면 시드가 중단됩니다. Windows PowerShell에서 프로젝트 컴파일 후:
```powershell
mvn dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
$cp = (Get-Content target/classpath.txt -Raw).Trim()
java -cp "target/classes;$cp" com.example.bowling.tools.OracleAdminHashTool
```
로컬 콘솔에서 테스트용 비밀번호를 입력하면 BCrypt 해시가 생성됩니다. SQL*Plus에서 `@05_seed_oracle_test_only.sql`을 실행하고 해당 해시를 입력합니다. 로그인 ID는 `role3_test_admin`입니다. 비밀번호와 해시를 저장소에 올리지 마세요. 테스트 예약 시간은 실행 시각과 영업시간에 맞춰 생성되므로 영업시간 밖에는 다음 이용 가능 시간까지 시작이 제한됩니다.
