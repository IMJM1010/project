import { Activity, CalendarCheck, Gauge, UserX } from "lucide-react";
import type { ReactNode } from "react";
import type { Summary } from "../lib/derive";

function Card({
  icon,
  label,
  children,
  sub,
  accent,
}: {
  icon: ReactNode;
  label: string;
  children: ReactNode;
  sub: ReactNode;
  accent: string;
}) {
  return (
    <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
      <div className="flex items-center gap-3">
        <span className={`flex h-10 w-10 items-center justify-center rounded-xl ${accent}`}>{icon}</span>
        <p className="text-sm font-medium text-slate-500">{label}</p>
      </div>
      <div className="mt-4 text-4xl font-bold tabular-nums tracking-tight">{children}</div>
      <div className="mt-2 text-sm text-slate-500">{sub}</div>
    </div>
  );
}

export default function SummaryCards({ summary: s }: { summary: Summary }) {
  const hours = (m: number) => Math.round((m / 60) * 10) / 10;
  return (
    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <Card icon={<CalendarCheck className="h-5 w-5" />} label="예약 건수" accent="bg-blue-50 text-blue-600" sub={`확정 ${s.confirmed} · 이용 완료 ${s.completed}`}>
        {s.total}
        <span className="ml-1 text-xl font-semibold text-slate-400">건</span>
      </Card>

      <Card
        icon={<Activity className="h-5 w-5" />}
        label="현재 이용 중인 레인"
        accent="bg-emerald-50 text-emerald-600"
        sub={`정상 운영 ${s.operableLanes}개 중`}
      >
        {s.inUseLanes}
        <span className="ml-1 text-xl font-semibold text-slate-400">개</span>
      </Card>

      <Card
        icon={<Gauge className="h-5 w-5" />}
        label="레인 가동률"
        accent="bg-violet-50 text-violet-600"
        sub={
          <>
            <div className="h-2 overflow-hidden rounded-full bg-slate-100">
              <div className="h-full rounded-full bg-violet-500 transition-all" style={{ width: `${s.utilization}%` }} />
            </div>
            <p className="mt-1.5">
              예약 {hours(s.bookedMinutes)}h / 가용 {hours(s.capacityMinutes)}h
            </p>
          </>
        }
      >
        {s.utilization}
        <span className="ml-1 text-xl font-semibold text-slate-400">%</span>
      </Card>

      <Card icon={<UserX className="h-5 w-5" />} label="취소 / 노쇼" accent="bg-rose-50 text-rose-600" sub="취소 건수 / 노쇼 건수">
        {s.cancelled}
        <span className="mx-1.5 text-2xl font-semibold text-slate-300">/</span>
        <span className="text-rose-600">{s.noShow}</span>
      </Card>
    </div>
  );
}
