import { useEffect, useMemo, useState } from "react";
import { Search } from "lucide-react";
import type { ReservationStatus } from "../types";
import { usageSummary, type ReservationView } from "../lib/derive";
import { RESERVATION_FILTERS, RESERVATION_STATUS, USAGE_STATUS } from "../lib/labels";
import { formatDateKo } from "../lib/time";
import Badge from "./Badge";

interface Props {
  views: ReservationView[];
  baseDate: string;
  selectedId: number | null;
  onSelect: (id: number) => void;
}

export default function ReservationList({ views, baseDate, selectedId, onSelect }: Props) {
  const [listDate, setListDate] = useState<string>(baseDate); // '' = 전체 기간
  const [status, setStatus] = useState<ReservationStatus | "ALL">("ALL");
  const [query, setQuery] = useState("");

  // 헤더의 기준 날짜가 바뀌면 목록 날짜 필터도 맞춰 줌
  useEffect(() => setListDate(baseDate), [baseDate]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    const digits = q.replace(/\D/g, "");
    return views.filter((v) => {
      if (listDate && v.reservation_date !== listDate) return false;
      if (status !== "ALL" && v.reservation_status !== status) return false;
      if (q) {
        const nameHit = v.member?.name.toLowerCase().includes(q) ?? false;
        const phoneHit = digits.length > 0 && (v.member?.phone.replace(/\D/g, "").includes(digits) ?? false);
        if (!nameHit && !phoneHit) return false;
      }
      return true;
    });
  }, [views, listDate, status, query]);

  return (
    <section className="rounded-2xl border border-slate-200 bg-white shadow-sm">
      <div className="space-y-3 border-b border-slate-100 p-5">
        <div className="flex flex-wrap items-center gap-2">
          <input
            type="date"
            value={listDate}
            onChange={(e) => setListDate(e.target.value)}
            aria-label="예약 날짜 필터"
            className="rounded-lg border border-slate-200 px-3 py-2 text-sm font-medium focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100"
          />
          <button
            type="button"
            onClick={() => setListDate(baseDate)}
            className="rounded-lg border border-slate-200 px-3 py-2 text-sm font-medium text-slate-600 hover:bg-slate-50"
          >
            기준일
          </button>
          <button
            type="button"
            onClick={() => setListDate("")}
            aria-pressed={listDate === ""}
            className={`rounded-lg border px-3 py-2 text-sm font-medium ${
              listDate === "" ? "border-navy-900 bg-navy-900 text-white" : "border-slate-200 text-slate-600 hover:bg-slate-50"
            }`}
          >
            전체 기간
          </button>

          <div className="relative ml-auto min-w-52 flex-1 sm:max-w-xs">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="이름 또는 연락처 검색"
              className="w-full rounded-lg border border-slate-200 py-2 pl-9 pr-3 text-sm placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100"
            />
          </div>
        </div>

        <div className="flex flex-wrap gap-1.5">
          {RESERVATION_FILTERS.map((f) => (
            <button
              key={f.value}
              type="button"
              onClick={() => setStatus(f.value)}
              aria-pressed={status === f.value}
              className={`rounded-full px-3.5 py-1.5 text-sm font-medium transition ${
                status === f.value ? "bg-blue-600 text-white" : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              {f.label}
            </button>
          ))}
        </div>
      </div>

      <p className="px-5 pt-3 text-sm text-slate-500">
        검색 결과 <b className="text-navy-900">{filtered.length}</b>건{listDate ? ` · ${formatDateKo(listDate)}` : " · 전체 기간"}
      </p>

      {filtered.length === 0 ? (
        <p className="px-5 py-16 text-center text-sm text-slate-400">조건에 맞는 예약이 없습니다.</p>
      ) : (
        <ul className="mt-2 divide-y divide-slate-100 pb-2">
          {filtered.map((v) => {
            const rs = RESERVATION_STATUS[v.reservation_status];
            const us = usageSummary(v);
            const selected = v.reservation_id === selectedId;
            return (
              <li key={v.reservation_id}>
                <button
                  type="button"
                  onClick={() => onSelect(v.reservation_id)}
                  aria-pressed={selected}
                  className={`grid w-full gap-x-4 gap-y-2 px-5 py-3.5 text-left transition sm:grid-cols-[120px_1fr_auto] sm:items-center ${
                    selected ? "bg-blue-50/70" : "hover:bg-slate-50"
                  }`}
                >
                  <div>
                    <p className="text-xs text-slate-400">{formatDateKo(v.reservation_date, false)}</p>
                    <p className="text-sm font-bold tabular-nums">
                      {v.start_time}~{v.end_time}
                    </p>
                  </div>
                  <div className="min-w-0">
                    <p className="truncate text-sm font-semibold">
                      {v.member?.name ?? "-"} <span className="font-normal text-slate-400">· {v.person_count}명</span>
                    </p>
                    <p className="truncate text-xs text-slate-500">
                      {v.member?.phone} · 레인 {v.lanes.map((l) => `${l.lane_number}번`).join(", ")}
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge tone={rs.tone}>{rs.label}</Badge>
                    {us && <Badge tone={USAGE_STATUS[us].tone}>{USAGE_STATUS[us].label}</Badge>}
                  </div>
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
