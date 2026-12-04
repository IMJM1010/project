import type { LaneStatus, Snapshot } from "../types";

const apiUrl = new URL("../api.php", window.location.href);
let csrf: string | undefined;

async function request<T>(action: string, input?: object): Promise<T> {
  const url = new URL(apiUrl);
  url.searchParams.set("action", action);
  const response = await fetch(url, input === undefined ? {} : {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf ?? "" },
    body: JSON.stringify(input),
  });
  const result = await response.json();
  if (response.status === 401) window.location.assign(new URL("./", apiUrl));
  if (response.status === 403 && result.code === "CSRF") csrf = undefined;
  if (!response.ok) throw new Error(result.message);
  return result;
}

async function change(action: string, input: object): Promise<void> {
  if (!csrf) csrf = (await request<{ csrf: string }>("session")).csrf;
  await request(action, input);
}

export async function fetchSnapshot(): Promise<Snapshot> {
  const { data } = await request<{ data: Snapshot }>("admin-snapshot");
  return {
    ...data,
    lanes: data.lanes.map((lane) => ({
      ...lane,
      lane_status: (lane.lane_status as string) === "AVAILABLE" ? "ACTIVE" : lane.lane_status,
    })),
  };
}

export const checkIn = (id: number, actualPeople: number) =>
  change("admin-reservation", { id, operation: "check-in", actualPeople });
export const finishUsage = (id: number) => change("admin-reservation", { id, operation: "finish" });
export const extendUsage = (id: number, minutes: number) => change("admin-reservation", { id, operation: "extend", minutes });
export const correctNoShow = (id: number, reason: string) => change("admin-reservation", { id, operation: "correct-noshow", reason });
export const correctEnd = (id: number, endTime: string) => change("admin-reservation", { id, operation: "correct-end", endTime });
export const markNoShow = (id: number) => change("admin-reservation", { id, operation: "no-show" });
export const cancelReservation = (id: number) => change("admin-reservation", { id, operation: "cancel" });
export const updateLaneStatus = (id: number, status: LaneStatus) =>
  change("admin-lane", { id, status: status === "ACTIVE" ? "AVAILABLE" : status });
