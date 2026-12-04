import { useMemo, useState } from "react";
import { Clock, TriangleAlert } from "lucide-react";
import type { Lane } from "../types";
import { blockState, type BlockState, type ReservationView } from "../lib/derive";
import { CLOSE_MIN, OPEN_MIN, SLOT_COUNT, SLOT_MIN, formatDateKo, toHHMM, toMin, type KstNow } from "../lib/time";
import { LANE_STATUS, RESERVATION_STATUS } from "../lib/labels";
import Badge from "./Badge";

interface Props {
  date: string;
  views: ReservationView[];
  lanes: Lane[];
  now: KstNow;
  selectedId: number | null;
  onSelect: (reservationId: number) => void;
}

const BLOCK_STYLE: Record<BlockState, { cls: string; label: string; legend: string }> = {
  UPCOMING: { cls: "border-blue-300 bg-blue-50 text-blue-900 hover:bg-blue-100", label: "예약 확정", legend: "bg-blue-200" },
  LATE: { cls: "border-amber-400 bg-amber-50 text-amber-900 hover:bg-amber-100", label: "체크인 지연", legend: "bg-amber-300" },
  IN_USE: { cls: "border-emerald-600 bg-emerald-500 text-white hover:bg-emerald-600", label: "이용 중", legend: "bg-emerald-500" },
  FINISHED: { cls: "border-slate-300 bg-slate-100 text-slate-500 hover:bg-slate-200", label: "이용 종료", legend: "bg-slate-300" },
  NO_SHOW: { cls: "border-rose-300 bg-rose-50 text-rose-700 hover:bg-rose-100", label: "노쇼", legend: "bg-rose-300" },
  CANCELLED: { cls: "border-dashed border-slate-300 bg-white text-slate-400 line-through hover:bg-slate-50", label: "취소", legend: "bg-white ring-1 ring-slate-300" },
};

const HATCH = "repeating-linear-gradient(45deg,#e2e8f0,#e2e8f0 8px,#f1f5f9 8px,#f1f5f9 16px)";

interface Item {
  key: string;
  view: ReservationView;
  state: BlockState;
  startIdx: number;
  endIdx: number;
  blockedLane: boolean;
}

