// 공통 메뉴 (메뉴를 바꾸려면 여기 한 곳만 수정)
const MENU = [
  { href: 'dashboard.html',  label: '대시보드' },
  { href: 'statistics.html', label: '통계' },
  // ★ 팀원 화면 링크를 여기에 추가
];

function renderLayout(title) {
  const here = location.pathname.split('/').pop() || 'dashboard.html';
  const nav = MENU.map(m =>
    `<a href="${m.href}" class="${m.href === here ? 'active' : ''}">${m.label}</a>`).join('');
  document.body.insertAdjacentHTML('afterbegin',
    `<aside class="sidebar"><h1>🎳 볼링장 관리</h1>${nav}</aside>`);
  const main = document.querySelector('.main');
  if (main) main.insertAdjacentHTML('afterbegin', `<h1 class="page-title">${title}</h1>`);
}

// 서버 호출: 실패하면 예외를 던져서 화면에서 오류 표시
async function api(action, params = {}) {
  const qs = new URLSearchParams({ action, ...params });
  const res = await fetch('stats_api.php?' + qs, { credentials: 'same-origin' });
  let data = null;
  try { data = await res.json(); } catch (e) {}
  if (!res.ok) throw new Error((data && data.error) || ('요청 실패 (' + res.status + ')'));
  return data;
}

// XSS 방지: 서버에서 온 문자열은 항상 이걸로 감싸서 출력
function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, c =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

// 로딩 / 빈 데이터 / 오류 표시를 하나로 통일
const showLoading = el => el.innerHTML = '<div class="state">불러오는 중…</div>';
const showEmpty   = (el, msg = '데이터가 없습니다') => el.innerHTML = `<div class="state">${esc(msg)}</div>`;
const showError   = (el, e) => el.innerHTML = `<div class="state error">${esc(e.message || e)}</div>`;

// 상태값 → 뱃지
const STATUS_LABEL = {
  // 예약 (RESERVATION.STATUS)
  CONFIRMED: '예약확정', IN_USE: '이용중', COMPLETED: '이용완료',
  CANCELLED: '취소', NO_SHOW: '노쇼', REALLOCATION_FAILED: '재배정 실패',
  // 레인 (LANE.STATUS): IN_USE는 위와 같이 '이용중'
  AVAILABLE: '사용 가능', MAINTENANCE: '점검중',
  // 레인별 이용 (RESERVATION_LANE.USAGE_STATUS): WAITING, UNUSED
  WAITING: '대기', UNUSED: '미사용',
};

function badge(status) {
  const s = String(status || '');
  return `<span class="badge ${esc(s.toLowerCase())}">${esc(STATUS_LABEL[s] || s)}</span>`;
}