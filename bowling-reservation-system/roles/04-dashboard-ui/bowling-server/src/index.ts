import express, { type Request, type Response } from "express";
import cors from "cors";
import * as db from "./db";
import type { LaneStatus } from "./types";

const PORT = Number(process.env.PORT ?? 4000);
const app = express();
app.use(cors()); // 로컬 개발용: 예약 앱(5173)·관리자 앱(5174)에서 호출 허용
app.use(express.json());

/** 핸들러 공통 처리: 정상이면 JSON, 오류면 { message, code?, ...data } + 상태 코드 */
function handle(fn: (req: Request) => unknown) {
  return (req: Request, res: Response) => {
    try {
      res.json(fn(req) ?? { ok: true });
    } catch (e) {
      if (e instanceof db.ApiError) {
        return void res.status(e.status).json({ message: e.message, code: e.code, ...e.data });
      }
      const message = e instanceof Error ? e.message : "서버 오류가 발생했습니다.";
      // 상태 전이 규칙 위반은 409, 대상을 못 찾으면 404
      res.status(message.includes("찾을 수 없") ? 404 : 409).json({ message });
    }
  };
}

/** Authorization: Bearer <token> → 현재 로그인한 회원 (없거나 무효면 401) */
const authMember = (req: Request) => db.memberFromToken(req.headers.authorization?.replace(/^Bearer\s+/i, ""));

const idParam = (req: Request, key: string) => {
  const n = Number(req.params[key]);
  if (!Number.isInteger(n)) throw new db.ApiError(400, `${key} 값이 올바르지 않습니다.`);
  return n;
};

// ───────── 공통 ─────────
app.get("/api/health", handle(() => ({ ok: true, seededOn: db.seededOn() })));

// ───────── 회원 (가입 · 로그인 · 탈퇴) ─────────
app.get("/api/auth/check-id", handle((req) => ({ available: db.isLoginIdAvailable(req.query.login_id) })));
app.post("/api/auth/signup", handle((req) => db.signup(req.body ?? {})));
app.post("/api/auth/login", handle((req) => db.login(req.body?.login_id, req.body?.password)));
app.get("/api/auth/me", handle((req) => ({ member: db.accountOf(authMember(req)) })));
app.post(
  "/api/auth/withdraw",
  handle((req) => {
    db.withdraw(authMember(req).member_id, req.body?.password);
  }),
);

// ───────── 내 예약 (로그인 필요) ─────────
app.get("/api/me/reservations", handle((req) => ({ reservations: db.listMyReservations(authMember(req).member_id) })));
app.post(
  "/api/me/reservations/:id/cancel",
  handle((req) => {
    db.cancelMyReservation(authMember(req).member_id, idParam(req, "id"));
  }),
);

// ───────── 예약 앱 ─────────
app.get(
  "/api/availability",
  handle((req) => db.getAvailability(String(req.query.date ?? ""))),
);

app.post(
  "/api/reservations",
  handle((req) => {
    const r = db.createReservation(authMember(req).member_id, req.body ?? {}); // 로그인 필수
    return { reservation_id: r.reservation_id };
  }),
);

// ───────── 관리자 앱 ─────────
app.get("/api/admin/snapshot", handle(() => db.getSnapshot()));

const action = (name: string, fn: (id: number) => void) =>
  app.post(
    `/api/admin/reservations/:id/${name}`,
    handle((req) => {
      fn(idParam(req, "id"));
      db.save();
    }),
  );
action("check-in", db.checkIn);
action("finish", db.finishUsage);
action("no-show", db.markNoShow);
action("cancel", db.cancelReservation);
action("revert-no-show", db.revertNoShow);

// 회원정보 조회 (목록은 아이디만, 상세는 아이디 선택 시)
app.get("/api/admin/members", handle(() => ({ members: db.listMemberIds() })));
app.get("/api/admin/members/:id", handle((req) => db.memberDetail(idParam(req, "id"))));

app.patch(
  "/api/admin/lanes/:laneId",
  handle((req) => {
    const status = req.body?.lane_status as LaneStatus;
    if (!["ACTIVE", "MAINTENANCE", "BROKEN"].includes(status)) {
      throw new db.ApiError(400, "lane_status 값이 올바르지 않습니다.");
    }
    const result = db.updateLaneStatus(idParam(req, "laneId"), status);
    db.save();
    return result; // 이동/취소/현장 대응 필요 예약 목록
  }),
);

// 선택 잠금(특정 날짜·시간대만 점검/고장): 영향받는 예약은 전체 잠금과 같은 규칙으로 자동 이동/취소
app.post(
  "/api/admin/lanes/:laneId/blocks",
  handle((req) => {
    const r = db.addLaneBlock(idParam(req, "laneId"), req.body ?? {});
    db.save();
    return r;
  }),
);
app.delete(
  "/api/admin/lane-blocks/:id",
  handle((req) => {
    db.removeLaneBlock(idParam(req, "id"));
    db.save();
  }),
);

// 체크인 없는 예약 자동 노쇼 (조회 시에도 실행되지만, 아무도 조회하지 않아도 처리되도록 주기 실행)
setInterval(() => db.autoNoShow(), 30_000);

app.listen(PORT, () => {
  console.log(`bowling-server 실행 중: http://localhost:${PORT}`);
  console.log(`데이터 파일: data/db.json (시드 생성일 ${db.seededOn()})`);
});