export default function Timetable({ date, views, lanes, now, selectedId, onSelect }: Props) {
  const [showCancelled, setShowCancelled] = useState(false);
  const sortedLanes = useMemo(() => [...lanes].sort((a, b) => a.lane_number - b.lane_number), [lanes]);
  const slots = Array.from({ length: SLOT_COUNT }, (_, i) => i);

  const itemsByLane = useMemo(() => {
    const map = new Map<number, Item[]>();
    for (const v of views) {
      if (v.reservation_date !== date) continue;
      if (v.reservation_status === "CANCELLED" && !showCancelled) continue;
      const startIdx = Math.max(0, Math.floor((toMin(v.start_time) - OPEN_MIN) / SLOT_MIN));
      const endIdx = Math.min(SLOT_COUNT, Math.ceil((toMin(v.end_time) - OPEN_MIN) / SLOT_MIN));
      if (endIdx <= startIdx) continue;
      for (const lane of v.lanes) {
        const usage = v.usages.find((u) => u.lane_id === lane.lane_id);
        const arr = map.get(lane.lane_id) ?? [];
        arr.push({
          key: `${v.reservation_id}-${lane.lane_id}`,
          view: v,
          state: blockState(v, usage, now),
          startIdx,
          endIdx,
          blockedLane: lane.lane_status === "MAINTENANCE",
        });
        map.set(lane.lane_id, arr);
      }
    }
    return map;
  }, [views, date, showCancelled, now]);

  const isToday = date === now.dateKey;
  const nowPct =
    isToday && now.minutes >= OPEN_MIN && now.minutes <= CLOSE_MIN
      ? ((now.minutes - OPEN_MIN) / (CLOSE_MIN - OPEN_MIN)) * 100
      : null;

  return (
    <section className="rounded-2xl border border-slate-200 bg-white shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <div>
          <h2 className="text-lg font-bold">레인 타임테이블</h2>
          <p className="text-sm text-slate-500">
            {formatDateKo(date)} · 운영 {toHHMM(OPEN_MIN)} ~ {toHHMM(CLOSE_MIN)} · 블록을 누르면 상세 정보가 열려요
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-slate-600">
          {(Object.keys(BLOCK_STYLE) as BlockState[]).map((k) => (
            <span key={k} className="flex items-center gap-1.5">
              <span className={`h-3 w-3 rounded ${BLOCK_STYLE[k].legend}`} />
              {BLOCK_STYLE[k].label}
            </span>
          ))}
          <span className="flex items-center gap-1.5">
            <span className="h-3 w-3 rounded" style={{ backgroundImage: HATCH }} />
            예약 불가(점검/고장)
          </span>
          <label className="flex cursor-pointer items-center gap-1.5 font-medium text-slate-700">
            <input
              type="checkbox"
              checked={showCancelled}
              onChange={(e) => setShowCancelled(e.target.checked)}
              className="h-4 w-4 rounded border-slate-300 accent-blue-600"
            />
            취소 예약 표시
          </label>
        </div>
      </div>

      <div className="overflow-x-auto">
        <div className="relative min-w-[1120px]">
          {/* 시간 헤더 */}
          <div className="flex border-b border-slate-200 bg-slate-50">
            <div className="sticky left-0 z-20 w-28 shrink-0 border-r border-slate-200 bg-slate-50 px-3 py-2.5 text-xs font-semibold text-slate-500">
              레인 \ 시간
            </div>
            <div className="grid flex-1" style={{ gridTemplateColumns: `repeat(${SLOT_COUNT}, minmax(0, 1fr))` }}>
              {slots.map((i) => {
                const onHour = i % 2 === 0;
                return (
                  <div
                    key={i}
                    className={`border-l px-1 py-2.5 text-center text-xs tabular-nums ${
                      onHour ? "border-slate-200 font-semibold text-slate-700" : "border-slate-100 text-slate-400"
                    }`}
                  >
                    {toHHMM(OPEN_MIN + i * SLOT_MIN)}
                  </div>
                );
              })}
            </div>
          </div>

          {/* 레인 행 */}
          {sortedLanes.map((lane) => {
            const blocked = lane.lane_status === "MAINTENANCE";
            const items = itemsByLane.get(lane.lane_id) ?? [];
            return (
              <div key={lane.lane_id} className="flex border-b border-slate-100 last:border-b-0">
                <div className="sticky left-0 z-20 flex w-28 shrink-0 flex-col justify-center gap-1 border-r border-slate-200 bg-white px-3 py-2">
                  <span className="text-base font-bold">{lane.lane_number}번 레인</span>
                  {blocked && <Badge tone={LANE_STATUS[lane.lane_status].tone}>{LANE_STATUS[lane.lane_status].label}</Badge>}
                </div>

                <div
                  className="relative grid h-[68px] flex-1"
                  style={{ gridTemplateColumns: `repeat(${SLOT_COUNT}, minmax(0, 1fr))` }}
                >
                  {/* 배경 셀 */}
                  {slots.map((i) => (
                    <div
                      key={i}
                      style={{ gridColumn: i + 1, gridRow: 1 }}
                      className={`border-l ${i % 2 === 0 ? "border-slate-200" : "border-slate-100"}`}
                    />
                  ))}

                  {/* 차단 레인 오버레이 */}
                  {blocked && (
                    <div
                      className="pointer-events-none absolute inset-0 z-0 flex items-center justify-center"
                      style={{ backgroundImage: HATCH }}
                    >
                      <span className="rounded-full bg-white/90 px-3 py-1 text-xs font-semibold text-slate-500 shadow-sm">
                        {LANE_STATUS[lane.lane_status].label} · 예약 불가
                      </span>
                    </div>
                  )}

                  {/* 예약 블록 */}
                  {items.map((it) => {
                    const st = BLOCK_STYLE[it.state];
                    const v = it.view;
                    const tip = `${v.member?.name ?? "-"} · ${v.person_count}명 · ${v.start_time}~${v.end_time} · ${RESERVATION_STATUS[v.reservation_status].label} / ${st.label}`;
                    return (
                      <button
                        key={it.key}
                        type="button"
                        title={tip}
                        onClick={() => onSelect(v.reservation_id)}
                        style={{ gridColumn: `${it.startIdx + 1} / ${it.endIdx + 1}`, gridRow: 1 }}
                        className={`relative z-10 m-1 flex min-w-0 flex-col justify-center overflow-hidden rounded-lg border px-2 py-1 text-left transition ${st.cls} ${
                          selectedId === v.reservation_id ? "ring-2 ring-navy-900 ring-offset-1" : ""
                        }`}
                      >
                        <span className="flex items-center gap-1 truncate text-sm font-semibold leading-tight">
                          {it.state === "LATE" && <Clock className="h-3.5 w-3.5 shrink-0" />}
                          {it.blockedLane && it.state !== "CANCELLED" && (
                            <TriangleAlert className="h-3.5 w-3.5 shrink-0 text-rose-500" />
                          )}
                          <span className="truncate">{v.member?.name ?? "-"}</span>
                        </span>
                        <span className="truncate text-xs leading-tight opacity-80">
                          {v.person_count}명 · {st.label}
                        </span>
                      </button>
                    );
                  })}
                </div>
              </div>
            );
          })}

          {/* 현재 시각 선 */}
          {nowPct !== null && (
            <div
              className="pointer-events-none absolute bottom-0 top-0 z-30 w-0.5 bg-rose-500"
              style={{ left: `calc(7rem + (100% - 7rem) * ${nowPct / 100})` }}
            >
              <span className="absolute -top-0 left-1/2 -translate-x-1/2 rounded-b bg-rose-500 px-1.5 py-0.5 text-[10px] font-bold text-white">
                {now.label}
              </span>
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
