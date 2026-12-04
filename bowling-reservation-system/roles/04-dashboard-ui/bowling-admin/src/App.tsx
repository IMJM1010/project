import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { BarChart3, CircleCheck, ClipboardList, LayoutDashboard, LayoutGrid, TriangleAlert, X } from "lucide-react";
import * as api from "./services/api";
import type { Lane, LaneStatus } from "./types";
import { useMonitor, useNow } from "./hooks/useMonitor";
import { useMediaQuery } from "./hooks/useMediaQuery";
import { buildViews, computeSummary, laneConflicts, type ReservationView } from "./lib/derive";
import { LANE_STATUS } from "./lib/labels";
import Header, { type PollSec } from "./components/Header";
import SummaryCards from "./components/SummaryCards";
import Timetable from "./components/Timetable";
import ReservationList from "./components/ReservationList";
import ReservationDetail, { type DetailAction } from "./components/ReservationDetail";
import LaneManager from "./components/LaneManager";
import StatsPanel from "./components/StatsPanel";
import ConfirmModal, { type ConfirmState } from "./components/ConfirmModal";

type TabId = "overview" | "list" | "lanes" | "stats";

const TABS: { id: TabId; label: string; icon: ReactNode }[] = [
  { id: "overview", label: "현황", icon: <LayoutDashboard className="h-4 w-4" /> },
  { id: "list", label: "예약 목록", icon: <ClipboardList className="h-4 w-4" /> },
  { id: "lanes", label: "레인 관리", icon: <LayoutGrid className="h-4 w-4" /> },
  { id: "stats", label: "통계", icon: <BarChart3 className="h-4 w-4" /> },
];

interface ToastState {
  type: "success" | "error";
  text: string;
}

