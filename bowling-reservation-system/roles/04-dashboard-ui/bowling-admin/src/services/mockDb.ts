/**
 * 메모리 Mock DB — 실제 백엔드(서버 + DB)가 하는 일을 흉내냅니다.
 * 상태 전이 규칙(체크인/종료/노쇼/취소/레인 차단)도 서버 쪽 로직으로 가정하고 여기에 둡니다.
 * 백엔드 연동 시 이 파일은 삭제하고 services/api.ts 만 fetch 호출로 교체하면 됩니다.
 */
import type {
  Lane,
  LaneStatus,
  Member,
  MemberGrade,
  Reservation,
  ReservationLane,
  ReservationStatus,
  Snapshot,
  Usage,
  UsageStatus,
} from "../types";
import { kstNow, shiftDate, toHHMM, toMin } from "../lib/time";

// ───────── MEMBER 시드 (가상 데이터) ─────────
const MEMBER_SEEDS: [string, string, "M" | "F", MemberGrade, string][] = [
  ["김민준", "010-5550-1001", "M", "GOLD", "2023-03-12"],
  ["이서연", "010-5550-1002", "F", "VIP", "2022-11-05"],
  ["박지호", "010-5550-1003", "M", "SILVER", "2024-01-20"],
  ["최수아", "010-5550-1004", "F", "BRONZE", "2025-02-14"],
  ["정우진", "010-5550-1005", "M", "GOLD", "2023-07-30"],
  ["강하은", "010-5550-1006", "F", "SILVER", "2024-06-08"],
  ["조현우", "010-5550-1007", "M", "BRONZE", "2025-05-19"],
  ["윤지민", "010-5550-1008", "F", "VIP", "2021-12-24"],
  ["장서준", "010-5550-1009", "M", "SILVER", "2024-09-02"],
  ["임나연", "010-5550-1010", "F", "GOLD", "2023-10-11"],
  ["한도윤", "010-5550-1011", "M", "BRONZE", "2025-08-27"],
  ["오채원", "010-5550-1012", "F", "SILVER", "2024-03-15"],
  ["서지안", "010-5550-1013", "F", "BRONZE", "2025-09-09"],
  ["신예준", "010-5550-1014", "M", "GOLD", "2023-05-22"],
  ["권하린", "010-5550-1015", "F", "SILVER", "2024-11-30"],
  ["배건우", "010-5550-1016", "M", "VIP", "2022-04-17"],
  ["황소윤", "010-5550-1017", "F", "BRONZE", "2025-06-03"],
  ["문태현", "010-5550-1018", "M", "SILVER", "2024-02-28"],
  ["송유나", "010-5550-1019", "F", "GOLD", "2023-12-06"],
  ["노재현", "010-5550-1020", "M", "BRONZE", "2025-10-12"],
];

// ───────── RESERVATION 시드 (day: 오늘 기준 일수 오프셋) ─────────
interface Seed {
  d: number;
  m: number; // MEMBER_SEEDS index
  s: string;
  e: string;
  p: number;
  l: number[]; // lane_id (= lane_number)
  force?: "CANCELLED" | "NO_SHOW";
  late?: boolean; // 시작 시각이 지났는데 체크인 안 한 상태(지연)로 만들기
}

