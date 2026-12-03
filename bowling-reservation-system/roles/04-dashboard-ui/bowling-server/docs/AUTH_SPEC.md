# 회원가입 · 로그인 · 회원탈퇴 · 예약 연동 명세

## 1. 화면 흐름

```
[아무 화면 진입] ─ 미로그인 ─▶ /login  (state.from = 가려던 경로, 안내: "예약하려면 로그인이 필요합니다.")
                                 │  ├─ 로그인 성공 ─▶ from 으로 복귀 (기본 /booking)
                                 │  └─ "회원가입" ─▶ /signup ─ 가입 성공(자동 로그인) ─▶ from 으로 복귀
/booking (로그인 필요) ─ 1~4단계 선택 ─ [예약하기]
      └ 제출 시 401(토큰 만료/탈퇴) ─▶ 로그아웃 → /login (from=/booking, "로그인이 만료…")
        → 재로그인 후 /booking 복귀, 선택 내용은 sessionStorage 임시 저장에서 복원
/my (로그인 필요) : 진행 중 예약 / 지난 예약 / 예약 취소 / 회원 탈퇴
      └ 회원 탈퇴 ─ 비밀번호 확인 ─ 진행 중 예약 있음 ─▶ 차단 메시지 + 해당 예약 목록
                                   └ 없음 ─▶ 탈퇴 처리 → /login ("탈퇴가 완료되었습니다")
```

## 2. API

인증: `Authorization: Bearer <token>` (HMAC-SHA256 서명, 유효 7일). 오류 응답: `{ message, code?, ...data }`.

| Method | Path | 인증 | 설명 |
|---|---|---|---|
| GET | /api/auth/check-id?login_id= | - | 아이디 사용 가능 여부 `{available}` |
| POST | /api/auth/signup | - | `{name,login_id,password,phone}` → `{token,member}` |
| POST | /api/auth/login | - | `{login_id,password}` → `{token,member}` |
| GET | /api/auth/me | O | 내 정보 `{name,login_id,phone,join_date,member_grade,no_show_count}` (비밀번호는 해시라 제공 불가) |
| POST | /api/auth/withdraw | O | `{password}` → 탈퇴 |
| GET | /api/me/reservations | O | 내 예약 목록(`active`,`phase`,`can_cancel` 포함) |
| POST | /api/me/reservations/:id/cancel | O | 본인 예약 취소 |
| POST | /api/reservations | O | 예약 생성 (예약자 = 토큰의 회원) |
| GET | /api/availability?date= | - | 날짜별 사용 중/차단 레인 |

### 오류 코드
| status | code | 상황 |
|---|---|---|
| 400 | VALIDATION | 필수값 누락/형식 오류 (`field` 포함) |
| 409 | DUPLICATE_ID | 아이디 중복 |
| 409 | DUPLICATE_PHONE | 이미 가입된(활성 회원) 전화번호 |
| 401 | INVALID_CREDENTIALS | 아이디 없음/비밀번호 불일치(구분하지 않음) |
| 429 | TOO_MANY_ATTEMPTS | 로그인 5회 실패 → 60초 잠금 |
| 401 | UNAUTHORIZED | 토큰 없음/변조/만료/탈퇴 회원 |
| 403 | WRONG_PASSWORD | 탈퇴 시 비밀번호 불일치 |
| 409 | ACTIVE_RESERVATIONS | 진행 중 예약으로 탈퇴 차단 (`reservations[]` 포함) |
| 409 | NOT_CANCELLABLE | 취소 불가 상태 |

## 3. 입력 규칙
- 아이디: `^[a-z][a-z0-9_]{3,19}$` (소문자로 정규화)
- 비밀번호: 공백 없는 영문+숫자 포함 8~64자, 아이디와 동일 불가
- 이름: 한글/영문(공백 허용) 2~20자
- 전화번호: `^01[016789]\d{7,8}$` (010-1234-5678 로 저장). 활성 회원과 중복 불가(탈퇴하면 번호가 지워져 재가입 가능)
- 비밀번호는 scrypt(솔트 포함)로 해시 저장, 평문·해시는 어떤 응답에도 노출하지 않음

