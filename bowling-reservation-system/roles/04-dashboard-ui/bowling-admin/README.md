# 스트라이크 볼링 · 관리자 모니터링 (프론트엔드)

React + TypeScript + Tailwind CSS v4 + lucide-react (Vite). 백엔드 없이 Mock 데이터로 동작합니다.

## 실행
```bash
npm install
npm run dev      # http://localhost:5173
npm run build    # 타입 체크 + 프로덕션 빌드
```

## 화면 (탭)
- **현황**: 요약 카드(예약 건수 / 이용 중 레인 / 가동률 / 취소·노쇼) + 레인 타임테이블 + 예약 상세 패널
- **예약 목록**: 날짜·상태·이름/연락처 검색 + 예약 상세 + 상태 변경(체크인/이용 종료/노쇼/취소)
- **레인 관리**: 정상 ↔ 점검/고장 전환 (타임테이블·예약 가능 표시에 즉시 반영)
- **통계**: 시간대별 레인 점유 현황 (확장용 구조)

## 구조
- `src/types.ts`          : ERD(MEMBER, RESERVATION, RESERVATION_LANE, LANE, USAGE) 기준 타입
- `src/services/api.ts`   : **API 계층** — 백엔드 연동 시 이 파일의 함수 본문만 fetch 로 교체
- `src/services/mockDb.ts`: Mock 데이터 생성 + 상태 전이 규칙 (오늘 날짜·현재 KST 시각 기준으로 생성)
- `src/lib/derive.ts`     : 조인/요약/가동률/충돌 계산
- `src/hooks/`            : 스냅샷 조회·폴링, KST 현재 시각
- `src/components/`       : 화면 컴포넌트
