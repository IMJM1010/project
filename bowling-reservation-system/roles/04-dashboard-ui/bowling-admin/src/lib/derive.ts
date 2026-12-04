import type { Lane, Member, Snapshot, Usage, UsageStatus } from "../types";
import type { Reservation } from "../types";
import { CLOSE_MIN, OPEN_MIN, SLOT_COUNT, SLOT_MIN, toMin, type KstNow } from "./time";

/** 예약 1건 + 조인된 회원/레인/이용 기록 */
export interface ReservationView extends Reservation {
  member: Member | undefined;
  lanes: Lane[]; // RESERVATION_LANE 조인, 레인 번호 오름차순
  usages: Usage[];
}

export function buildViews(s: Snapshot): ReservationView[] {
  const memberById = new Map<number, Member>(s.members.map((m) => [m.member_id, m]));
  const laneById = new Map<number, Lane>(s.lanes.map((l) => [l.lane_id, l]));
  const lanesByRes = new Map<number, Lane[]>();
  for (const rl of s.reservationLanes) {
    const lane = laneById.get(rl.lane_id);
    if (!lane) continue;
    const arr = lanesByRes.get(rl.reservation_id) ?? [];
    arr.push(lane);
    lanesByRes.set(rl.reservation_id, arr);
  }
  const usagesByRes = new Map<number, Usage[]>();
  for (const u of s.usages) {
    const arr = usagesByRes.get(u.reservation_id) ?? [];
    arr.push(u);
    usagesByRes.set(u.reservation_id, arr);
  }
  return s.reservations
    .map((r) => ({
      ...r,
      member: memberById.get(r.member_id),
      lanes: (lanesByRes.get(r.reservation_id) ?? []).sort((a, b) => a.lane_number - b.lane_number),
      usages: usagesByRes.get(r.reservation_id) ?? [],
    }))
    .sort(
      (a, b) =>
        a.reservation_date.localeCompare(b.reservation_date) ||
        a.start_time.localeCompare(b.start_time) ||
        a.reservation_id - b.reservation_id,
    );
}

// ───────── 이용 상태 ─────────
/** 예약 전체의 이용 상태 요약 (레인별 USAGE 를 하나로 합침) */
export function usageSummary(v: ReservationView): UsageStatus | null {
  if (v.usages.length === 0) return null;
  if (v.usages.some((u) => u.usage_status === "IN_USE")) return "IN_USE";
  if (v.usages.every((u) => u.usage_status === "FINISHED")) return "FINISHED";
  if (v.usages.every((u) => u.usage_status === "VOID")) return "VOID";
  if (v.usages.some((u) => u.usage_status === "FINISHED")) return "FINISHED";
  return "WAITING";
}

/** 타임테이블 블록의 표시 상태 */
export type BlockState = "UPCOMING" | "LATE" | "IN_USE" | "FINISHED" | "NO_SHOW" | "CANCELLED";

export function blockState(v: ReservationView, usage: Usage | undefined, now: KstNow): BlockState {
  if (v.reservation_status === "CANCELLED") return "CANCELLED";
  if (v.reservation_status === "NO_SHOW") return "NO_SHOW";
  if (usage?.usage_status === "IN_USE") return "IN_USE";
  if (usage?.usage_status === "FINISHED" || v.reservation_status === "COMPLETED") return "FINISHED";
  // CONFIRMED + 체크인 대기: 시작 시각이 지났으면 지연
  const startedAlready =
    v.reservation_date < now.dateKey || (v.reservation_date === now.dateKey && toMin(v.start_time) < now.minutes);
  return startedAlready ? "LATE" : "UPCOMING";
}

// ───────── 대시보드 지표 ─────────
export interface Summary {
  total: number;
  confirmed: number;
  completed: number;
  cancelled: number;
  noShow: number;
  inUseLanes: number;
  operableLanes: number;
  bookedMinutes: number;
  capacityMinutes: number;
  utilization: number; // %
}

export function computeSummary(views: ReservationView[], lanes: Lane[], date: string): Summary {
  const day = views.filter((v) => v.reservation_date === date);
  const operable = lanes.filter((l) => l.lane_status === "ACTIVE" || l.lane_status === "IN_USE");
  const operableIds = new Set(operable.map((l) => l.lane_id));

  const inUse = new Set<number>();
  for (const v of day) for (const u of v.usages) if (u.usage_status === "IN_USE") inUse.add(u.lane_id);

  // 가동률 = (취소·노쇼 제외 예약의 레인 점유 시간) ÷ (정상 운영 레인 수 × 운영 시간)
  let booked = 0;
  for (const v of day) {
    if (!["CONFIRMED", "IN_USE", "COMPLETED"].includes(v.reservation_status)) continue;
    const minutes = toMin(v.end_time) - toMin(v.start_time);
    booked += minutes * v.lanes.filter((l) => operableIds.has(l.lane_id)).length;
  }
  const capacity = operable.length * (CLOSE_MIN - OPEN_MIN);

  return {
    total: day.length,
    confirmed: day.filter((v) => v.reservation_status === "CONFIRMED").length,
    completed: day.filter((v) => v.reservation_status === "COMPLETED").length,
    cancelled: day.filter((v) => v.reservation_status === "CANCELLED").length,
    noShow: day.filter((v) => v.reservation_status === "NO_SHOW").length,
    inUseLanes: inUse.size,
    operableLanes: operable.length,
    bookedMinutes: booked,
    capacityMinutes: capacity,
    utilization: capacity === 0 ? 0 : Math.min(100, Math.round((booked / capacity) * 100)),
  };
}

// ───────── 레인 관련 ─────────
/** 레인을 차단할 때 영향받는 예정 예약 (확정 상태이고 아직 끝나지 않은 예약) */
export function laneConflicts(views: ReservationView[], laneId: number, now: KstNow): ReservationView[] {
  return views.filter(
    (v) =>
      v.reservation_status === "CONFIRMED" &&
      v.lanes.some((l) => l.lane_id === laneId) &&
      (v.reservation_date > now.dateKey || (v.reservation_date === now.dateKey && toMin(v.end_time) > now.minutes)),
  );
}

export function laneDayInfo(views: ReservationView[], laneId: number, date: string) {
  const mine = views.filter(
    (v) => v.reservation_date === date && v.lanes.some((l) => l.lane_id === laneId) && v.reservation_status !== "CANCELLED",
  );
  const inUse = mine.find((v) => v.usages.some((u) => u.lane_id === laneId && u.usage_status === "IN_USE"));
  const upcoming = mine.find(
    (v) => v.reservation_status === "CONFIRMED" && v.usages.some((u) => u.lane_id === laneId && u.usage_status === "WAITING"),
  );
  return { count: mine.length, inUse, upcoming };
}

// ───────── 통계 ─────────
/** 30분 블록별 점유 레인 수 (취소·노쇼 제외) */
export function occupancyBySlot(views: ReservationView[], date: string): number[] {
  const arr = Array<number>(SLOT_COUNT).fill(0);
  for (const v of views) {
    if (v.reservation_date !== date) continue;
    if (!["CONFIRMED", "IN_USE", "COMPLETED"].includes(v.reservation_status)) continue;
    const s = Math.max(0, Math.floor((toMin(v.start_time) - OPEN_MIN) / SLOT_MIN));
    const e = Math.min(SLOT_COUNT, Math.ceil((toMin(v.end_time) - OPEN_MIN) / SLOT_MIN));
    for (let i = s; i < e; i++) arr[i] += v.lanes.length;
  }
  return arr;
}
