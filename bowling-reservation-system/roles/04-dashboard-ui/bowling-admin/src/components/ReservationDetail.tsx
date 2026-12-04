import { CalendarDays, LogIn, LogOut, TriangleAlert, UserX, XCircle } from "lucide-react";
import type { ReactNode } from "react";
import type { ReservationView } from "../lib/derive";
import { usageSummary } from "../lib/derive";
import { LANE_STATUS, RESERVATION_STATUS, USAGE_STATUS } from "../lib/labels";
import { formatDateKo } from "../lib/time";
import Badge from "./Badge";

export type DetailAction = "checkin" | "finish" | "noshow" | "cancel" | "extend" | "correct-noshow" | "correct-end";

interface Props {
  view: ReservationView;
  busy: boolean;
  onAction: (action: DetailAction, view: ReservationView) => void;
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="border-t border-slate-100 px-5 py-4">
      <h3 className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-400">{title}</h3>
      {children}
    </section>
  );
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <dt className="text-xs text-slate-400">{label}</dt>
      <dd className="mt-0.5 text-sm font-medium">{children}</dd>
    </div>
  );
}

export default function ReservationDetail({ view: v, busy, onAction }: Props) {
  const rs = RESERVATION_STATUS[v.reservation_status];
  const us = usageSummary(v);
  const blockedLanes = v.lanes.filter((l) => l.lane_status !== "ACTIVE");

  const hasWaiting = v.usages.some((u) => u.usage_status === "WAITING");
  const hasInUse = v.usages.some((u) => u.usage_status === "IN_USE");
  const hasStarted = v.usages.some((u) => u.usage_status === "IN_USE" || u.usage_status === "FINISHED");
  const confirmed = v.reservation_status === "CONFIRMED";

  const canCheckIn = confirmed && hasWaiting && blockedLanes.length === 0;
  const canFinish = hasInUse;
  const canVoid = confirmed && !hasStarted;

  const btn =
    "flex items-center justify-center gap-1.5 rounded-xl px-3 py-2.5 text-sm font-semibold transition disabled:cursor-not-allowed disabled:opacity-40";

  return (
    <div className="rounded-2xl border border-slate-200 bg-white shadow-sm">
      <div className="px-5 py-4">
        <div className="flex items-start justify-between gap-3">
          <div>
            <p className="text-xs text-slate-400">예약번호 #{v.reservation_id}</p>
            <h2 className="mt-0.5 text-xl font-bold">{v.member?.name ?? "알 수 없음"}</h2>
          </div>
          <div className="flex flex-col items-end gap-1.5">
            <Badge tone={rs.tone} dot>
              예약 · {rs.label}
            </Badge>
            {us && (
              <Badge tone={USAGE_STATUS[us].tone} dot>
                이용 · {USAGE_STATUS[us].label}
              </Badge>
            )}
          </div>
        </div>

        {blockedLanes.length > 0 && confirmed && (
          <div className="mt-3 flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 p-3 text-sm text-rose-700">
            <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0" />
            <span>
              {blockedLanes.map((l) => `${l.lane_number}번`).join(", ")} 레인이 {LANE_STATUS[blockedLanes[0].lane_status].label}{" "}
              상태입니다. 레인 변경 또는 안내가 필요해요.
            </span>
          </div>
        )}
      </div>

      <Section title="예약자 정보">
        <dl className="grid grid-cols-2 gap-4">
          <Field label="이름">{v.member?.name ?? "-"}</Field>
          <Field label="연락처">{v.member?.phone ?? "-"}</Field>
          <Field label="가입일">{v.member?.join_date ?? "-"}</Field>
        </dl>
      </Section>

      <Section title="예약 정보">
        <dl className="grid grid-cols-2 gap-4">
          <Field label="예약 날짜">
            <span className="inline-flex items-center gap-1.5">
              <CalendarDays className="h-4 w-4 text-slate-400" />
              {formatDateKo(v.reservation_date)}
            </span>
          </Field>
          <Field label="예약 시간">
            {v.start_time} ~ {v.end_time}
          </Field>
          <Field label="인원">{v.person_count}명</Field>
          <Field label="예약 상태">{rs.label}</Field>
        </dl>
      </Section>

      <Section title="배정 레인 · 이용 현황">
        <ul className="divide-y divide-slate-100 rounded-xl border border-slate-200">
          {v.lanes.map((lane) => {
            const u = v.usages.find((x) => x.lane_id === lane.lane_id);
            return (
              <li key={lane.lane_id} className="flex flex-wrap items-center justify-between gap-2 px-3.5 py-2.5">
                <div className="flex items-center gap-2">
                  <span className="text-sm font-bold">{lane.lane_number}번</span>
                  {lane.lane_status !== "ACTIVE" && (
                    <Badge tone={LANE_STATUS[lane.lane_status].tone}>{LANE_STATUS[lane.lane_status].label}</Badge>
                  )}
                </div>
                <div className="flex items-center gap-3 text-sm">
                  <span className="tabular-nums text-slate-500">
                    {u?.actual_start_time ?? "--:--"} ~ {u?.actual_end_time ?? "--:--"}
                  </span>
                  {u && <Badge tone={USAGE_STATUS[u.usage_status].tone}>{USAGE_STATUS[u.usage_status].label}</Badge>}
                </div>
              </li>
            );
          })}
        </ul>
        <p className="mt-2 text-xs text-slate-400">실제 이용 시간은 USAGE 기록(체크인/종료 시각) 기준입니다.</p>
      </Section>

      <Section title="상태 변경">
        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            disabled={busy || !canCheckIn}
            onClick={() => onAction("checkin", v)}
            className={`${btn} bg-emerald-600 text-white hover:bg-emerald-700`}
          >
            <LogIn className="h-4 w-4" />
            체크인 (이용 시작)
          </button>
          <button
            type="button"
            disabled={busy || !canFinish}
            onClick={() => onAction("finish", v)}
            className={`${btn} bg-navy-900 text-white hover:bg-navy-800`}
          >
            <LogOut className="h-4 w-4" />
            이용 종료
          </button>
          <button
            type="button"
            disabled={busy || !canVoid}
            onClick={() => onAction("noshow", v)}
            className={`${btn} border border-rose-200 bg-rose-50 text-rose-700 hover:bg-rose-100`}
          >
            <UserX className="h-4 w-4" />
            노쇼 처리
          </button>
          <button
            type="button"
            disabled={busy || !canVoid}
            onClick={() => onAction("cancel", v)}
            className={`${btn} border border-slate-200 bg-white text-slate-700 hover:bg-slate-50`}
          >
            <XCircle className="h-4 w-4" />
            예약 취소
          </button>
        </div>
        {canFinish && <button type="button" disabled={busy} onClick={() => onAction("extend", v)} className={`${btn} mt-3 bg-navy-900 text-white`}>시간 연장</button>}
        {canFinish && <button type="button" disabled={busy} onClick={() => onAction("correct-end", v)} className={`${btn} mt-3 bg-navy-900 text-white`}>이전 영업일 종료 정정</button>}
        {v.reservation_status === "NO_SHOW" && <button type="button" disabled={busy} onClick={() => onAction("correct-noshow", v)} className={`${btn} mt-3 bg-navy-900 text-white`}>노쇼 정정</button>}
        {!canCheckIn && confirmed && blockedLanes.length > 0 && (
          <p className="mt-2 text-xs text-rose-600">점검/고장 레인이 배정되어 체크인할 수 없습니다.</p>
        )}
      </Section>
    </div>
  );
}
