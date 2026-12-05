# 학교 서버 웹 파일 — 2026-12-05 공유본

사용자가 제공한 `bowling_project_share_20261205.zip`의 웹 관련 파일 24개를 원래 폴더 구조와 바이트 그대로 보관합니다.
원본 안내는 [README.txt](README.txt), 파일별 해시는 [IMPORT_MANIFEST.json](IMPORT_MANIFEST.json)에 있습니다.

## 구성

- `index.php`, `member.js`, `style.css`, `css/`, `js/`: 회원 화면 및 공통 UI
- `api.php`: 회원·예약·관리자 API
- `stats_api.php`, `statistics.html`, `dashboard.html`: 통계 및 대시보드
- `admin/`: 공유본에 포함된 관리자 화면 빌드 결과. 이 ZIP에는 해당 빌드의 React 원본 소스가 없습니다.
- `private/bowling/lib/`: PHP·OCI8 백엔드
- `private/bowling/config.example.php`: 로컬 설정 예제
- `*.sql`: 원본 공유본의 초기화·가상 데이터 SQL. 스크립트별 대상 스키마가 다를 수 있으므로 그대로 일괄 실행하지 않습니다.

## 설정 및 확인

`private/bowling/config.example.php`를 로컬에서 `config.php`로 복사해 승인된 Oracle 계정 정보를 입력합니다.
실제 `config.php`와 비밀번호는 커밋 대상이 아니며 이 폴더의 `.gitignore`에서 제외합니다.
배포 폴더 구조는 `api.php`가 `private/bowling/lib/`를 참조하는 원본 그대로입니다.
기존 `../php-deploy/`는 별도 배포 구성으로 유지됩니다. 이 폴더가 이번 공유 ZIP의 원본입니다.

이 커밋은 파일 보관·공유 작업입니다. 학교 서버 배포, SQL 실행, 운영 데이터 변경 또는 동시성 실험을 수행한 결과가 아닙니다.
