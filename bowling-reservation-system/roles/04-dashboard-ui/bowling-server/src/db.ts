/**
 * 서버 DB 계층 — ERD 5개 테이블을 메모리에 들고 있고, 변경 때마다 data/db.json 에 저장합니다.
 * (실제 DB 로 바꿀 때는 이 파일의 함수들만 SQL/ORM 호출로 교체하면 됩니다.)
 */
import fs from "node:fs";
import { randomBytes } from "node:crypto";
import { fileURLToPath } from "node:url";
import type {
  Lane,
  LaneBlock,
  LaneStatus,
  Member,
  MemberGrade,
  Notification,
  PublicMember,
  Reservation,
  ReservationLane,
  ReservationStatus,
  Snapshot,
  Usage,
  UsageStatus,
} from "./types";
import { CLOSE_MIN, OPEN_MIN, SLOT_MIN, kstNow, shiftDate, toHHMM, toMin } from "./time";
import { ApiError } from "./errors";
import {
  DUMMY_HASH,
  TOKEN_TTL_SEC,
  hashPassword,
  normalizePhone,
  signToken,
  validateLoginId,
  validateName,
  validatePassword,
  verifyPassword,
  verifyToken,
} from "./auth";
import { sendSms } from "./sms";

export { ApiError };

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
  seededOn: string; // 시드 데이터를 만든 날짜(KST)
  authSecret: string; // 세션 토큰 서명 키 (환경변수 AUTH_SECRET 이 있으면 그 값을 우선 사용)
  members: Member[];
  reservations: Reservation[];
  reservationLanes: ReservationLane[];
  lanes: Lane[];
  usages: Usage[];
  notifications: Notification[];
  blocks: LaneBlock[];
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
    login_id: null, // 매장 등록 회원(앱 계정 없음)
    password_hash: null,
    member_status: "ACTIVE",
    withdrawn_at: null,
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

  return { seededOn: now.dateKey, authSecret: randomBytes(32).toString("hex"), members, reservations, reservationLanes, lanes, usages, notifications: [], blocks: [] };
}

// ───────── 영속화 (JSON 파일) ─────────
const DATA_FILE = fileURLToPath(new URL("../data/db.json", import.meta.url));

/** 이전 버전 data/db.json 에 계정 필드가 없으면 기본값을 채워 줌 */
function migrate(st: Store): Store {
  let changed = false;
  if (!st.authSecret) {
    st.authSecret = randomBytes(32).toString("hex");
    changed = true;
  }
  for (const m of st.members) {
    if (m.member_status === undefined) {
      m.login_id = null;
      m.password_hash = null;
      m.member_status = "ACTIVE";
      m.withdrawn_at = null;
      changed = true;
    }
  }
  if (!st.notifications) {
    st.notifications = [];
    changed = true;
  }
  if (!st.blocks) {
    st.blocks = [];
    changed = true;
  }
  if (changed) persist(st);
  return st;
}

function load(): Store {
  try {
    if (fs.existsSync(DATA_FILE)) return migrate(JSON.parse(fs.readFileSync(DATA_FILE, "utf-8")) as Store);
  } catch (e) {
    console.warn("data/db.json 을 읽지 못해 새로 생성합니다:", e);
  }
  const fresh = seed();
  persist(fresh);
  return fresh;
}

