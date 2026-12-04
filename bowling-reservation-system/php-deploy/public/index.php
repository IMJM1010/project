<?php
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');
?>
<!doctype html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>볼링장 예약 시스템</title>
<link rel="stylesheet" href="./style.css">
</head>
<body>
<header><strong>볼링장 예약 시스템</strong><nav><a href="./" hidden id="home">회원 홈</a>
<a href="./admin/" hidden id="admin">관리자 대시보드</a></nav></header>
<main>
<p id="status" class="notice" role="status" hidden></p>
<section id="guest" hidden>
<h1>회원 로그인</h1>
<form class="panel" id="login">
<label>아이디 <input name="login" maxlength="50" autocomplete="username" required></label>
<label>비밀번호 <input name="password" type="password" autocomplete="current-password" required></label>
<button>로그인</button>
</form>
<h2>회원가입</h2>
<form class="panel" id="register">
<label>이름 <input name="name" maxlength="50" autocomplete="name" required></label>
<label>전화번호 <input name="phone" type="tel" maxlength="20" autocomplete="tel" required></label>
<label>아이디 <input name="login" maxlength="50" autocomplete="username" required></label>
<label>비밀번호 <input name="password" type="password" autocomplete="new-password" required></label>
<button>가입</button>
</form>
</section>
<section id="account" hidden>
<div class="row"><h1 id="member"></h1><button id="logout" class="secondary">로그아웃</button></div>
<h2>회원 정보 수정</h2>
<form class="panel" id="profile">
<label>이름 <input name="name" maxlength="50" required></label>
<label>현재 비밀번호 <input name="password" type="password" autocomplete="current-password" required></label>
<label>새 비밀번호 <input name="newPassword" type="password" autocomplete="new-password"></label>
<button>저장</button>
</form>
</section>
<section id="booking" hidden>
<h2>예약하기</h2>
<form class="panel" id="availability">
<label>시작 <input name="startTime" type="datetime-local" step="1800" required></label>
<label>종료 <input name="endTime" type="datetime-local" step="1800" required></label>
<label>인원 <input name="personCount" type="number" min="1" max="40" value="1" required></label>
<button>가능한 레인 조회</button>
</form>
<form class="panel" id="book" hidden>
<fieldset><legend>예약 레인 선택</legend><div id="lanes"></div></fieldset>
<button>예약 확정</button>
</form>
<h2>내 예약</h2>
<div id="reservations" class="grid"></div>
<details><summary>회원 탈퇴</summary>
<form class="panel" id="withdraw">
<label>현재 비밀번호 <input name="password" type="password" autocomplete="current-password" required></label>
<button>탈퇴</button>
</form>
</details>
</section>
</main>
<script src="./member.js" defer></script>
</body>
</html>
