import { useCallback, useEffect, useState } from "react";
import * as api from "../services/api";
import type { Snapshot } from "../types";
import { kstNow, type KstNow } from "../lib/time";

/** 서버 스냅샷 조회 + 새로고침 상태 */
export function useMonitor() {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdated, setLastUpdated] = useState<Date | null>(null);

  const refresh = useCallback(async () => {
    setLoading(true);
    try {
      setSnapshot(await api.fetchSnapshot());
      setLastUpdated(new Date());
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "데이터를 불러오지 못했습니다.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  return { snapshot, loading, error, lastUpdated, refresh };
}

/** 한국 시간 기준 현재 시각 (지연/현재 시각선 갱신용) */
export function useNow(intervalMs = 15000): KstNow {
  const [now, setNow] = useState(() => kstNow());
  useEffect(() => {
    const id = setInterval(() => setNow(kstNow()), intervalMs);
    return () => clearInterval(id);
  }, [intervalMs]);
  return now;
}
