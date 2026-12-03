# bowling-server (공유 서버)

예약 앱(bowling-booking)과 관리자 앱(bowling-admin)이 함께 쓰는 간이 서버입니다. Express + JSON 파일 저장.

```bash
npm install
npm run dev      # http://localhost:4000  (코드 수정 시 자동 재시작)
npm run reset    # data/db.json 삭제 → 다음 실행 때 오늘 날짜 기준 샘플 데이터로 새로 생성
```

## API
| 용도 | 메서드 · 경로 |
|---|---|
| 예약 앱 | `GET /api/availability?date=YYYY-MM-DD` — 해당 날짜의 기존 예약·점검 레인 |
| 예약 앱 | `POST /api/reservations` — 예약 생성 (서버가 인원/라인/시간/7일 규칙과 레인 중복을 다시 검증) |
| 관리자 | `GET /api/admin/snapshot` — MEMBER/RESERVATION/RESERVATION_LANE/LANE/USAGE 전체 |
| 관리자 | `POST /api/admin/reservations/:id/{check-in,finish,no-show,cancel}` |
| 관리자 | `PATCH /api/admin/lanes/:laneId` `{ "lane_status": "ACTIVE|MAINTENANCE|BROKEN" }` |

오류는 `{ "message": "..." }` 와 함께 400(입력 오류) / 404 / 409(레인 중복·상태 규칙 위반)로 응답합니다.

## 참고
- 샘플 데이터는 **처음 실행한 날짜** 기준으로 만들어집니다. 며칠 뒤 "오늘" 데이터가 비어 보이면 `npm run reset` 하세요.
- 실제 DB(MySQL 등)로 바꿀 때는 `src/db.ts` 의 함수들만 SQL 호출로 교체하면 됩니다.


## 회원 / 인증 API

자세한 화면 흐름·오류 코드·판별 기준은 [docs/AUTH_SPEC.md](docs/AUTH_SPEC.md) 참고.

- `GET /api/auth/check-id`, `POST /api/auth/signup`, `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/withdraw`
- `GET /api/me/reservations`, `POST /api/me/reservations/:id/cancel`
- `POST /api/reservations` 는 로그인(Bearer 토큰)이 필요합니다.
- 운영 시 `AUTH_SECRET` 환경변수를 지정하세요.
- `POST /api/admin/reservations/:id/revert-no-show`, `GET /api/admin/members`, `GET /api/admin/members/:id`
- 자동 노쇼(이용 시간 1/3 경과), 레인 점검/고장 시 자동 재배정·취소 + 문자: [docs/AUTH_SPEC.md](docs/AUTH_SPEC.md) 7~9절
- 문자 발송은 `SMS_WEBHOOK_URL` 을 지정해야 실제로 나갑니다(미지정이면 기록만).
- 선택 잠금(날짜·시간대별 점검/고장): `POST /api/admin/lanes/:laneId/blocks`, `DELETE /api/admin/lane-blocks/:id` — [docs/AUTH_SPEC.md](docs/AUTH_SPEC.md) 10절
