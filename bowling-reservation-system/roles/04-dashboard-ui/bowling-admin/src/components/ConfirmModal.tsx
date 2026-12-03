import { useEffect, type ReactNode } from "react";
import { TriangleAlert } from "lucide-react";

export interface ConfirmState {
  title: string;
  message: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  onConfirm: () => void;
}

export default function ConfirmModal({ state, onClose }: { state: ConfirmState; onClose: () => void }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  return (
    <div
      className="fixed inset-0 z-[70] flex items-center justify-center bg-navy-900/40 p-4 backdrop-blur-sm"
      onClick={onClose}
    >
      <div
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="confirm-title"
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl"
      >
        <div className="flex items-start gap-3">
          <span
            className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-full ${
              state.danger ? "bg-rose-50 text-rose-500" : "bg-amber-50 text-amber-500"
            }`}
          >
            <TriangleAlert className="h-5 w-5" />
          </span>
          <div className="min-w-0">
            <h2 id="confirm-title" className="text-base font-semibold">
              {state.title}
            </h2>
            <div className="mt-1.5 text-sm text-slate-600">{state.message}</div>
          </div>
        </div>
        <div className="mt-6 flex justify-end gap-2">
          <button
            type="button"
            onClick={onClose}
            className="rounded-xl px-4 py-2.5 text-sm font-medium text-slate-600 hover:bg-slate-100"
          >
            돌아가기
          </button>
          <button
            type="button"
            autoFocus
            onClick={() => {
              state.onConfirm();
              onClose();
            }}
            className={`rounded-xl px-4 py-2.5 text-sm font-semibold text-white ${
              state.danger ? "bg-rose-600 hover:bg-rose-700" : "bg-navy-900 hover:bg-navy-800"
            }`}
          >
            {state.confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}
