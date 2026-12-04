# 학교 Apache + PHP + Oracle 19c 배포

대상은 501분반 5팀 `db2026_501_5`입니다. 학교 웹 서버는 `203.249.87.58:20022`(SSH), 웹 루트는 `/var/www/html/db2026_501/db2026_501_5`, Oracle 서비스는 `//203.249.87.57:1521/orcl`입니다. 학교 안내 예제의 1팀 계정 대신 5팀 계정을 사용합니다. 예상 접속 주소는 http://203.249.87.58/db2026_501/db2026_501_5/ 입니다.

## Apache 설정과 검증

- 웹에서 실행되는 PHP에 8.1+, OCI8, Oracle Client가 필요합니다. CLI와 Apache PHP 환경을 각각 확인합니다.
- 학교 담당자가 승인한 웹 루트 밖 디렉터리에 `lib/`, `cli/`, `tests/`를 둡니다. 기본 경로는 `/var/lib/bowling/db2026_501_5`이며 학교 담당자는 Apache PHP 환경의 `BOWLING_PRIVATE_DIR`로 승인된 다른 경로를 지정할 수 있습니다. PHP 실행 계정에 라이브러리 읽기 권한을 부여합니다.
- 학교 담당자가 Apache PHP 환경에 `BOWLING_DB_USER=db2026_501_5`와 `BOWLING_DB_PASSWORD`를 설정합니다. SSH에서 export한 변수는 Apache에 전달되지 않습니다. 비밀번호는 팀 웹 루트, Git, 배포 파일, 명령줄 인수에 두지 않습니다.
- 실계정 사용 전 학교 HTTPS 지원을 확인합니다. 안내의 HTTP 주소에서는 로그인과 세션이 암호화되지 않으므로 수업용 가상 계정과 데이터만 사용합니다. Secure 쿠키는 HTTPS에서 적용됩니다.
- 배포 계정으로 웹 루트 접근 권한과 기존 `index.html` 유무를 확인합니다. 기존 페이지가 있으면 보존한 뒤 학교가 허용하는 Apache 설정에서 `index.php`가 우선하도록 지정하거나 `/index.php`로 접속합니다.
- 관리자는 기존 v1.1 `MEMBER`의 `ADMIN` 계정을 사용합니다. 웹 회원가입은 `MEMBER`만 생성할 수 있습니다.

## 빌드 및 업로드

저장소의 `bowling-reservation-system`에서 Bash 또는 Git Bash로 실행합니다.

```bash
set -e
admin=roles/04-dashboard-ui/bowling-admin
(cd "$admin" && npm ci && npm run build)
stage="$(mktemp -d)"
mkdir -p "$stage/public/admin" "$stage/private"
cp php-deploy/public/* "$stage/public/"
cp -R "$admin/dist/." "$stage/public/admin/"
cp -R php-deploy/lib php-deploy/cli php-deploy/tests "$stage/private/"
tar -C "$stage" -czf "$PWD/bowling-php-deploy.tar.gz" public private

ssh -p 20022 db2026_501_5@203.249.87.58 'stage=$(mktemp -d /tmp/bowling5015.XXXXXXXX) && chmod 700 "$stage" && printf "%s\n" "$stage"'
# 위 명령이 출력한 비공개 임시 경로를 입력합니다.
read -r -p 'Remote staging directory: ' remote_stage
scp -P 20022 bowling-php-deploy.tar.gz "db2026_501_5@203.249.87.58:$remote_stage/"
ssh -p 20022 db2026_501_5@203.249.87.58
```

학교 SSH 세션에서 아래 명령을 실행합니다. `private/` 설치와 Apache 환경 설정은 학교가 승인한 경로 및 권한으로 수행합니다.

```bash
read -r -p 'Remote staging directory: ' stage
cd "$stage" || exit 1
tar -xzf bowling-php-deploy.tar.gz
find public private -name '*.php' -exec php -l {} \;
php private/tests/policy.php
php -m | grep -i oci8
export BOWLING_DB_USER=db2026_501_5
read -rs -p 'Oracle password: ' BOWLING_DB_PASSWORD; echo
export BOWLING_DB_PASSWORD
php private/cli/preflight.php
preflight_status=$?
unset BOWLING_DB_PASSWORD
test "$preflight_status" = 0 || exit 1
```

Apache 설정이 적용되고 학교 담당자가 비공개 라이브러리 경로에 `private/`의 내용을 설치한 뒤 공개 파일을 복사합니다. 같은 이름의 기존 파일은 `cp -i`로 덮어쓰기 전에 확인합니다.

```bash
web=/var/www/html/db2026_501/db2026_501_5
cp -iR public/. "$web/"
curl -fsS 'http://203.249.87.58/db2026_501/db2026_501_5/api.php?action=session'
```

학과 웹 서버에는 PHP와 정적 React 빌드만 필요합니다. Node.js는 로컬 빌드에 사용합니다. Java/Express와 테스트용 DDL은 배포 파일에 포함되지 않습니다.

## 검증 범위와 운영 차이

- `cli/preflight.php`는 v1.1의 테이블·열과 레인 ID를 조회합니다. SQL 초기화 파일을 공유 DB에 실행하지 않습니다.
- 배포 전 학교의 분리된 테스트 스키마에서 회원 가입/재가입, 기존 BCrypt 계정 로그인, 회원과 관리자 권한, 예약 생성과 전날 취소, 같은 레인 동시 예약, 이용 시작·연장·종료, 노쇼 3회/정정, 점검 재배정을 확인합니다.
- 대시보드가 관리자에게 수동 노쇼/정정을 제공합니다. Java의 예약별 백그라운드 노쇼 작업은 별도로 이식해야 합니다.
- PHP의 체크인과 종료는 예약 단위입니다. 점검은 진행 중 레인은 먼저 종료하고, 향후 배정에 대한 대체 레인을 확보한 경우 한 번에 처리합니다. 운영 중 레인 단위 이용 제어, 실패 예약 재시도 및 정정 후 이용 재개는 Java에만 있습니다.
- 학교 DB 연결과 동시성은 로컬 빌드나 PHP 문법 검사로 검증할 수 없습니다.