## 4. DB 스키마 변경 (MEMBER)
| 컬럼 | 타입 | 설명 |
|---|---|---|
| login_id | VARCHAR(20) UNIQUE NULL | 로그인 아이디 (탈퇴 시 NULL → 재사용 가능) |
| password_hash | VARCHAR(255) NULL | `scrypt$salt$key` (탈퇴 시 NULL) |
| member_status | ENUM(ACTIVE, WITHDRAWN) | 계정 상태 |
| withdrawn_at | DATETIME NULL | 탈퇴 시각 |

실제 RDBMS 이전 시 `login_id` UNIQUE 제약으로 중복 가입 경쟁을 막아야 합니다(현재는 단일 스레드 동기 처리로 보장).

## 5. '종료되지 않은 예약' 판별 기준

**활성(active) = `reservation_status` 가 {COMPLETED, CANCELLED, NO_SHOW} 에 속하지 않음.**

| 상태 | 의미 | 탈퇴 |
|---|---|---|
| CONFIRMED + 이용 전(WAITING) | 예약 대기/확정 | 차단 |
| CONFIRMED + IN_USE | 이용 중 | 차단 |
| CONFIRMED + 종료 시각 경과, 관리자 미처리 (STALE) | 처리 누락 | 차단 (관리자가 완료/노쇼 처리해야 해소) |
| COMPLETED / CANCELLED / NO_SHOW | 종료 | 허용 |
| 알 수 없는 상태값 | 데이터 이상 | 차단 (fail-closed) |

예외 처리
- 예약이 종료 상태인데 이용(usage) 행이 WAITING/IN_USE 로 남은 경우 → 종료로 간주(데이터 불일치 방어).
- 판정과 탈퇴 처리는 같은 동기 핸들러 안에서 수행해 "검사 → 탈퇴" 사이 예약이 끼어들 수 없음.
- 탈퇴 후에도 토큰은 즉시 무효(401), 이미 열린 예약 화면의 제출도 401 로 막힘.
- 탈퇴는 소프트 삭제: 이름 "탈퇴회원", 전화 "-", login_id/password_hash 제거, 예약 이력은 보존.
- 고객 취소 가능 조건: CONFIRMED + 모든 이용 WAITING + 시작 시각 이전. 그 외는 매장 문의.

## 6. 보안 메모
- 로그인 오류 메시지 통일 + 더미 해시로 응답시간 균등화(계정 존재 여부 노출 방지)
- 운영 시 `AUTH_SECRET` 환경변수를 반드시 지정, HTTPS 사용
- 관리자 API(`/api/admin/*`)는 아직 인증이 없습니다. 배포 전 별도 보호 필요


## 7. 노쇼 정책
- **자동 노쇼**: 체크인이 없고(모든 USAGE 가 WAITING) 예약 이용 시간의 **1/3** 이 지나면 NO_SHOW. 60분 예약 → 시작 20분 뒤, 90분 → 30분 뒤. 지난 날짜의 미처리 예약도 대상.
  서버가 30초마다 실행하며, 조회·체크인·탈퇴 시에도 먼저 실행합니다. 사유는 `status_note` 에 기록.
- **노쇼 취소(되돌리기)**: 관리자 `POST /api/admin/reservations/:id/revert-no-show`. NO_SHOW → CONFIRMED, 이용 기록 WAITING 복구.
  `no_show_exempt=true` 로 표시해 자동 노쇼가 다시 걸리지 않음. 예약 시간이 아직 안 끝났다면 배정 레인이 정상이어야 함.
- 노쇼 횟수 = 해당 회원의 NO_SHOW 예약 수 (되돌리면 즉시 줄어듦).