const SEEDS: Seed[] = [
  // 오늘
  { d: 0, m: 0, s: "13:00", e: "14:30", p: 3, l: [1] },
  { d: 0, m: 1, s: "13:00", e: "15:00", p: 8, l: [2, 3] },
  { d: 0, m: 2, s: "13:30", e: "14:30", p: 2, l: [4] },
  { d: 0, m: 18, s: "14:00", e: "15:00", p: 2, l: [8], force: "CANCELLED" },
  { d: 0, m: 3, s: "14:30", e: "16:00", p: 3, l: [5] },
  { d: 0, m: 4, s: "15:00", e: "16:00", p: 2, l: [1] },
  { d: 0, m: 5, s: "15:00", e: "16:30", p: 6, l: [3, 4] },
  { d: 0, m: 6, s: "16:00", e: "17:00", p: 2, l: [5] },
  { d: 0, m: 19, s: "16:00", e: "17:00", p: 2, l: [10], force: "NO_SHOW" },
  { d: 0, m: 7, s: "16:30", e: "18:30", p: 8, l: [1, 2] },
  { d: 0, m: 8, s: "17:00", e: "18:00", p: 2, l: [6] },
  { d: 0, m: 9, s: "17:30", e: "19:00", p: 3, l: [3] },
  { d: 0, m: 10, s: "18:00", e: "19:30", p: 5, l: [4, 5] },
  { d: 0, m: 11, s: "18:30", e: "20:30", p: 8, l: [6, 8], late: true },
  { d: 0, m: 12, s: "19:00", e: "20:00", p: 2, l: [9] },
  { d: 0, m: 13, s: "19:30", e: "21:00", p: 3, l: [1] },
  { d: 0, m: 14, s: "20:00", e: "22:00", p: 8, l: [2, 3] },
  { d: 0, m: 15, s: "20:30", e: "21:30", p: 2, l: [4] },
  { d: 0, m: 16, s: "21:00", e: "22:30", p: 3, l: [5] },
  { d: 0, m: 17, s: "21:30", e: "22:30", p: 2, l: [10] },
  // 어제
  { d: -1, m: 0, s: "13:00", e: "14:00", p: 2, l: [1] },
  { d: -1, m: 3, s: "14:00", e: "16:00", p: 8, l: [2, 3] },
  { d: -1, m: 5, s: "15:00", e: "16:00", p: 2, l: [4] },
  { d: -1, m: 8, s: "16:30", e: "18:00", p: 3, l: [1] },
  { d: -1, m: 18, s: "17:00", e: "18:00", p: 2, l: [9], force: "CANCELLED" },
  { d: -1, m: 12, s: "18:00", e: "20:00", p: 8, l: [5, 6] },
  { d: -1, m: 14, s: "19:00", e: "20:00", p: 2, l: [2] },
  { d: -1, m: 16, s: "20:00", e: "21:30", p: 3, l: [3] },
  { d: -1, m: 19, s: "21:00", e: "22:00", p: 2, l: [8], force: "NO_SHOW" },
  // 내일 이후
  { d: 1, m: 1, s: "14:00", e: "15:30", p: 3, l: [1] },
  { d: 1, m: 4, s: "15:00", e: "17:00", p: 8, l: [2, 3] },
  { d: 1, m: 7, s: "18:00", e: "19:00", p: 2, l: [4] },
  { d: 1, m: 9, s: "19:00", e: "20:30", p: 5, l: [5, 6] },
  { d: 1, m: 11, s: "20:00", e: "21:00", p: 2, l: [1] },
  { d: 2, m: 2, s: "13:30", e: "14:30", p: 2, l: [1] },
  { d: 2, m: 17, s: "16:00", e: "17:00", p: 2, l: [2], force: "CANCELLED" },
  { d: 2, m: 6, s: "17:00", e: "19:00", p: 8, l: [2, 3] },
  { d: 2, m: 10, s: "19:30", e: "21:00", p: 3, l: [4] },
  { d: 3, m: 13, s: "15:00", e: "16:30", p: 3, l: [1] },
  { d: 3, m: 15, s: "20:00", e: "22:00", p: 8, l: [5, 6] },
];

interface Store {
  members: Member[];
  reservations: Reservation[];
  reservationLanes: ReservationLane[];
  lanes: Lane[];
  usages: Usage[];
}

function seed(): Store {
  const now = kstNow();
  const members: Member[] = MEMBER_SEEDS.map(([name, phone, gender, grade, join], i) => ({
    member_id: i + 1,
    name,
    phone,
    gender,
    join_date: join,
    member_grade: grade,
  }));
  // 7번 레인은 점검 중으로 시작
  const lanes: Lane[] = Array.from({ length: 10 }, (_, i) => ({
    lane_id: i + 1,
    lane_number: i + 1,
    lane_status: i + 1 === 7 ? "MAINTENANCE" : "ACTIVE",
  }));

  const reservations: Reservation[] = [];
  const reservationLanes: ReservationLane[] = [];
  const usages: Usage[] = [];
  let usageId = 1;

  SEEDS.forEach((s, i) => {
    const id = 1001 + i;
    const startM = toMin(s.s);
    const endM = toMin(s.e);
    const past = s.d < 0 || (s.d === 0 && endM <= now.minutes);
    const ongoing = s.d === 0 && startM <= now.minutes && now.minutes < endM;

    let status: ReservationStatus;
    let usageStatus: UsageStatus;
    if (s.force === "CANCELLED") {
      status = "CANCELLED";
      usageStatus = "VOID";
    } else if (s.force === "NO_SHOW" && (s.d < 0 || (s.d === 0 && startM < now.minutes))) {
      status = "NO_SHOW";
      usageStatus = "VOID";
    } else if (past) {
      status = "COMPLETED";
      usageStatus = "FINISHED";
    } else if (ongoing && !s.late) {
      status = "CONFIRMED";
      usageStatus = "IN_USE";
    } else {
      status = "CONFIRMED";
      usageStatus = "WAITING";
    }

    reservations.push({
      reservation_id: id,
      member_id: s.m + 1,
      reservation_date: shiftDate(now.dateKey, s.d),
      start_time: s.s,
      end_time: s.e,
      person_count: s.p,
      reservation_status: status,
    });

    for (const laneId of s.l) {
      reservationLanes.push({ reservation_id: id, lane_id: laneId });
      const off = (id + laneId) % 4;
      let start: string | null = null;
      let end: string | null = null;
      if (usageStatus === "FINISHED") {
        start = toHHMM(startM + off);
        end = toHHMM(endM);
      } else if (usageStatus === "IN_USE") {
        start = toHHMM(Math.min(startM + off, now.minutes));
      }
      usages.push({
        usage_id: usageId++,
        reservation_id: id,
        lane_id: laneId,
        actual_start_time: start,
        actual_end_time: end,
        usage_status: usageStatus,
      });
    }
  });

  return { members, reservations, reservationLanes, lanes, usages };
}