function persist(s: Store) {
  fs.mkdirSync(fileURLToPath(new URL("../data", import.meta.url)), { recursive: true });
  const tmp = `${DATA_FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(s, null, 2), "utf-8");
  fs.renameSync(tmp, DATA_FILE);
}

const store: Store = load();

/** 상태가 바뀐 뒤 호출해서 파일에 저장 */
export const save = () => persist(store);
export const seededOn = () => store.seededOn;

// ───────── 조회 ─────────
export function getSnapshot(): Snapshot {
  autoNoShow();
  return {
    members: store.members.map(toPublicMember),
    reservations: structuredClone(store.reservations),
    reservationLanes: structuredClone(store.reservationLanes),
    lanes: structuredClone(store.lanes),
    usages: structuredClone(store.usages),
    notifications: structuredClone(store.notifications),
    laneBlocks: structuredClone(store.blocks),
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
  autoNoShow(); // 이미 노쇼 기준을 넘긴 예약이면 먼저 노쇼로 확정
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
  const timeBlocked = blockedLanesInTime(r);
  if (timeBlocked.length > 0) {
    throw new Error(`${timeBlocked.map((n) => `${n}번`).join(", ")} 레인에 이 예약 시간과 겹치는 점검/고장 잠금이 있어 체크인할 수 없습니다.`);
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
  r.status_note = null;
  usagesOf(reservationId).forEach((u) => {
    u.usage_status = "VOID";
    u.actual_start_time = null;
    u.actual_end_time = null;
  });
}
export const markNoShow = (id: number) => {
  voidReservation(id, "NO_SHOW");
  findReservation(id).status_note = "관리자가 노쇼로 처리";
};
export const cancelReservation = (id: number) => voidReservation(id, "CANCELLED");

/**
 * ■ 자동 노쇼: 체크인 없이(모든 USAGE 가 WAITING) 예약 이용 시간의 1/3 이 지나면 노쇼로 처리
 *   예) 60분 예약 → 시작 20분 후, 90분 예약 → 시작 30분 후. 지난 날짜의 미처리 예약도 대상.
 *   관리자가 노쇼를 되돌린 예약(no_show_exempt)은 다시 자동 처리하지 않음.
 *   서버가 30초마다 실행하고, 조회/체크인/탈퇴 시에도 먼저 실행해 결과가 항상 같게 함.
 */
export function autoNoShow(): number {
  const now = kstNow();
  let n = 0;
  for (const r of store.reservations) {
    if (r.reservation_status !== "CONFIRMED" || r.no_show_exempt) continue;
    if (r.reservation_date > now.dateKey) continue;
    const us = usagesOf(r.reservation_id);
    if (us.length === 0 || !us.every((u) => u.usage_status === "WAITING")) continue;
    const duration = toMin(r.end_time) - toMin(r.start_time);
    const elapsed = r.reservation_date < now.dateKey ? Number.POSITIVE_INFINITY : now.minutes - toMin(r.start_time);
    if (elapsed * 3 >= duration) {
      voidReservation(r.reservation_id, "NO_SHOW");
      r.status_note = "체크인 없이 예약 시간의 1/3이 지나 자동으로 노쇼 처리";
      n++;
    }
  }
  if (n > 0) save();
  return n;
}

/** 노쇼 취소(되돌리기): NO_SHOW → CONFIRMED, 이용 기록은 WAITING 으로 복구 */
export function revertNoShow(reservationId: number) {
  const r = findReservation(reservationId);
  if (r.reservation_status !== "NO_SHOW") throw new Error("노쇼 상태의 예약만 되돌릴 수 있습니다.");
  const now = kstNow();
  const ended = r.reservation_date < now.dateKey || (r.reservation_date === now.dateKey && toMin(r.end_time) <= now.minutes);
  if (!ended) {
    const blocked = laneRowsOf(reservationId).filter((l) => l.lane_status !== "ACTIVE");
    if (blocked.length > 0) {
      throw new Error(`${blocked.map((l) => `${l.lane_number}번`).join(", ")} 레인이 점검/고장 상태라 노쇼를 되돌릴 수 없습니다.`);
    }
    const timeBlocked = blockedLanesInTime(r);
    if (timeBlocked.length > 0) {
      throw new Error(`${timeBlocked.map((n) => `${n}번`).join(", ")} 레인에 겹치는 점검/고장 잠금이 있어 노쇼를 되돌릴 수 없습니다.`);
    }
  }
  r.reservation_status = "CONFIRMED";
  r.no_show_exempt = true; // 자동 노쇼가 다시 걸리지 않도록
  r.status_note = "관리자가 노쇼를 취소(되돌림)";
  usagesOf(reservationId).forEach((u) => {
    u.usage_status = "WAITING";
  });
}

const laneRowsOf = (reservationId: number) =>
  store.reservationLanes
    .filter((rl) => rl.reservation_id === reservationId)
    .map((rl) => store.lanes.find((l) => l.lane_id === rl.lane_id)!)
    .filter(Boolean);

// ───────── 레인 점검/고장 → 뒷 타임 예약 자동 재배정 ─────────
export interface AffectedBrief {
  reservation_id: number;
  member_name: string;
  reservation_date: string;
  start_time: string;
  end_time: string;
}
export interface LaneChangeResult {
  moved: (AffectedBrief & { from_lane: number; to_lane: number })[];
  cancelled: (AffectedBrief & { sms: Notification["status"] | "NONE" })[];
  /** 이미 시작된(이용 중/지연) 예약: 시스템이 건드리지 않음 → 현장 직원이 직접 안내 */
  needsStaff: AffectedBrief[];
}

const LANE_STATUS_KO: Record<LaneStatus, string> = { ACTIVE: "정상", MAINTENANCE: "점검", BROKEN: "고장" };

/** 이 레인에 date 의 [s,e) 분과 겹치는 선택 잠금이 있는가 */
const blockOverlaps = (laneId: number, date: string, s: number, e: number) =>
  store.blocks.some((b) => b.lane_id === laneId && b.block_date === date && toMin(b.start_time) < e && s < toMin(b.end_time));

/** 예약 시간과 겹치는 선택 잠금이 걸린 레인 번호들 */
function blockedLanesInTime(r: Reservation): number[] {
  const s = toMin(r.start_time);
  const e = toMin(r.end_time);
  return laneRowsOf(r.reservation_id)
    .filter((l) => blockOverlaps(l.lane_id, r.reservation_date, s, e))
    .map((l) => l.lane_number);
}

function laneBusy(laneId: number, date: string, s: number, e: number, exceptReservationId: number): boolean {
  if (blockOverlaps(laneId, date, s, e)) return true; // 그 시간에 잠긴 레인은 옮겨갈 수 없음
  return store.reservations.some(
    (o) =>
      o.reservation_id !== exceptReservationId &&
      o.reservation_date === date &&
      BLOCKING.includes(o.reservation_status) &&
      toMin(o.start_time) < e &&
      s < toMin(o.end_time) &&
      store.reservationLanes.some((rl) => rl.reservation_id === o.reservation_id && rl.lane_id === laneId),
  );
}

/** 대체 레인: 정상 운영(ACTIVE) + 같은 시간대 예약 없음 + 이 예약이 이미 쓰는 레인 제외. 원래 레인과 번호가 가까운 순 */
function findReplacementLane(r: Reservation, from: Lane): Lane | null {
  const mine = new Set(store.reservationLanes.filter((rl) => rl.reservation_id === r.reservation_id).map((rl) => rl.lane_id));
  const s = toMin(r.start_time);
  const e = toMin(r.end_time);
  const free = store.lanes
    .filter((l) => l.lane_status === "ACTIVE" && !mine.has(l.lane_id) && !laneBusy(l.lane_id, r.reservation_date, s, e, r.reservation_id))
    .sort((a, b) => Math.abs(a.lane_number - from.lane_number) - Math.abs(b.lane_number - from.lane_number) || a.lane_number - b.lane_number);
  return free[0] ?? null;
}

let notificationSeq = 0;
function notify(member: Member | undefined, reservationId: number | null, message: string): Notification["status"] | "NONE" {
  if (!member) return "NONE";
  notificationSeq = Math.max(notificationSeq, ...store.notifications.map((n) => n.notification_id)) + 1;
  const n: Notification = {
    notification_id: notificationSeq,
    member_id: member.member_id,
    reservation_id: reservationId,
    phone: member.phone,
    message,
    status: "LOGGED",
    created_at: new Date().toISOString(),
  };
  store.notifications.push(n);
  if (!/^01\d/.test(member.phone)) {
    n.status = "FAILED"; // 전화번호가 없는(탈퇴 등) 회원
    return n.status;
  }
  void sendSms(member.phone, message).then((st) => {
    n.status = st;
    save();
  });
  return n.status;
}

/**
 * 점검/고장으로 쓸 수 없게 된 레인(lane)의 예약(affected)을 처리하는 공통 규칙 (전체 잠금·선택 잠금 모두 사용)
 *  - 시작했거나 시작 시각이 지난 예약: 건드리지 않음(현장 직원 안내)
 *  - 이후 시작 예약: 같은 시간대에 비어 있고 정상 운영·잠금 없는 레인으로 이동, 없으면 취소 + 문자
 */
function relocateReservations(lane: Lane, affected: Reservation[], ko: string): LaneChangeResult {
  const now = kstNow();
  const result: LaneChangeResult = { moved: [], cancelled: [], needsStaff: [] };
  const brief = (r: Reservation): AffectedBrief => ({
    reservation_id: r.reservation_id,
    member_name: store.members.find((m) => m.member_id === r.member_id)?.name ?? "",
    reservation_date: r.reservation_date,
    start_time: r.start_time,
    end_time: r.end_time,
  });

  for (const r of [...affected].sort((a, b) => a.reservation_id - b.reservation_id)) {
    const started = r.reservation_date === now.dateKey && toMin(r.start_time) <= now.minutes;
    if (started) {
      result.needsStaff.push(brief(r));
      continue;
    }
    const replacement = findReplacementLane(r, lane);
    if (replacement) {
      const row = store.reservationLanes.find((rl) => rl.reservation_id === r.reservation_id && rl.lane_id === lane.lane_id)!;
      row.lane_id = replacement.lane_id;
      store.usages
        .filter((u) => u.reservation_id === r.reservation_id && u.lane_id === lane.lane_id)
        .forEach((u) => (u.lane_id = replacement.lane_id));
      const note = `${lane.lane_number}번 레인 ${ko}으로 ${replacement.lane_number}번 레인으로 자동 이동`;
      r.status_note = r.status_note ? `${r.status_note} / ${note}` : note;
      result.moved.push({ ...brief(r), from_lane: lane.lane_number, to_lane: replacement.lane_number });
    } else {
      voidReservation(r.reservation_id, "CANCELLED");
      r.status_note = `${lane.lane_number}번 레인 ${ko}으로 대체할 수 있는 레인이 없어 자동 취소`;
      const member = store.members.find((m) => m.member_id === r.member_id);
      const [, m, d] = r.reservation_date.split("-").map(Number);
      const sms = notify(
        member,
        r.reservation_id,
        `[스트라이크 볼링] ${member?.name ?? "고객"}님, ${m}/${d} ${r.start_time}~${r.end_time} 예약이 레인 ${ko}으로 이용이 어려워 취소되었습니다. 불편드려 죄송합니다. 다른 시간으로 다시 예약해 주세요.`,
      );
      result.cancelled.push({ ...brief(r), sms });
    }
  }
  return result;
}

const notEnded = (r: Reservation) => {
  const now = kstNow();
  return r.reservation_date > now.dateKey || (r.reservation_date === now.dateKey && toMin(r.end_time) > now.minutes);
};
const confirmedOnLane = (laneId: number) =>
  store.reservations.filter(
    (r) =>
      r.reservation_status === "CONFIRMED" &&
      store.reservationLanes.some((rl) => rl.reservation_id === r.reservation_id && rl.lane_id === laneId),
  );

/** 전체 잠금: 레인 상태를 점검/고장으로 (기간 제한 없음). 아직 끝나지 않은 모든 예약이 대상 */
export function updateLaneStatus(laneId: number, status: LaneStatus): LaneChangeResult {
  const lane = store.lanes.find((l) => l.lane_id === laneId);
  if (!lane) throw new Error("레인을 찾을 수 없습니다.");
  lane.lane_status = status;
  if (status === "ACTIVE") return { moved: [], cancelled: [], needsStaff: [] };
  const affected = confirmedOnLane(laneId).filter(notEnded);
  const result = relocateReservations(lane, affected, LANE_STATUS_KO[status]);
  if (affected.length > 0) save();
  return result;
}

// ───────── 선택 잠금: 특정 날짜·시간대만 레인을 막음 ─────────
export interface AddBlockInput {
  date: unknown;
  start_time: unknown;
  end_time: unknown;
  block_type: unknown;
  reason?: unknown;
}

export function addLaneBlock(laneId: number, input: AddBlockInput): { block: LaneBlock } & LaneChangeResult {
  const lane = store.lanes.find((l) => l.lane_id === laneId);
  if (!lane) throw new Error("레인을 찾을 수 없습니다.");
  const now = kstNow();
  const date = String(input.date ?? "");
  const st = String(input.start_time ?? "");
  const et = String(input.end_time ?? "");
  if (!DATE_RE.test(date)) throw new ApiError(400, "잠금 날짜 형식이 올바르지 않습니다.", "VALIDATION", { field: "date" });
  if (date < now.dateKey || date > shiftDate(now.dateKey, 60)) {
    throw new ApiError(400, "잠금은 오늘부터 60일 이내 날짜만 설정할 수 있습니다.", "VALIDATION", { field: "date" });
  }
  if (!TIME_RE.test(st) || !TIME_RE.test(et)) throw new ApiError(400, "시간 형식이 올바르지 않습니다.", "VALIDATION", { field: "time" });
  const s = toMin(st);
  const e = toMin(et);
  if (s < OPEN_MIN || e > CLOSE_MIN || e <= s || s % SLOT_MIN !== 0 || e % SLOT_MIN !== 0) {
    throw new ApiError(400, "운영 시간(13:00~22:30) 안에서 30분 단위로 시작·종료 시간을 선택해 주세요.", "VALIDATION", { field: "time" });
  }
  if (date === now.dateKey && e <= now.minutes) {
    throw new ApiError(400, "이미 지난 시간대는 잠글 수 없습니다.", "VALIDATION", { field: "time" });
  }
  if (input.block_type !== "MAINTENANCE" && input.block_type !== "BROKEN") {
    throw new ApiError(400, "잠금 유형은 점검 또는 고장이어야 합니다.", "VALIDATION", { field: "block_type" });
  }
  if (blockOverlaps(laneId, date, s, e)) {
    throw new ApiError(409, "이 레인에 같은 시간대와 겹치는 잠금이 이미 있습니다.", "BLOCK_OVERLAP");
  }

  const block: LaneBlock = {
    block_id: Math.max(0, ...store.blocks.map((b) => b.block_id)) + 1,
    lane_id: laneId,
    block_date: date,
    start_time: st,
    end_time: et,
    block_type: input.block_type,
    reason: String(input.reason ?? "").trim().slice(0, 50) || null,
    created_at: new Date().toISOString(),
  };
  store.blocks.push(block);

  // 이 시간대와 겹치는 예약만 대상 (전체 잠금과 같은 이동/취소/현장 안내 규칙)
  const affected = confirmedOnLane(laneId).filter(
    (r) => r.reservation_date === date && toMin(r.start_time) < e && s < toMin(r.end_time) && notEnded(r),
  );
  const result = relocateReservations(lane, affected, LANE_STATUS_KO[block.block_type]);
  save();
  return { block: structuredClone(block), ...result };
}

export function removeLaneBlock(blockId: number) {
  const i = store.blocks.findIndex((b) => b.block_id === blockId);
  if (i < 0) throw new Error("잠금을 찾을 수 없습니다.");
  store.blocks.splice(i, 1); // 이미 이동·취소된 예약은 되돌리지 않음
}


// ───────── 예약 앱용: 가용성 조회 / 예약 생성 ─────────
export const BOOKING_WINDOW_DAYS = 7;
const BLOCKING: ReservationStatus[] = ["CONFIRMED", "COMPLETED", "NO_SHOW"]; // 취소만 레인을 비워 줌
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;

export interface DayAvailability {
  date: string;
  blockedLanes: number[]; // 점검/고장 레인 번호
  bookings: { lane_number: number; start_time: string; end_time: string }[];
  /** 그 날짜의 선택 잠금(점검/고장) 시간대 */
  blocks: { lane_number: number; start_time: string; end_time: string }[];
}

export function getAvailability(date: string): DayAvailability {
  if (!DATE_RE.test(date)) throw new ApiError(400, "date 형식은 YYYY-MM-DD 여야 합니다.");
  const bookings: DayAvailability["bookings"] = [];
  for (const r of store.reservations) {
    if (r.reservation_date !== date || !BLOCKING.includes(r.reservation_status)) continue;
    for (const rl of store.reservationLanes.filter((x) => x.reservation_id === r.reservation_id)) {
      const lane = store.lanes.find((l) => l.lane_id === rl.lane_id);
      if (lane) bookings.push({ lane_number: lane.lane_number, start_time: r.start_time, end_time: r.end_time });
    }
  }
  return {
    date,
    blockedLanes: store.lanes.filter((l) => l.lane_status !== "ACTIVE").map((l) => l.lane_number),
    bookings,
    blocks: store.blocks
      .filter((b) => b.block_date === date)
      .map((b) => ({
        lane_number: store.lanes.find((l) => l.lane_id === b.lane_id)?.lane_number ?? 0,
        start_time: b.start_time,
        end_time: b.end_time,
      })),
  };
}

export interface CreateReservationInput {
  reservation_date: string;
  start_time: string;
  end_time: string;
  person_count: number;
  lane_numbers: number[];
}

/** 예약 앱의 규칙(인원/라인/시간/7일 제한)을 서버에서도 한 번 더 검증한 뒤 저장 */
export function createReservation(memberId: number, input: CreateReservationInput): Reservation {
  const now = kstNow();
  const member = store.members.find((m) => m.member_id === memberId && m.member_status === "ACTIVE");
  if (!member) throw new ApiError(401, "로그인이 필요합니다.", "UNAUTHORIZED");
  const people = Number(input.person_count);
  const lanesWanted = Array.isArray(input.lane_numbers) ? input.lane_numbers.map(Number) : [];

  if (!Number.isInteger(people) || people < 1 || people > 40) throw new ApiError(400, "인원은 1~40명이어야 합니다.");

  const date = input.reservation_date;
  if (!DATE_RE.test(date ?? "")) throw new ApiError(400, "예약 날짜 형식이 올바르지 않습니다.");
  if (date < now.dateKey || date > shiftDate(now.dateKey, BOOKING_WINDOW_DAYS)) {
    throw new ApiError(400, `예약은 오늘부터 ${BOOKING_WINDOW_DAYS}일 이내 날짜만 가능합니다.`);
  }

  if (!TIME_RE.test(input.start_time ?? "") || !TIME_RE.test(input.end_time ?? "")) {
    throw new ApiError(400, "시간 형식이 올바르지 않습니다.");
  }
  const s = toMin(input.start_time);
  const e = toMin(input.end_time);
  if (s < OPEN_MIN || e > CLOSE_MIN || e <= s || s % SLOT_MIN !== 0 || e % SLOT_MIN !== 0) {
    throw new ApiError(400, "운영 시간(13:00~22:30) 안에서 30분 단위로 선택해 주세요.");
  }
  if (date === now.dateKey && s <= now.minutes) throw new ApiError(400, "이미 지난 시간은 예약할 수 없습니다.");

  // 라인 수 / 이용 시간 규칙
  const minLanes = Math.ceil(people / 4);
  const maxLanes = Math.min(people, 10);
  if (new Set(lanesWanted).size !== lanesWanted.length) throw new ApiError(400, "같은 라인을 중복 선택할 수 없습니다.");
  if (lanesWanted.length < minLanes || lanesWanted.length > maxLanes) {
    throw new ApiError(400, `${people}명은 ${minLanes}~${maxLanes}개 라인을 선택해야 합니다.`);
  }
  const blocks = (e - s) / SLOT_MIN;
  const maxBlocks = Math.ceil(people / lanesWanted.length);
  if (blocks > maxBlocks) {
    throw new ApiError(400, `이 인원·라인 수에서는 최대 ${maxBlocks}블록(${maxBlocks * 30}분)까지 이용할 수 있습니다.`);
  }

  // 레인 존재 / 가용 / 시간 겹침
  const laneRows = lanesWanted.map((n) => store.lanes.find((l) => l.lane_number === n));
  if (laneRows.some((l) => !l)) throw new ApiError(400, "존재하지 않는 레인이 포함되어 있습니다.");
  const blockedNow = laneRows.filter((l) => l!.lane_status !== "ACTIVE");
  if (blockedNow.length > 0) {
    throw new ApiError(409, `${blockedNow.map((l) => `${l!.lane_number}번`).join(", ")} 레인은 현재 예약할 수 없습니다.`);
  }
  const timeBlocked = lanesWanted.filter((n) => {
    const l = laneRows.find((x) => x!.lane_number === n)!;
    return blockOverlaps(l.lane_id, date, s, e);
  });
  if (timeBlocked.length > 0) {
    throw new ApiError(409, `${timeBlocked.map((n) => `${n}번`).join(", ")} 레인은 선택한 시간에 점검/고장으로 이용할 수 없습니다.`);
  }
  const av = getAvailability(date);
  const taken = lanesWanted.filter((n) =>
    av.bookings.some((b) => b.lane_number === n && toMin(b.start_time) < e && s < toMin(b.end_time)),
  );
  if (taken.length > 0) {
    throw new ApiError(409, `${taken.map((n) => `${n}번`).join(", ")} 레인은 방금 다른 예약이 들어와 선택할 수 없습니다.`);
  }

  const reservation: Reservation = {
    reservation_id: Math.max(1000, ...store.reservations.map((r) => r.reservation_id)) + 1,
    member_id: member.member_id,
    reservation_date: date,
    start_time: input.start_time,
    end_time: input.end_time,
    person_count: people,
    reservation_status: "CONFIRMED",
  };
  store.reservations.push(reservation);

  let usageId = Math.max(0, ...store.usages.map((u) => u.usage_id));
  for (const lane of laneRows as Lane[]) {
    store.reservationLanes.push({ reservation_id: reservation.reservation_id, lane_id: lane.lane_id });
    store.usages.push({
      usage_id: ++usageId,
      reservation_id: reservation.reservation_id,
      lane_id: lane.lane_id,
      actual_start_time: null,
      actual_end_time: null,
      usage_status: "WAITING",
    });
  }
  save();
  return reservation;
}

// ═══════════════════════════════════════════════════════════
//  회원 계정: 가입 / 로그인 / 내 예약 / 탈퇴
// ═══════════════════════════════════════════════════════════
export function toPublicMember(m: Member): PublicMember {
  const { password_hash: _omit, ...rest } = m;
  void _omit;
  return rest;
}

/** 로그인한 본인에게 내려주는 계정 정보 */
export interface Account {
  member_id: number;
  name: string;
  login_id: string;
  phone: string;
  join_date: string;
  member_grade: MemberGrade;
  no_show_count: number;
}
const noShowCount = (memberId: number) =>
  store.reservations.filter((r) => r.member_id === memberId && r.reservation_status === "NO_SHOW").length;
const toAccount = (m: Member): Account => ({
  member_id: m.member_id,
  name: m.name,
  login_id: m.login_id ?? "",
  phone: m.phone,
  join_date: m.join_date,
  member_grade: m.member_grade,
  no_show_count: noShowCount(m.member_id),
});

const tokenSecret = () => process.env.AUTH_SECRET || store.authSecret;
const issueToken = (m: Member) =>
  signToken({ mid: m.member_id, exp: Math.floor(Date.now() / 1000) + TOKEN_TTL_SEC }, tokenSecret());

export interface Session {
  token: string;
  member: Account;
}
const toSession = (m: Member): Session => ({ token: issueToken(m), member: toAccount(m) });

/** Authorization 헤더의 토큰으로 "현재 ACTIVE 인 회원"을 찾음. 탈퇴한 회원의 토큰은 즉시 무효 */
export function memberFromToken(token: string | undefined): Member {
  const payload = token ? verifyToken(token, tokenSecret()) : null;
  const member = payload ? store.members.find((m) => m.member_id === payload.mid) : undefined;
  if (!member || member.member_status !== "ACTIVE" || !member.login_id) {
    throw new ApiError(401, "로그인이 필요합니다.", "UNAUTHORIZED");
  }
  return member;
}

export const accountOf = (m: Member) => toAccount(m);

// ───────── 회원가입 ─────────
export function isLoginIdAvailable(raw: unknown): boolean {
  const id = validateLoginId(raw);
  return !store.members.some((m) => m.login_id === id);
}

export function signup(input: { name: unknown; login_id: unknown; password: unknown; phone: unknown }): Session {
  const name = validateName(input.name);
  const loginId = validateLoginId(input.login_id);
  const password = validatePassword(input.password, loginId);
  const phone = normalizePhone(input.phone);
  // 단일 스레드에서 동기 처리되므로 "중복 확인 → 저장" 사이에 다른 가입이 끼어들 수 없음
  // (실제 DB 에서는 login_id UNIQUE 제약으로 같은 보장을 해야 함)
  if (store.members.some((m) => m.login_id === loginId)) {
    throw new ApiError(409, "이미 사용 중인 아이디입니다.", "DUPLICATE_ID", { field: "login_id" });
  }
  // 같은 전화번호로는 한 번만 가입 가능 (탈퇴 회원의 번호는 지워지므로 재가입 가능)
  if (store.members.some((m) => m.member_status === "ACTIVE" && m.phone === phone)) {
    throw new ApiError(409, "이미 가입된 전화번호입니다.", "DUPLICATE_PHONE", { field: "phone" });
  }
  const member: Member = {
    member_id: Math.max(0, ...store.members.map((m) => m.member_id)) + 1,
    name,
    phone,
    gender: null,
    join_date: kstNow().dateKey,
    member_grade: "BRONZE",
    login_id: loginId,
    password_hash: hashPassword(password),
    member_status: "ACTIVE",
    withdrawn_at: null,
  };
  store.members.push(member);
  save();
  return toSession(member);
}

// ───────── 로그인 (연속 실패 잠금) ─────────
const MAX_FAILS = 5;
const LOCK_MS = 60_000;
const failures = new Map<string, { count: number; lockedUntil: number }>();

export function login(rawId: unknown, rawPassword: unknown): Session {
  const loginId = String(rawId ?? "").trim().toLowerCase();
  const password = typeof rawPassword === "string" ? rawPassword : "";
  const f = failures.get(loginId);
  if (f && f.lockedUntil > Date.now()) {
    throw new ApiError(429, "로그인 시도가 너무 많습니다. 1분 후 다시 시도해 주세요.", "TOO_MANY_ATTEMPTS");
  }
  const member = store.members.find((m) => m.login_id === loginId && m.member_status === "ACTIVE");
  // 아이디가 없어도 해시 비교를 수행해 응답 시간으로 아이디 존재 여부를 추측하지 못하게 함
  const ok = verifyPassword(password, member?.password_hash ?? DUMMY_HASH);
  if (!member || !ok) {
    // 잠금이 걸렸다가 풀린 경우에만 횟수를 0부터 다시 셈 (lockedUntil === 0 은 아직 잠긴 적 없음)
    const lockExpired = !!f && f.lockedUntil !== 0 && f.lockedUntil <= Date.now();
    const next = { count: (lockExpired ? 0 : (f?.count ?? 0)) + 1, lockedUntil: 0 };
    if (next.count >= MAX_FAILS) next.lockedUntil = Date.now() + LOCK_MS;
    failures.set(loginId, next);
    throw new ApiError(401, "아이디 또는 비밀번호가 올바르지 않습니다.", "INVALID_CREDENTIALS");
  }
  failures.delete(loginId);
  return toSession(member);
}

// ───────── 내 예약 ─────────
/**
 * ■ '종료되지 않은(활성) 예약' 판별 기준
 *   종료된 상태: COMPLETED(이용 완료) · CANCELLED(취소) · NO_SHOW(노쇼)
 *   → 위 3개가 아니면 전부 활성. 즉 CONFIRMED(예약 대기·확정·이용 중) 이거나, 알 수 없는 상태값(fail-closed: 탈퇴 차단 쪽으로 처리)
 *   - USAGE 가 WAITING/IN_USE 로 남아 있어도 예약 상태가 종료 상태면 비활성(데이터 불일치 방어)
 *   - 이용 시간이 이미 지났는데 관리자가 종료/노쇼 처리를 안 한 CONFIRMED 예약도 활성 → 탈퇴 차단 (phase = STALE)
 */
const TERMINAL: ReservationStatus[] = ["COMPLETED", "CANCELLED", "NO_SHOW"];
export const isActiveReservation = (r: Reservation) => !TERMINAL.includes(r.reservation_status);

export type ReservationPhase = "WAITING" | "IN_USE" | "STALE" | "ENDED";

export interface MyReservation {
  reservation_id: number;
  reservation_date: string;
  start_time: string;
  end_time: string;
  person_count: number;
  reservation_status: ReservationStatus;
  lanes: number[]; // 레인 번호
  active: boolean; // 종료되지 않은 예약인가
  phase: ReservationPhase; // WAITING 예약 대기/확정 · IN_USE 이용 중 · STALE 시간이 지났지만 미처리 · ENDED 종료
  can_cancel: boolean; // 고객이 직접 취소할 수 있는가
  status_note: string | null; // 자동 노쇼·레인 이동/취소 등 사유
}

function describe(r: Reservation): MyReservation {
  const now = kstNow();
  const usages = usagesOf(r.reservation_id);
  const active = isActiveReservation(r);
  let phase: ReservationPhase = "ENDED";
  if (active) {
    const ended = r.reservation_date < now.dateKey || (r.reservation_date === now.dateKey && toMin(r.end_time) <= now.minutes);
    phase = usages.some((u) => u.usage_status === "IN_USE") ? "IN_USE" : ended ? "STALE" : "WAITING";
  }
  // 직접 취소: 확정 상태 + 이용 시작 전(모든 USAGE 가 WAITING) + 시작 시간 이전
  const startsLater =
    r.reservation_date > now.dateKey || (r.reservation_date === now.dateKey && toMin(r.start_time) > now.minutes);
  const can_cancel =
    r.reservation_status === "CONFIRMED" && usages.every((u) => u.usage_status === "WAITING") && startsLater;
  const lanes = store.reservationLanes
    .filter((x) => x.reservation_id === r.reservation_id)
    .map((x) => store.lanes.find((l) => l.lane_id === x.lane_id)?.lane_number ?? 0)
    .sort((a, b) => a - b);
  return {
    reservation_id: r.reservation_id,
    reservation_date: r.reservation_date,
    start_time: r.start_time,
    end_time: r.end_time,
    person_count: r.person_count,
    reservation_status: r.reservation_status,
    lanes,
    active,
    phase,
    can_cancel,
    status_note: r.status_note ?? null,
  };
}

export function listMyReservations(memberId: number): MyReservation[] {
  autoNoShow();
  return store.reservations
    .filter((r) => r.member_id === memberId)
    .map(describe)
    .sort((a, b) => (a.reservation_date + a.start_time).localeCompare(b.reservation_date + b.start_time));
}

export function cancelMyReservation(memberId: number, reservationId: number) {
  // 남의 예약이면 존재 여부를 알려주지 않도록 404 로 응답
  const r = store.reservations.find((x) => x.reservation_id === reservationId && x.member_id === memberId);
  if (!r) throw new ApiError(404, "예약을 찾을 수 없습니다.");
  if (!describe(r).can_cancel) {
    throw new ApiError(
      409,
      "이미 시작되었거나 처리가 끝난 예약은 직접 취소할 수 없습니다. 매장에 문의해 주세요.",
      "NOT_CANCELLABLE",
    );
  }
  cancelReservation(reservationId);
  save();
}

// ───────── 회원 탈퇴 ─────────
export const WITHDRAW_BLOCKED_MESSAGE =
  "종료되지 않은 예약이 있어 탈퇴할 수 없습니다. 기존 예약을 완료하거나 취소한 후 다시 시도해 주세요.";

export function withdraw(memberId: number, password: unknown) {
  const member = store.members.find((m) => m.member_id === memberId && m.member_status === "ACTIVE");
  if (!member || !member.password_hash) throw new ApiError(401, "로그인이 필요합니다.", "UNAUTHORIZED");

  // 1) 본인 확인
  if (typeof password !== "string" || !verifyPassword(password, member.password_hash)) {
    throw new ApiError(403, "비밀번호가 올바르지 않습니다.", "WRONG_PASSWORD");
  }

  autoNoShow(); // 노쇼 기준을 넘긴 예약은 먼저 종료 처리한 뒤 판단
  // 2) 종료되지 않은 예약이 1건이라도 있으면 차단 (이 확인과 아래 처리는 한 번에 동기 실행 → 사이에 새 예약이 끼어들 수 없음)
  const blockers = store.reservations.filter((r) => r.member_id === memberId && isActiveReservation(r)).map(describe);
  if (blockers.length > 0) {
    throw new ApiError(409, WITHDRAW_BLOCKED_MESSAGE, "ACTIVE_RESERVATIONS", { reservations: blockers });
  }

  // 3) 탈퇴 처리: 이용 이력(예약/이용 기록)은 통계·정산을 위해 남기고, 개인정보와 로그인 정보는 지움
  member.member_status = "WITHDRAWN";
  member.withdrawn_at = new Date().toISOString();
  member.name = "탈퇴회원";
  member.phone = "-";
  member.login_id = null; // 아이디 재사용 가능
  member.password_hash = null;
  save();
}


// ═══════════════════════════════════════════════════════════
//  관리자: 회원정보 조회
// ═══════════════════════════════════════════════════════════
/** 목록에는 아이디만 내려줌 (가입 계정이 있는 활성 회원) */
export function listMemberIds(): { member_id: number; login_id: string }[] {
  return store.members
    .filter((m) => m.member_status === "ACTIVE" && m.login_id)
    .map((m) => ({ member_id: m.member_id, login_id: m.login_id! }))
    .sort((a, b) => a.login_id.localeCompare(b.login_id));
}

export function memberDetail(memberId: number) {
  const m = store.members.find((x) => x.member_id === memberId && x.member_status === "ACTIVE" && x.login_id);
  if (!m) throw new Error("회원을 찾을 수 없습니다.");
  autoNoShow();
  const history = store.reservations
    .filter((r) => r.member_id === memberId)
    .sort((a, b) => (b.reservation_date + b.start_time).localeCompare(a.reservation_date + a.start_time))
    .map((r) => {
      const us = usagesOf(r.reservation_id);
      const starts = us.map((u) => u.actual_start_time).filter((t): t is string => !!t).sort();
      const ends = us.map((u) => u.actual_end_time).filter((t): t is string => !!t).sort();
      return {
        ...describe(r),
        actual_start_time: starts[0] ?? null,
        actual_end_time: ends[ends.length - 1] ?? null,
      };
    });
  return {
    member_id: m.member_id,
    name: m.name,
    login_id: m.login_id!,
    phone: m.phone,
    join_date: m.join_date,
    member_grade: m.member_grade,
    no_show_count: history.filter((h) => h.reservation_status === "NO_SHOW").length,
    completed_count: history.filter((h) => h.reservation_status === "COMPLETED").length,
    cancelled_count: history.filter((h) => h.reservation_status === "CANCELLED").length,
    history,
    notifications: store.notifications
      .filter((n) => n.member_id === memberId)
      .sort((a, b) => b.created_at.localeCompare(a.created_at)),
  };
}
