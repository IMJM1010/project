// 비밀번호 해시(scrypt) · 세션 토큰(HMAC 서명) · 입력값 검증
import { createHmac, randomBytes, scryptSync, timingSafeEqual } from "node:crypto";
import { ApiError } from "./errors";

// ───────── 비밀번호 해시 ─────────
// 형식: scrypt$<salt hex>$<key hex>  (계정마다 무작위 salt, 평문은 저장하지 않음)
export function hashPassword(password: string): string {
  const salt = randomBytes(16);
  const key = scryptSync(password, salt, 64);
  return `scrypt$${salt.toString("hex")}$${key.toString("hex")}`;
}

export function verifyPassword(password: string, stored: string): boolean {
  const [scheme, saltHex, keyHex] = stored.split("$");
  if (scheme !== "scrypt" || !saltHex || !keyHex) return false;
  const expected = Buffer.from(keyHex, "hex");
  const actual = scryptSync(password, Buffer.from(saltHex, "hex"), expected.length);
  return timingSafeEqual(actual, expected);
}

/** 존재하지 않는 아이디로 로그인해도 해시 비교 시간이 비슷해지도록 쓰는 더미 해시 */
export const DUMMY_HASH = hashPassword("dummy-password-1");

// ───────── 세션 토큰 ─────────
// 형식: <base64url(payload)>.<base64url(HMAC-SHA256)> — payload = { mid, exp(초) }
export const TOKEN_TTL_SEC = 7 * 24 * 60 * 60;

export interface TokenPayload {
  mid: number;
  exp: number;
}

const b64 = (buf: Buffer | string) => Buffer.from(buf).toString("base64url");

export function signToken(payload: TokenPayload, secret: string): string {
  const body = b64(JSON.stringify(payload));
  const sig = b64(createHmac("sha256", secret).update(body).digest());
  return `${body}.${sig}`;
}

export function verifyToken(token: string, secret: string): TokenPayload | null {
  const [body, sig] = token.split(".");
  if (!body || !sig) return null;
  const expected = createHmac("sha256", secret).update(body).digest();
  const given = Buffer.from(sig, "base64url");
  if (given.length !== expected.length || !timingSafeEqual(given, expected)) return null;
  try {
    const payload = JSON.parse(Buffer.from(body, "base64url").toString("utf-8")) as TokenPayload;
    if (typeof payload.mid !== "number" || typeof payload.exp !== "number") return null;
    return payload.exp > Math.floor(Date.now() / 1000) ? payload : null;
  } catch {
    return null;
  }
}

// ───────── 입력값 검증 (프론트와 같은 규칙) ─────────
const LOGIN_ID_RE = /^[a-z][a-z0-9_]{3,19}$/;
const PASSWORD_RE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,64}$/;
const PHONE_RE = /^01[016789]\d{7,8}$/;

const invalid = (field: string, message: string) => new ApiError(400, message, "VALIDATION", { field });

/** 아이디: 영문 소문자로 시작, 소문자·숫자·밑줄 4~20자. 대소문자는 소문자로 통일 */
export function validateLoginId(raw: unknown): string {
  const id = String(raw ?? "").trim().toLowerCase();
  if (!LOGIN_ID_RE.test(id)) {
    throw invalid("login_id", "아이디는 영문 소문자로 시작하는 4~20자의 영문 소문자·숫자·밑줄(_)만 사용할 수 있습니다.");
  }
  return id;
}

/** 비밀번호: 영문+숫자 포함 8~64자, 공백 불가, 아이디와 동일 불가 */
export function validatePassword(raw: unknown, loginId: string): string {
  const pw = typeof raw === "string" ? raw : "";
  if (!PASSWORD_RE.test(pw)) {
    throw invalid("password", "비밀번호는 영문과 숫자를 모두 포함한 8~64자여야 하며 공백을 포함할 수 없습니다.");
  }
  if (pw.toLowerCase() === loginId) throw invalid("password", "비밀번호는 아이디와 같을 수 없습니다.");
  return pw;
}

/** 전화번호: 휴대폰(01x) 10~11자리 → 010-1234-5678 형태로 통일 */
export function normalizePhone(raw: unknown): string {
  const d = String(raw ?? "").replace(/\D/g, "");
  if (!PHONE_RE.test(d)) throw invalid("phone", "전화번호 형식이 올바르지 않습니다. (예: 010-1234-5678)");
  return d.length === 11 ? `${d.slice(0, 3)}-${d.slice(3, 7)}-${d.slice(7)}` : `${d.slice(0, 3)}-${d.slice(3, 6)}-${d.slice(6)}`;
}

/** 이름: 한글/영문(공백 허용) 2~20자 */
export function validateName(raw: unknown): string {
  const name = String(raw ?? "").trim().replace(/\s+/g, " ");
  if (!name) throw invalid("name", "이름을 입력해 주세요.");
  if (!/^[가-힣A-Za-z][가-힣A-Za-z ]{1,19}$/.test(name)) {
    throw invalid("name", "이름은 한글 또는 영문 2~20자로 입력해 주세요.");
  }
  return name;
}
