// 문자(SMS) 발송 어댑터.
// 실제 발송에는 문자 대행 서비스(솔라피·NHN Cloud·알리고 등)의 계약/API 키가 필요합니다.
// - 환경변수 SMS_WEBHOOK_URL 이 있으면 { to, text } 를 JSON 으로 POST 합니다. (대행 서비스에 맞춘 중계 서버/함수를 연결)
// - 없으면 발송하지 않고 서버 로그와 발송 내역에 "LOGGED" 로만 남깁니다.
export type SmsResult = "SENT" | "LOGGED" | "FAILED";

export async function sendSms(to: string, text: string): Promise<SmsResult> {
  const url = process.env.SMS_WEBHOOK_URL;
  if (!url) {
    console.log(`[SMS 미연결·기록만] ${to}: ${text}`);
    return "LOGGED";
  }
  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ to: to.replace(/\D/g, ""), text }),
    });
    return res.ok ? "SENT" : "FAILED";
  } catch {
    return "FAILED";
  }
}