## 8. 레인 점검/고장 시 자동 재배정
`PATCH /api/admin/lanes/:id {lane_status}` 가 MAINTENANCE/BROKEN 이면:
1. **이용 중이거나 시작 시각이 지난 예약**: 시스템이 변경·취소하지 않음 → 응답의 `needsStaff` 로 알려 현장에서 직접 안내.
2. **이후 시작 예약**(확정 상태): 먼저 예약한 순으로 처리
   - 대체 레인 = 정상(ACTIVE) + 같은 날짜·시간대 예약 없음 + 이 예약이 이미 쓰는 레인 아님. 원래 번호와 가까운 레인 우선 → 예약·USAGE 의 레인을 교체 (`moved`).
   - 대체 레인이 없으면 예약 전체를 CANCELLED 로 바꾸고 가입한 전화번호로 안내 문자 (`cancelled`).
3. 모든 변경 사유는 예약의 `status_note` 에 남고, 고객의 내 예약 화면에도 표시됩니다.
- 전제: 레인 상태는 하나씩 변경(일괄 변경 없음). 여러 레인을 연달아 바꾸면 그때마다 같은 규칙이 적용됩니다.
- 문자 발송: `SMS_WEBHOOK_URL` 환경변수에 중계 주소를 지정하면 `{to,text}` 를 POST 합니다. 미지정이면 실제 발송 없이 서버 로그와 발송 내역(`LOGGED`)에만 남습니다.

## 9. 관리자 회원정보 조회
- `GET /api/admin/members` → 가입 계정의 아이디 목록만 (`member_id`, `login_id`)
- `GET /api/admin/members/:id` → 이름·전화번호·아이디·가입일·등급·노쇼/완료/취소 횟수·이용 기록(예약 시간, 실제 이용 시각, 상태, 사유)·문자 발송 내역
- 매장에서 직접 등록한 계정 없는 회원은 목록에 나오지 않습니다.

## 10. 레인 잠금: 전체 잠금 + 선택 잠금
| 구분 | 설정 | 효과 범위 |
|---|---|---|
| 전체 잠금 | `PATCH /api/admin/lanes/:id {lane_status: MAINTENANCE\|BROKEN}` | 날짜·시간 구분 없이 그 레인 전체 (끝나지 않은 모든 예약이 대상) |
| 선택 잠금 | `POST /api/admin/lanes/:id/blocks {date,start_time,end_time,block_type,reason?}` | 지정한 날짜·시간대만 (그 시간과 겹치는 예약만 대상) |

- 선택 잠금 해제: `DELETE /api/admin/lane-blocks/:id` (이미 이동·취소된 예약은 되돌리지 않음)
- 저장: `LANE_BLOCK(block_id, lane_id, block_date, start_time, end_time, block_type, reason, created_at)`. LANE.lane_status 는 그대로 유지(전체 잠금).
- 검증: 오늘~60일 이내, 운영 시간 13:00~22:30 안의 30분 단위, 종료>시작, 이미 지난 시간대 불가, 같은 레인의 겹치는 잠금 불가(409 BLOCK_OVERLAP)
- 영향받는 예약 처리는 8절과 동일: 시작 전 예약은 같은 시간대에 비고 정상(ACTIVE)이며 잠금 없는 레인으로 이동, 없으면 취소+문자, 이미 시작된 예약은 `needsStaff`
- 예약 앱: `GET /api/availability` 의 `blocks[]`(레인·시간대)로 겹치는 레인을 선택 불가 처리, 서버도 예약 생성 시 409 로 재검증
- 잠금과 겹치는 예약의 체크인·노쇼 되돌리기는 거부
- 선택 잠금이 막은 시간은 관리자 대시보드 가동률의 분모에서 제외
- 한 번에 한 레인·한 구간씩 설정(여러 날을 한 번에 막는 기능은 없음. 며칠 연속이면 날짜별로 추가하거나 전체 잠금 사용)
