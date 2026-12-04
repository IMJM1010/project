// ERD 테이블 구조 기준 타입 (필드명은 DB 컬럼명 그대로 사용)

// MEMBER
export type MemberGrade = "BRONZE" | "SILVER" | "GOLD" | "VIP";
export interface Member {
  member_id: number;
  name: string;
  phone: string;
  gender?: "M" | "F";
  join_date: string; // YYYY-MM-DD
  member_grade?: MemberGrade;
}

// RESERVATION
export type ReservationStatus = "CONFIRMED" | "IN_USE" | "REALLOCATION_FAILED" | "COMPLETED" | "CANCELLED" | "NO_SHOW";
export interface Reservation {
  reservation_id: number;
  member_id: number;
  reservation_date: string; // YYYY-MM-DD
  start_time: string; // HH:MM
  end_time: string; // HH:MM
  person_count: number;
  reservation_status: ReservationStatus;
}

// RESERVATION_LANE (예약 1건 ↔ 복수 레인)
export interface ReservationLane {
  reservation_id: number;
  lane_id: number;
}

// LANE
export type LaneStatus = "ACTIVE" | "IN_USE" | "MAINTENANCE" | "BROKEN";
export interface Lane {
  lane_id: number;
  lane_number: number;
  lane_status: LaneStatus;
}

// USAGE (예약 × 레인별 실제 이용 기록)
export type UsageStatus = "WAITING" | "IN_USE" | "FINISHED" | "VOID";
export interface Usage {
  usage_id: number | null;
  reservation_id: number;
  lane_id: number;
  actual_start_time: string | null; // HH:MM
  actual_end_time: string | null; // HH:MM
  usage_status: UsageStatus;
}

/** 백엔드가 내려줄 전체 테이블 스냅샷 (API 연동 시 이 형태로 응답을 맞추면 됩니다) */
export interface Snapshot {
  members: Member[];
  reservations: Reservation[];
  reservationLanes: ReservationLane[];
  lanes: Lane[];
  usages: Usage[];
  fetchedAt: string; // ISO
}
