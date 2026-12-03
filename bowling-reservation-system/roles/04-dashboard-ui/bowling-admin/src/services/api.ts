/**
 * API 서비스 계층 — 화면(컴포넌트)은 오직 이 파일의 함수만 호출합니다.
 * 백엔드 연동 시 각 함수 본문을 fetch/axios 호출로 교체하면 UI 코드는 그대로 둘 수 있습니다.
 *
 *  fetchSnapshot        → GET    /api/admin/snapshot
 *  checkIn              → POST   /api/admin/reservations/:id/check-in
 *  finishUsage          → POST   /api/admin/reservations/:id/finish
 *  markNoShow           → POST   /api/admin/reservations/:id/no-show
 *  cancelReservation    → POST   /api/admin/reservations/:id/cancel
 *  updateLaneStatus     → PATCH  /api/admin/lanes/:laneId  { lane_status }
 */
import type { LaneStatus, Snapshot } from "../types";
import * as db from "./mockDb";

const latency = (ms = 150) => new Promise<void>((resolve) => setTimeout(resolve, ms));

export async function fetchSnapshot(): Promise<Snapshot> {
  await latency();
  return db.getSnapshot();
}

export async function checkIn(reservationId: number): Promise<void> {
  await latency();
  db.checkIn(reservationId);
}

export async function finishUsage(reservationId: number): Promise<void> {
  await latency();
  db.finishUsage(reservationId);
}

export async function markNoShow(reservationId: number): Promise<void> {
  await latency();
  db.markNoShow(reservationId);
}

export async function cancelReservation(reservationId: number): Promise<void> {
  await latency();
  db.cancelReservation(reservationId);
}

export async function updateLaneStatus(laneId: number, status: LaneStatus): Promise<void> {
  await latency();
  db.updateLaneStatus(laneId, status);
}
