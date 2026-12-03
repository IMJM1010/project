// ERD 테이블 구조 기준 타입 (필드명은 DB 컬럼명 그대로 사용)

// MEMBER
export type MemberGrade = "BRONZE" | "SILVER" | "GOLD" | "VIP";
export interface Member {
  member_id: number;
  name: string;
  phone: string;
  gender: "M" | "F" | null; // 예약 앱에서 가입한 회원은 미입력(null)
  join_date: string; // YYYY-MM-DD
  member_grade: MemberGrade;
  // ── 계정 정보 (회원가입/로그인/탈퇴) ──
  login_id: string | null; // 로그인 아이디(UNIQUE). 매장 등록 회원·탈퇴 회원은 null
  password_hash: string | null; // scrypt 해시. 평문 저장 안 함, API 응답에는 절대 포함하지 않음
  member_status: MemberStatus; // ACTIVE | WITHDRAWN
  withdrawn_at: string | null; // 탈퇴 시각(ISO)
}
export type MemberStatus = "ACTIVE" | "WITHDRAWN";
/** API 로 내보내는 회원 (비밀번호 해시 제외) */
export type PublicMember = Omit<Member, "password_hash">;

// RESERVATION
export type ReservationStatus = "CONFIRMED" | "COMPLETED" | "CANCELLED" | "NO_SHOW";
export interface Reservation {
  reservation_id: number;
  member_id: number;
  reservation_date: string; // YYYY-MM-DD
  start_time: string; // HH:MM
  end_time: string; // HH:MM
  person_count: number;
  reservation_status: ReservationStatus;
  /** 상태가 바뀐 사유 (자동 노쇼, 레인 장애로 이동/취소 등). 화면에 그대로 보여 줌 */
  status_note?: string | null;
  /** 관리자가 노쇼를 되돌린 예약은 자동 노쇼 대상에서 제외 (다시 노쇼로 바뀌는 것 방지) */
  no_show_exempt?: boolean;
}

// LANE_BLOCK (선택 잠금: 특정 날짜·시간대에만 레인을 막음. LANE.lane_status 는 기간 제한 없는 '전체 잠금')
export interface LaneBlock {
  block_id: number;
  lane_id: number;
  block_date: string; // YYYY-MM-DD
  start_time: string; // HH:MM
  end_time: string; // HH:MM
  block_type: "MAINTENANCE" | "BROKEN";
  reason: string | null;
  created_at: string; // ISO
}

// NOTIFICATION (문자 발송 내역)
export interface Notification {
  notification_id: number;
  member_id: number;
  reservation_id: number | null;
  phone: string;
  message: string;
  /** SENT 발송됨 · LOGGED 발송 서비스 미연결(기록만) · FAILED 발송 실패 */
  status: "SENT" | "LOGGED" | "FAILED";
  created_at: string; // ISO
}

// RESERVATION_LANE (예약 1건 ↔ 복수 레인)
export interface ReservationLane {
  reservation_id: number;
  lane_id: number;
}

// LANE
export type LaneStatus = "ACTIVE" | "MAINTENANCE" | "BROKEN";
export interface Lane {
  lane_id: number;
  lane_number: number;
  lane_status: LaneStatus;
}

// USAGE (예약 × 레인별 실제 이용 기록)
export type UsageStatus = "WAITING" | "IN_USE" | "FINISHED" | "VOID";
export interface Usage {
  usage_id: number;
  reservation_id: number;
  lane_id: number;
  actual_start_time: string | null; // HH:MM
  actual_end_time: string | null; // HH:MM
  usage_status: UsageStatus;
}

/** 백엔드가 내려줄 전체 테이블 스냅샷 (API 연동 시 이 형태로 응답을 맞추면 됩니다) */
export interface Snapshot {
  members: PublicMember[];
  reservations: Reservation[];
  reservationLanes: ReservationLane[];
  lanes: Lane[];
  usages: Usage[];
  notifications: Notification[];
  laneBlocks: LaneBlock[];
  fetchedAt: string; // ISO
}
