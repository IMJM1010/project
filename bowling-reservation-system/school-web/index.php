<?php
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');
?>
<!doctype html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>STRIKE BOWLING</title>
<link rel="stylesheet" href="./style.css">
<link rel="stylesheet" href="./css/auth.css">
</head>
<body>
<header class="site-header">
  <a class="brand" href="./"><span class="brand-mark">S</span><span>STRIKE BOWLING</span></a>
  <nav id="memberNav" hidden>
    <button type="button" class="nav-link active" data-page="bookingPage">예약하기</button>
    <button type="button" class="nav-link" data-page="historyPage">내 예약</button>
    <span class="nav-member" id="navMember"></span>
    <button type="button" id="logout" class="nav-logout">로그아웃</button>
  </nav>
  <a href="./admin/" id="admin" class="admin-link" hidden>관리자 대시보드</a>
</header>

<main class="page-wrap">
  <p id="status" class="notice" role="status" hidden></p>

  <section id="guest" class="auth-wrap" hidden>
    <div class="auth-brand">
      <div class="auth-logo">S</div>
      <p class="eyebrow">WELCOME TO</p>
      <h1>STRIKE BOWLING</h1>
      <p>즐거운 게임의 시작, 간편하게 레인을 예약하세요.</p>
    </div>
    <div class="auth-card" id="loginCard">
      <h2>로그인</h2>
      <p class="muted">계정에 로그인하고 예약을 시작하세요.</p>
      <form id="login">
        <label>아이디<input name="login" maxlength="50" autocomplete="username" placeholder="아이디를 입력하세요" required></label>
        <label>비밀번호<input name="password" type="password" autocomplete="current-password" placeholder="비밀번호를 입력하세요" required></label>
        <button class="btn-primary">로그인</button>
      </form>
      <p class="auth-switch">아직 회원이 아니신가요? <a href="#" data-show="register">회원가입</a></p>
    </div>
    <div class="auth-card" id="registerCard" hidden>
      <h2>회원가입</h2>
      <p class="muted">스트라이크 볼링의 회원이 되어보세요.</p>
      <form id="register">
        <label>이름<input name="name" maxlength="50" autocomplete="name" placeholder="이름" required></label>
        <label>전화번호<input name="phone" type="tel" maxlength="20" autocomplete="tel" placeholder="010-0000-0000" required></label>
        <label>아이디<input name="login" maxlength="50" autocomplete="username" placeholder="아이디" required></label>
        <label>비밀번호<input name="password" type="password" autocomplete="new-password" placeholder="비밀번호" required></label>
        <button class="btn-primary">가입하기</button>
      </form>
      <p class="auth-switch">이미 계정이 있으신가요? <a href="#" data-show="login">로그인</a></p>
    </div>
  </section>

  <section id="memberArea" hidden>
    <section id="bookingPage">
      <div class="page-heading">
        <div><h1 class="page-title">볼링 예약</h1></div>
      </div>

      <div class="stepper" aria-label="예약 진행 단계">
        <div class="step active" data-step-indicator="1"><span>1</span><b>인원</b></div>
        <div class="step" data-step-indicator="2"><span>2</span><b>날짜</b></div>
        <div class="step" data-step-indicator="3"><span>3</span><b>시간</b></div>
        <div class="step" data-step-indicator="4"><span>4</span><b>라인</b></div>
      </div>

      <div class="booking-layout">
        <div class="booking-main">
          <section class="booking-panel" id="bookingStep1">
            <div class="panel-heading"><div><h2>몇 명이 함께하시나요?</h2><p>최소 1명 ~ 최대 40명까지 예약할 수 있어요.</p></div></div>
            <div class="counter-wrap">
              <button type="button" class="counter-btn" id="peopleMinus" aria-label="인원 줄이기">−</button>
              <div class="counter-value"><strong id="peopleValue">2</strong><span>명</span></div>
              <button type="button" class="counter-btn" id="peoplePlus" aria-label="인원 늘리기">＋</button>
            </div>
            <div class="field-block">
              <label for="laneCount">사용할 레인 수</label>
              <select id="laneCount"></select>
              <p class="field-help">인원에 따라 필요한 최소 레인 수가 자동으로 계산됩니다.</p>
            </div>
            <div class="summary-strip"><span>선택 인원 <b id="summaryPeople">2명</b></span><span>선택 레인 <b id="summaryLanes">1개</b></span></div>
            <div class="step-actions"><button type="button" class="btn-primary" id="toStep2">다음 &gt;</button></div>
          </section>

          <section class="booking-panel" id="bookingStep2" hidden>
            <div class="panel-heading"><div><h2>날짜를 선택해 주세요</h2><p>오늘부터 7일 뒤까지 예약할 수 있어요.</p></div></div>
            <input type="hidden" id="bookingDate">
            <div id="calendarBox" class="calendar-box"></div>
            <div class="step-actions"><button type="button" class="btn-secondary" data-back="1">&lt; 이전</button><button type="button" class="btn-primary" id="toStep3">다음 &gt;</button></div>
          </section>

          <section class="booking-panel" id="bookingStep3" hidden>
            <div class="panel-heading"><span class="step-number">03</span><div><h2>이용 시간을 선택해 주세요</h2><p>영업시간은 13:00~24:00이며 30분 단위로 선택할 수 있습니다.</p></div></div>
            <p class="time-context" id="timeContext">예약 인원과 레인 수에 따라 이용 가능 시간이 달라집니다.</p>
            <p class="time-guide">시작 시간부터 이용할 블록을 차례대로 눌러 연속 구간을 선택하세요. (블록 1개 = 30분)</p>
            <select id="startTime" hidden aria-hidden="true"></select>
            <div class="time-grid" id="timeGrid"></div>
            <div class="time-summary" id="timeSummary">시작 시간을 선택해 주세요.</div>
            <div class="step-actions"><button type="button" class="btn-secondary" data-back="2">이전</button><button type="button" class="btn-primary" id="toStep4">다음 &gt;</button></div>
          </section>

          <section class="booking-panel" id="bookingStep4" hidden>
            <div class="panel-heading"><span class="step-number">04</span><div><h2>이용할 레인을 선택해 주세요</h2><p>선택한 레인 수만큼 눌러주세요. 예약 불가 레인은 선택할 수 없습니다.</p></div></div>
            <div class="lane-legend"><span><i class="legend-dot available"></i> 선택 가능</span><span><i class="legend-dot chosen"></i> 선택 완료</span><span><i class="legend-dot unavailable"></i> 예약 불가</span></div>
            <div class="lane-map">
              <div class="lane-entrance">— 입구 —</div>
              <div class="lane-map-label">BOWLING LANES</div>
              <div id="laneGrid" class="lane-grid"></div>
              <div class="lane-pins">— 핀 —</div>
            </div>
            <p id="laneSelectionHelp" class="lane-selection-help"></p>
            <div class="step-actions"><button type="button" class="btn-secondary" data-back="3">이전</button><button type="button" class="btn-primary" id="confirmBooking" disabled>예약 확정하기</button></div>
          </section>
        </div>

        <aside class="booking-summary">
          <h2>예약 요약</h2>
          <div class="summary-item"><span>인원</span><strong id="sidePeople">2명</strong></div>
          <div class="summary-item"><span>사용 라인 수</span><strong id="sideLanes">1개 (최소 1개 필요)</strong></div>
          <div class="summary-item"><span>날짜</span><strong id="sideDate" class="is-pending">미선택</strong></div>
          <div class="summary-item"><span>시간대</span><strong id="sideTime" class="is-pending">미선택</strong></div>
          <div class="summary-item"><span>선택 라인</span><strong id="sideLaneNumbers" class="is-pending">미선택</strong></div>
          <button type="button" class="summary-submit" id="sideBookBtn" disabled>예약하기</button>
          <p class="field-help">모든 단계를 완료하면 예약할 수 있어요.</p>
        </aside>
      </div>
    </section>

    <section id="historyPage" hidden>
      <div class="page-heading"><div><p class="eyebrow">MY PAGE</p><h1>내 예약</h1><p class="muted">회원 정보와 예약 내역을 확인할 수 있습니다.</p></div></div>
      <div class="profile-grid">
        <section class="profile-panel">
          <div class="profile-top"><div class="profile-avatar" id="profileInitial">S</div><div><p class="eyebrow">MEMBER INFORMATION</p><h2 id="profileName">회원</h2></div></div>
          <div class="profile-row"><span>아이디</span><strong id="profileLogin">-</strong></div>
          <div class="profile-row"><span>비밀번호</span><strong>••••••••</strong></div>
          <div class="profile-row"><span>전화번호</span><strong id="profilePhone">-</strong></div>
          <div class="profile-row"><span>가입일</span><strong id="profileJoinDate">-</strong></div>
          <div class="profile-row"><span>노쇼 횟수</span><strong id="profileNoShow">0회</strong></div>
          <details class="profile-edit"><summary>회원 정보 수정</summary>
            <form id="profile">
              <label>이름<input name="name" maxlength="50" required></label>
              <label>현재 비밀번호<input name="password" type="password" autocomplete="current-password" required></label>
              <label>새 비밀번호 <small>(변경할 경우에만 입력)</small><input name="newPassword" type="password" autocomplete="new-password"></label>
              <button class="btn-primary">정보 저장</button>
            </form>
          </details>
          <details class="withdraw-box"><summary>회원 탈퇴</summary><form id="withdraw"><label>현재 비밀번호<input name="password" type="password" required></label><button class="btn-danger">탈퇴하기</button></form></details>
        </section>
        <section class="reservation-panel">
          <div class="section-title"><div><p class="eyebrow">UPCOMING</p><h2>진행 예정 예약</h2></div></div>
          <div id="upcomingReservations" class="reservation-list"></div>
          <div class="section-title past-title"><div><p class="eyebrow">HISTORY</p><h2>지난 예약</h2></div></div>
          <div id="pastReservations" class="reservation-list"></div>
        </section>
      </div>
    </section>
  </section>
</main>

<div id="bookingModal" class="modal-backdrop" hidden>
  <div class="modal-card" role="dialog" aria-modal="true" aria-labelledby="modalTitle">
    <div class="modal-check">✓</div><p class="eyebrow">BOOKING COMPLETE</p><h2 id="modalTitle">예약이 완료되었습니다!</h2>
    <p class="muted">예약 정보가 정상적으로 등록되었습니다.</p>
    <div id="completedDetails" class="completed-details"></div>
    <button type="button" class="btn-primary" id="modalClose">확인</button>
  </div>
</div>

<script>
(function () {
  const cards = {login: document.getElementById('loginCard'), register: document.getElementById('registerCard')};
  function show(which) { for (const key in cards) cards[key].hidden = key !== which; }
  document.querySelectorAll('[data-show]').forEach((link) => link.addEventListener('click', (event) => {
    event.preventDefault(); show(link.dataset.show);
  }));
  const status = document.getElementById('status');
  new MutationObserver(() => {
    if (status.textContent.includes('가입했습니다')) show('login');
  }).observe(status, {childList: true, characterData: true, subtree: true});
})();
</script>
<script src="./member.js?v=20261204-7" defer></script>
</body>
</html>
