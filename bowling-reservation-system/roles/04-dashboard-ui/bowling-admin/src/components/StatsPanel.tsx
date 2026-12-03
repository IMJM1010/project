import { useMemo } from "react";
import { BarChart3, CalendarRange, PieChart } from "lucide-react";
import type { ReservationView } from "../lib/derive";
import { occupancyBySlot } from "../lib/derive";
import { OPEN_MIN, SLOT_MIN, formatDateKo, toHHMM } from "../lib/time";

interface Props {
  views: ReservationView[];
  date: string;
  laneTotal: number;
}

/**
 * 통계 탭 — 확장용 기본 구조.
 * 현재는 선택 날짜의 시간대별 레인 점유 현황만 구현했고, 나머지는 API 연동 후 채울 자리입니다.
 */
export default function StatsPanel({ views, date, laneTotal }: Props) {
  const slots = useMemo(() => occupancyBySlot(views, date), [views, date]);
  const max = Math.max(laneTotal, ...slots, 1);

  return (
    <div className="space-y-6">
      <section className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex items-center gap-2">
          <BarChart3 className="h-5 w-5 text-blue-600" />
          <h2 className="text-lg font-bold">시간대별 레인 점유</h2>
        </div>
        <p className="mt-1 text-sm text-slate-500">{formatDateKo(date)} · 30분 블록별 예약된 레인 수 (취소·노쇼 제외)</p>

        <div className="mt-6 flex h-56 items-end gap-1.5 overflow-x-auto">
          {slots.map((count, i) => (
            <div key={i} className="flex h-full min-w-8 flex-1 flex-col items-center justify-end gap-1">
              <span className="text-xs font-semibold tabular-nums text-slate-600">{count || ""}</span>
              <div
                className="w-full rounded-t-md bg-blue-500/80 transition-all"
                style={{ height: `${(count / max) * 100}%`, minHeight: count ? 4 : 0 }}
                title={`${toHHMM(OPEN_MIN + i * SLOT_MIN)} · ${count}개 레인`}
              />
              <span className="text-[10px] tabular-nums text-slate-400">
                {i % 2 === 0 ? toHHMM(OPEN_MIN + i * SLOT_MIN).slice(0, 2) : ""}
              </span>
            </div>
          ))}
        </div>
      </section>

      <div className="grid gap-4 md:grid-cols-2">
        {[
          { icon: CalendarRange, title: "요일별·주간 추이", desc: "API 연동 후 기간별 예약 건수와 가동률 추이를 표시할 영역입니다." },
          { icon: PieChart, title: "취소·노쇼율 / 회원 등급 분포", desc: "RESERVATION · MEMBER 집계 API를 붙여 확장할 영역입니다." },
        ].map(({ icon: Icon, title, desc }) => (
          <div key={title} className="rounded-2xl border border-dashed border-slate-300 bg-white/60 p-6">
            <Icon className="h-6 w-6 text-slate-400" />
            <h3 className="mt-3 font-semibold text-slate-600">{title}</h3>
            <p className="mt-1 text-sm text-slate-400">{desc}</p>
          </div>
        ))}
      </div>
    </div>
  );
}