export default function App() {
  const now = useNow(15000);
  const { snapshot, loading, error, lastUpdated, refresh } = useMonitor();

  const [tab, setTab] = useState<TabId>("overview");
  const [date, setDate] = useState(() => now.dateKey);
  const [pollSec, setPollSec] = useState<PollSec>(0);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [confirm, setConfirm] = useState<ConfirmState | null>(null);
  const [busy, setBusy] = useState(false);
  const [toast, setToast] = useState<ToastState | null>(null);

  const wide = useMediaQuery("(min-width: 1280px)");

  // ── 자동 갱신 (폴링) ──
  useEffect(() => {
    if (pollSec === 0) return;
    const id = setInterval(() => void refresh(), pollSec * 1000);
    return () => clearInterval(id);
  }, [pollSec, refresh]);

  // ── 토스트 자동 닫힘 ──
  useEffect(() => {
    if (!toast) return;
    const id = setTimeout(() => setToast(null), 3000);
    return () => clearTimeout(id);
  }, [toast]);

  const views = useMemo(() => (snapshot ? buildViews(snapshot) : []), [snapshot]);
  const lanes = snapshot?.lanes ?? [];
  const summary = useMemo(() => computeSummary(views, lanes, date), [views, lanes, date]);
  const selected = useMemo(() => views.find((v) => v.reservation_id === selectedId) ?? null, [views, selectedId]);

  /** 서비스 계층 호출 → 성공 시 재조회 + 토스트 */
  const run = useCallback(
    async (fn: () => Promise<void>, successText: string) => {
      setBusy(true);
      try {
        await fn();
        await refresh();
        setToast({ type: "success", text: successText });
      } catch (e) {
        setToast({ type: "error", text: e instanceof Error ? e.message : "처리하지 못했습니다." });
      } finally {
        setBusy(false);
      }
    },
    [refresh],
  );

  const handleAction = (action: DetailAction, v: ReservationView) => {
    const who = `${v.member?.name ?? "예약자"} (#${v.reservation_id})`;
    switch (action) {
      case "checkin": {
        const people = window.prompt("실제 방문 인원", String(v.person_count));
        if (people !== null) void run(() => api.checkIn(v.reservation_id, Number(people)), `${who} 체크인 완료`);
        break;
      }
      case "extend": {
        const minutes = window.prompt("연장할 시간(분)", "30");
        if (minutes !== null) void run(() => api.extendUsage(v.reservation_id, Number(minutes)), "이용 시간을 연장했습니다.");
        break;
      }
      case "correct-noshow": {
        const reason = window.prompt("노쇼 정정 사유");
        if (reason) void run(() => api.correctNoShow(v.reservation_id, reason), "노쇼를 정정했습니다.");
        break;
      }
      case "correct-end": {
        const endTime = window.prompt("실제 종료 시각 (YYYY-MM-DDTHH:MM)");
        if (endTime) void run(() => api.correctEnd(v.reservation_id, endTime), "종료 시각을 정정했습니다.");
        break;
      }
      case "finish":
        void run(() => api.finishUsage(v.reservation_id), `${who} 이용 종료 처리`);
        break;
      case "noshow":
        setConfirm({
          title: "노쇼로 처리할까요?",
          message: `${who} 예약을 노쇼로 처리합니다. 배정된 레인은 다시 비게 됩니다.`,
          confirmLabel: "노쇼 처리",
          danger: true,
          onConfirm: () => void run(() => api.markNoShow(v.reservation_id), `${who} 노쇼 처리 완료`),
        });
        break;
      case "cancel":
        setConfirm({
          title: "예약을 취소할까요?",
          message: `${who} 예약을 취소합니다. 이 작업은 되돌릴 수 없어요.`,
          confirmLabel: "예약 취소",
          danger: true,
          onConfirm: () => void run(() => api.cancelReservation(v.reservation_id), `${who} 예약 취소 완료`),
        });
        break;
    }
  };

  const handleLaneChange = (lane: Lane, next: LaneStatus) => {
    const apply = () =>
      void run(
        () => api.updateLaneStatus(lane.lane_id, next),
        `${lane.lane_number}번 레인을 '${LANE_STATUS[next].label}' 상태로 변경했어요`,
      );
    if (next === "ACTIVE") return apply();

    const conflicts = laneConflicts(views, lane.lane_id, now);
    setConfirm({
      title: `${lane.lane_number}번 레인을 '${LANE_STATUS[next].label}'(으)로 변경할까요?`,
      message:
        conflicts.length > 0 ? (
          <>
            이 레인에 아직 끝나지 않은 확정 예약이 <b className="text-rose-600">{conflicts.length}건</b> 있어요. 변경하면 해당
            예약은 가능한 다른 레인으로 이동합니다. 대체 레인이 부족하면 변경이 취소됩니다.
          </>
        ) : (
          "변경하면 이 레인은 예약 불가 상태가 되고 타임테이블에 차단으로 표시돼요."
        ),
      confirmLabel: "변경",
      danger: conflicts.length > 0,
      onConfirm: apply,
    });
  };

  const detail = selected ? (
    <ReservationDetail view={selected} busy={busy} onAction={handleAction} />
  ) : (
    <div className="rounded-2xl border border-dashed border-slate-300 bg-white/60 p-8 text-center text-sm text-slate-400">
      타임테이블의 예약 블록이나
      <br />
      목록의 예약을 선택하면 상세 정보가 여기에 표시돼요.
    </div>
  );

  /** 넓은 화면: 우측 고정 패널 / 좁은 화면(태블릿): 모달 */
  const withDetail = (main: ReactNode) => (
    <>
      <div className={wide ? "grid items-start gap-5 grid-cols-[minmax(0,1fr)_400px]" : ""}>
        <div className="min-w-0 space-y-6">{main}</div>
        {wide && (
          <div className="sticky top-4 max-h-[calc(100vh-2rem)] overflow-y-auto rounded-2xl">{detail}</div>
        )}
      </div>
      {!wide && selected && (
        <div
          className="fixed inset-0 z-50 flex items-end justify-center bg-navy-900/40 backdrop-blur-sm sm:items-center sm:p-4"
          onClick={() => setSelectedId(null)}
        >
          <div
            role="dialog"
            aria-modal="true"
            onClick={(e) => e.stopPropagation()}
            className="max-h-[92vh] w-full max-w-lg overflow-y-auto rounded-t-2xl bg-slate-50 sm:rounded-2xl"
          >
            <div className="sticky top-0 z-10 flex justify-end bg-slate-50/95 px-3 pt-3 backdrop-blur">
              <button
                type="button"
                onClick={() => setSelectedId(null)}
                className="flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-sm font-medium text-slate-600 hover:bg-slate-200"
              >
                <X className="h-4 w-4" />
                닫기
              </button>
            </div>
            <div className="p-3 pt-1">{detail}</div>
          </div>
        </div>
      )}
    </>
  );

  return (
    <div className="min-h-screen">
      <Header
        date={date}
        now={now}
        lastUpdated={lastUpdated}
        loading={loading}
        pollSec={pollSec}
        onDateChange={setDate}
        onPollChange={setPollSec}
        onRefresh={() => void refresh()}
      />

      <nav className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-[1800px] gap-1 overflow-x-auto px-5">
          {TABS.map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setTab(t.id)}
              aria-current={tab === t.id ? "page" : undefined}
              className={`flex shrink-0 items-center gap-2 border-b-2 px-4 py-3 text-sm font-semibold transition ${
                tab === t.id
                  ? "border-blue-600 text-blue-600"
                  : "border-transparent text-slate-500 hover:text-navy-900"
              }`}
            >
              {t.icon}
              {t.label}
            </button>
          ))}
        </div>
      </nav>

      <main className="mx-auto max-w-[1800px] space-y-6 px-5 py-6">
        {error && (
          <div className="flex items-center justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
            <span className="flex items-center gap-2">
              <TriangleAlert className="h-4 w-4" />
              {error}
            </span>
            <button type="button" onClick={() => void refresh()} className="font-semibold underline">
              다시 시도
            </button>
          </div>
        )}

        {!snapshot ? (
          <div className="py-24 text-center text-slate-400">데이터를 불러오는 중…</div>
        ) : (
          <>
            {tab === "overview" && (
              <>
                <SummaryCards summary={summary} />
                {withDetail(
                  <Timetable
                    date={date}
                    views={views}
                    lanes={lanes}
                    now={now}
                    selectedId={selectedId}
                    onSelect={setSelectedId}
                  />,
                )}
              </>
            )}

            {tab === "list" &&
              withDetail(
                <ReservationList views={views} baseDate={date} selectedId={selectedId} onSelect={setSelectedId} />,
              )}

            {tab === "lanes" && <LaneManager lanes={lanes} views={views} date={date} busy={busy} onChange={handleLaneChange} />}

            {tab === "stats" && <StatsPanel views={views} date={date} laneTotal={lanes.length} />}
          </>
        )}
      </main>

      {confirm && <ConfirmModal state={confirm} onClose={() => setConfirm(null)} />}

      {toast && (
        <div
          role="status"
          className={`fixed bottom-6 left-1/2 z-[80] flex -translate-x-1/2 items-center gap-2 rounded-xl px-4 py-3 text-sm font-medium text-white shadow-lg ${
            toast.type === "success" ? "bg-navy-900" : "bg-rose-600"
          }`}
        >
          {toast.type === "success" ? <CircleCheck className="h-4 w-4" /> : <TriangleAlert className="h-4 w-4" />}
          {toast.text}
        </div>
      )}
    </div>
  );
}
