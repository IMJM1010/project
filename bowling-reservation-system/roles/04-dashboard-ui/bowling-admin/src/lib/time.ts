// 운영 시간: 13:00 ~ 22:30, 30분 블록
export const OPEN_MIN = 13 * 60;
export const CLOSE_MIN = 22 * 60 + 30;
export const SLOT_MIN = 30;
export const SLOT_COUNT = (CLOSE_MIN - OPEN_MIN) / SLOT_MIN; // 19

export const toMin = (hhmm: string) => {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m;
};

export const toHHMM = (min: number) =>
  `${String(Math.floor(min / 60)).padStart(2, "0")}:${String(min % 60).padStart(2, "0")}`;

export interface KstNow {
  dateKey: string; // YYYY-MM-DD (KST)
  minutes: number; // 0시 기준 분 (KST)
  label: string; // HH:MM
}

const fmt = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** 사용자 PC 시간대와 무관하게 한국 시간(KST) 기준 현재 시각 */
export function kstNow(date: Date = new Date()): KstNow {
  const p = Object.fromEntries(fmt.formatToParts(date).map((x) => [x.type, x.value]));
  const minutes = (Number(p.hour) % 24) * 60 + Number(p.minute);
  return { dateKey: `${p.year}-${p.month}-${p.day}`, minutes, label: toHHMM(minutes) };
}

export function shiftDate(dateKey: string, days: number) {
  const [y, m, d] = dateKey.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];
export function formatDateKo(dateKey: string, withYear = true) {
  const [y, m, d] = dateKey.split("-").map(Number);
  const wd = WEEKDAYS[new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
  return `${withYear ? `${y}년 ` : ""}${m}월 ${d}일 (${wd})`;
}
