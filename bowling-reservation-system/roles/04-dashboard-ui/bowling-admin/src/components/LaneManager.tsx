import type { Lane, LaneStatus } from "../types";
import { laneDayInfo, type ReservationView } from "../lib/derive";
import { LANE_STATUS } from "../lib/labels";
import { formatDateKo } from "../lib/time";
import Badge from "./Badge";

interface Props {
  lanes: Lane[];
  views: ReservationView[];
  date: string;
  busy: boolean;
  onChange: (lane: Lane, next: LaneStatus) => void;
}

const OPTIONS: LaneStatus[] = ["ACTIVE", "MAINTENANCE", "BROKEN"];

export default function LaneManager({ lanes, views, date, busy, onChange }: Props) {
  const sorted = [...lanes].sort((a, b) => a.lane_number - b.lane_number);
  const blockedCount = sorted.filter((l) => l.lane_status !== "ACTIVE").length;

  return (
    <section>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-2">
        <div>
          <h2 className="text-lg font-bold">레인 상태 관리</h2>
          <p className="text-sm text-slate-500">
            점검/고장으로 바꾸면 타임테이블과 예약 가능 표시에 바로 반영돼요. ({formatDateKo(date)} 기준)
          </p>
        </div>
        <p className="text-sm text-slate-500">
          정상 운영 <b className="text-emerald-600">{sorted.length - blockedCount}</b> / 차단{" "}
          <b className="text-rose-600">{blockedCount}</b>
        </p>
      </div>

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3 2xl:grid-cols-5">
        {sorted.map((lane) => {
          const meta = LANE_STATUS[lane.lane_status];
          const blocked = lane.lane_status !== "ACTIVE";
          const info = laneDayInfo(views, lane.lane_id, date);
          return (
            <div
              key={lane.lane_id}
              className={`rounded-2xl border p-5 shadow-sm ${blocked ? "border-slate-300 bg-slate-50" : "border-slate-200 bg-white"}`}
            >
              <div className="flex items-start justify-between">
                <div>
                  <p className="text-[11px] font-semibold tracking-widest text-slate-400">LANE</p>
                  <p className="text-4xl font-bold leading-none tabular-nums">{lane.lane_number}</p>
                </div>
                <Badge tone={meta.tone} dot>
                  {meta.label}
                </Badge>
              </div>

              <dl className="mt-4 space-y-1.5 text-sm">
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-400">예약 가능</dt>
                  <dd className={`font-semibold ${blocked ? "text-rose-600" : "text-emerald-600"}`}>
                    {blocked ? "불가" : "가능"}
                  </dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-400">당일 예약</dt>
                  <dd className="font-medium">{info.count}건</dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-400">이용 중</dt>
                  <dd className="truncate font-medium">{info.inUse ? `${info.inUse.member?.name} (~${info.inUse.end_time})` : "-"}</dd>
                </div>
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-400">다음 예약</dt>
                  <dd className="truncate font-medium">
                    {info.upcoming ? `${info.upcoming.start_time} ${info.upcoming.member?.name}` : "-"}
                  </dd>
                </div>
              </dl>

              <div className="mt-4 grid grid-cols-3 gap-1 rounded-xl bg-slate-100 p-1">
                {OPTIONS.map((opt) => {
                  const active = lane.lane_status === opt;
                  return (
                    <button
                      key={opt}
                      type="button"
                      disabled={busy || active}
                      onClick={() => onChange(lane, opt)}
                      aria-pressed={active}
                      className={`rounded-lg px-1 py-2 text-xs font-semibold transition ${
                        active
                          ? opt === "ACTIVE"
                            ? "bg-emerald-600 text-white"
                            : opt === "MAINTENANCE"
                              ? "bg-amber-500 text-white"
                              : "bg-rose-600 text-white"
                          : "text-slate-600 hover:bg-white disabled:opacity-50"
                      }`}
                    >
                      {opt === "ACTIVE" ? "정상" : LANE_STATUS[opt].label}
                    </button>
                  );
                })}
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}
