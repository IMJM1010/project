import type { LaneStatus, MemberGrade, ReservationStatus, UsageStatus } from "../types";
import type { Tone } from "../components/Badge";

type Meta = { label: string; tone: Tone };

export const RESERVATION_STATUS: Record<ReservationStatus, Meta> = {
  IN_USE: { label: "이용 중", tone: "emerald" },
  REALLOCATION_FAILED: { label: "재배정 실패", tone: "rose" },
  CONFIRMED: { label: "예약 확정", tone: "blue" },
  COMPLETED: { label: "이용 완료", tone: "slate" },
  CANCELLED: { label: "취소", tone: "gray" },
  NO_SHOW: { label: "노쇼", tone: "rose" },
};

export const USAGE_STATUS: Record<UsageStatus, Meta> = {
  WAITING: { label: "체크인 대기", tone: "amber" },
  IN_USE: { label: "이용 중", tone: "emerald" },
  FINISHED: { label: "이용 종료", tone: "slate" },
  VOID: { label: "미이용", tone: "gray" },
};

export const LANE_STATUS: Record<LaneStatus, Meta> = {
  IN_USE: { label: "이용 중", tone: "emerald" },
  ACTIVE: { label: "정상 운영", tone: "emerald" },
  MAINTENANCE: { label: "점검 중", tone: "amber" },
  BROKEN: { label: "고장", tone: "rose" },
};

export const GRADE: Record<MemberGrade, Meta> = {
  BRONZE: { label: "BRONZE", tone: "gray" },
  SILVER: { label: "SILVER", tone: "slate" },
  GOLD: { label: "GOLD", tone: "amber" },
  VIP: { label: "VIP", tone: "navy" },
};

export const RESERVATION_FILTERS: { value: ReservationStatus | "ALL"; label: string }[] = [
  { value: "ALL", label: "전체" },
  { value: "CONFIRMED", label: "예약 확정" },
  { value: "COMPLETED", label: "이용 완료" },
  { value: "CANCELLED", label: "취소" },
  { value: "NO_SHOW", label: "노쇼" },
];
