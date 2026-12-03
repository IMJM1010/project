import { ChevronLeft, ChevronRight, RefreshCw } from "lucide-react";
import { formatDateKo, shiftDate, type KstNow } from "../lib/time";

export type PollSec = 0 | 10 | 30;

interface Props {
  date: string;
  now: KstNow;
  lastUpdated: Date | null;
  loading: boolean;
  pollSec: PollSec;
  onDateChange: (d: string) => void;
  onPollChange: (s: PollSec) => void;
  onRefresh: () => void;
}

const POLL_OPTIONS: { value: PollSec; label: string }[] = [
  { value: 0, label: "수동" },
  { value: 10, label: "10초" },
  { value: 30, label: "30초" },
];

export default function Header({ date, now, lastUpdated, loading, pollSec, onDateChange, onPollChange, onRefresh }: Props) {
  const isToday = date === now.dateKey;
  const updated = lastUpdated
    ? lastUpdated.toLocaleTimeString("ko-KR", { hour12: false, timeZone: "Asia/Seoul" })
    : "-";

  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-[1800px] flex-wrap items-center justify-between gap-x-6 gap-y-3 px-5 py-3.5">
        <div className="flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-navy-900 text-lg font-bold text-white">
            S
          </div>
          <div>
            <p className="text-lg font-bold leading-tight tracking-tight">스트라이크 볼링</p>
            <p className="text-xs text-slate-500">관리자 모니터링</p>
          </div>
        </div>

        {/* 기준 날짜 */}
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={() => onDateChange(shiftDate(date, -1))}
            aria-label="전날"
            className="rounded-lg border border-slate-200 p-2 text-slate-600 hover:bg-slate-50"
          >
            <ChevronLeft className="h-5 w-5" />
          </button>
          <label className="relative">
            <span className="sr-only">기준 날짜</span>
            <input
              type="date"
              value={date}
              onChange={(e) => e.target.value && onDateChange(e.target.value)}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-base font-semibold focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100"
            />
          </label>
          <button
            type="button"
            onClick={() => onDateChange(shiftDate(date, 1))}
            aria-label="다음날"
            className="rounded-lg border border-slate-200 p-2 text-slate-600 hover:bg-slate-50"
          >
            <ChevronRight className="h-5 w-5" />
          </button>
          <button
            type="button"
            onClick={() => onDateChange(now.dateKey)}
            disabled={isToday}
            className="rounded-lg bg-blue-600 px-3.5 py-2 text-sm font-semibold text-white hover:bg-blue-700 disabled:bg-slate-100 disabled:text-slate-400"
          >
            오늘
          </button>
          <span className="ml-2 hidden text-sm text-slate-500 xl:block">{formatDateKo(date)}</span>
        </div>

        {/* 시계 / 갱신 */}
        <div className="flex items-center gap-4">
          <div className="text-right leading-tight">
            <p className="text-xl font-bold tabular-nums">{now.label}</p>
            <p className="text-[11px] text-slate-400">KST 현재 시각</p>
          </div>

          <div className="flex items-center gap-2 rounded-xl border border-slate-200 p-1">
            {POLL_OPTIONS.map((o) => (
              <button
                key={o.value}
                type="button"
                onClick={() => onPollChange(o.value)}
                aria-pressed={pollSec === o.value}
                className={`rounded-lg px-3 py-1.5 text-sm font-medium transition ${
                  pollSec === o.value ? "bg-navy-900 text-white" : "text-slate-600 hover:bg-slate-100"
                }`}
              >
                {o.label}
              </button>
            ))}
          </div>

          <button
            type="button"
            onClick={onRefresh}
            disabled={loading}
            className="flex items-center gap-2 rounded-xl border border-slate-200 px-3.5 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-60"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? "animate-spin" : ""}`} />
            <span className="hidden sm:inline">새로고침</span>
          </button>
          <p className="hidden text-xs text-slate-400 lg:block">
            마지막 갱신
            <br />
            <span className="tabular-nums">{updated}</span>
          </p>
        </div>
      </div>
    </header>
  );
}