const store: Store = seed();

// ───────── 조회 ─────────
export function getSnapshot(): Snapshot {
  return {
    members: structuredClone(store.members),
    reservations: structuredClone(store.reservations),
    reservationLanes: structuredClone(store.reservationLanes),
    lanes: structuredClone(store.lanes),
    usages: structuredClone(store.usages),
    fetchedAt: new Date().toISOString(),
  };
}

// ───────── 상태 변경 (서버 비즈니스 규칙) ─────────
function findReservation(id: number) {
  const r = store.reservations.find((x) => x.reservation_id === id);
  if (!r) throw new Error("예약을 찾을 수 없습니다.");
  return r;
}
const usagesOf = (id: number) => store.usages.filter((u) => u.reservation_id === id);

export function checkIn(reservationId: number) {
  const r = findReservation(reservationId);
  if (r.reservation_status !== "CONFIRMED") throw new Error("예약 확정 상태에서만 체크인할 수 있습니다.");
  const waiting = usagesOf(reservationId).filter((u) => u.usage_status === "WAITING");
  if (waiting.length === 0) throw new Error("이미 체크인된 예약입니다.");
  const blocked = store.reservationLanes
    .filter((rl) => rl.reservation_id === reservationId)
    .map((rl) => store.lanes.find((l) => l.lane_id === rl.lane_id)!)
    .filter((l) => l.lane_status !== "ACTIVE");
  if (blocked.length > 0) {
    throw new Error(`${blocked.map((l) => `${l.lane_number}번`).join(", ")} 레인이 점검/고장 상태라 체크인할 수 없습니다.`);
  }
  const label = kstNow().label;
  waiting.forEach((u) => {
    u.usage_status = "IN_USE";
    u.actual_start_time = label;
  });
}

export function finishUsage(reservationId: number) {
  const r = findReservation(reservationId);
  const inUse = usagesOf(reservationId).filter((u) => u.usage_status === "IN_USE");
  if (inUse.length === 0) throw new Error("이용 중인 레인이 없습니다.");
  const label = kstNow().label;
  inUse.forEach((u) => {
    u.usage_status = "FINISHED";
    u.actual_end_time = label;
  });
  const remaining = usagesOf(reservationId).some((u) => u.usage_status === "WAITING" || u.usage_status === "IN_USE");
  if (!remaining) r.reservation_status = "COMPLETED";
}

function voidReservation(reservationId: number, next: "NO_SHOW" | "CANCELLED") {
  const r = findReservation(reservationId);
  if (r.reservation_status !== "CONFIRMED") throw new Error("예약 확정 상태에서만 처리할 수 있습니다.");
  if (usagesOf(reservationId).some((u) => u.usage_status === "IN_USE" || u.usage_status === "FINISHED")) {
    throw new Error("이미 이용이 시작된 예약은 처리할 수 없습니다.");
  }
  r.reservation_status = next;
  usagesOf(reservationId).forEach((u) => {
    u.usage_status = "VOID";
    u.actual_start_time = null;
    u.actual_end_time = null;
  });
}
export const markNoShow = (id: number) => voidReservation(id, "NO_SHOW");
export const cancelReservation = (id: number) => voidReservation(id, "CANCELLED");

export function updateLaneStatus(laneId: number, status: LaneStatus) {
  const lane = store.lanes.find((l) => l.lane_id === laneId);
  if (!lane) throw new Error("레인을 찾을 수 없습니다.");
  lane.lane_status = status;
}
