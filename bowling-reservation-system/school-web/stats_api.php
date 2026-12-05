<?php
header('Content-Type: application/json; charset=utf-8');

// api.php와 동일한 로그인 세션 사용
if (session_status() === PHP_SESSION_NONE) {
  session_name('bowling5015');

  $basePath = str_replace('\\\\', '/', dirname($_SERVER['SCRIPT_NAME'] ?? '/'));
  $cookiePath = rtrim($basePath, '/') . '/';
  if ($cookiePath === '//') $cookiePath = '/';

  session_set_cookie_params([
    'lifetime' => 0,
    'path' => $cookiePath,
    'secure' => !empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off',
    'httponly' => true,
    'samesite' => 'Lax',
  ]);

  session_start();
}


function fail($code, $msg, $detail = null) {
  http_response_code($code);
  $o = ['error' => $msg];
  if ($detail) $o['detail'] = $detail;
  echo json_encode($o, JSON_UNESCAPED_UNICODE);
  exit;
}

if (!function_exists('oci_connect')) fail(500, '서버에 oci8 확장이 없습니다.');

function db() {
  static $c = null;

  if ($c === null) {
    $cfg = require __DIR__ . '/private/bowling/config.php';

    $c = @oci_connect(
      $cfg['username'],
      $cfg['password'],
      '//203.249.87.57:1521/orcl',
      'AL32UTF8'
    );

    if (!$c) {
      $e = oci_error();
      fail(500, 'DB 연결 실패', $e['message'] ?? null);
    }

    oci_execute(oci_parse($c, "ALTER SESSION SET TIME_ZONE = 'Asia/Seoul'"));
  }

  return $c;
}

function query_all($sql, $binds = []) {
  $st = oci_parse(db(), $sql);
  foreach ($binds as $k => $v) { oci_bind_by_name($st, $k, $binds[$k]); }
  if (!oci_execute($st)) { $e = oci_error($st); fail(500, 'SQL 오류', $e['message']); }
  $rows = [];
  while ($r = oci_fetch_assoc($st)) { $rows[] = array_change_key_case($r, CASE_LOWER); }
  oci_free_statement($st);
  return $rows;
}

// ★ 세션에서 역할을 읽는 곳. 아래 3번(세션 확인)으로 실제 구조를 보고 맞추세요.
function session_role() {
  $memberId = (int)($_SESSION['member_id'] ?? 0);

  if ($memberId <= 0) return null;

  $rows = query_all(
    "SELECT role FROM MEMBER WHERE member_id = :id",
    [':id' => $memberId]
  );

  return isset($rows[0]['role'])
    ? strtoupper((string)$rows[0]['role'])
    : null;
}

function require_admin() {
  if (session_role() !== 'ADMIN') {
    fail(403, '관리자 권한이 필요합니다.');
  }
}

$action = $_GET['action'] ?? '';

if ($action === 'dashboard-summary') {
  require_admin();
  $date = $_GET['date'] ?? date('Y-m-d');
  if (!preg_match('/^\d{4}-\d{2}-\d{2}$/', $date)) { $date = date('Y-m-d'); }

  $counts = query_all("
    SELECT (SELECT COUNT(*) FROM member)      AS members,
           (SELECT COUNT(*) FROM reservation) AS reservations,
           (SELECT COUNT(*) FROM lane)        AS lanes
    FROM dual");
  $byStatus   = query_all("SELECT status, COUNT(*) AS cnt FROM reservation GROUP BY status");
  $laneStatus = query_all("SELECT status, COUNT(*) AS cnt FROM lane GROUP BY status");
  $today = query_all("
    SELECT r.reservation_id AS id,
           NVL(m.member_name, i.phone_number) AS member_name,
           TO_CHAR(r.reservation_start_time, 'HH24:MI') AS start_time,
           TO_CHAR(r.reservation_end_time,   'HH24:MI') AS end_time,
           r.status AS status,
           LISTAGG(TO_CHAR(l.lane_number), ',') WITHIN GROUP (ORDER BY l.lane_number) AS lanes
    FROM reservation r
    JOIN member_identity i        ON i.identity_id = r.identity_id
    LEFT JOIN member m            ON m.identity_id = r.identity_id
    LEFT JOIN reservation_lane rl ON rl.reservation_id = r.reservation_id
    LEFT JOIN lane l              ON l.lane_id = rl.lane_id
    WHERE TRUNC(r.reservation_start_time) = TO_DATE(:d, 'YYYY-MM-DD')
    GROUP BY r.reservation_id, m.member_name, i.phone_number,
             r.reservation_start_time, r.reservation_end_time, r.status
    ORDER BY r.reservation_start_time", [':d' => $date]);

  echo json_encode([
    'date' => $date,
    'counts' => $counts[0] ?? ['members'=>0,'reservations'=>0,'lanes'=>0],
    'byStatus' => $byStatus, 'laneStatus' => $laneStatus, 'today' => $today,
  ], JSON_UNESCAPED_UNICODE);
  exit;
}

if ($action === 'stats-members') {
  require_admin();
  $rows = query_all("
    SELECT m.login_id AS member_id, m.member_name AS name, COUNT(r.reservation_id) AS cnt
    FROM member m
    LEFT JOIN reservation r ON r.identity_id = m.identity_id
    WHERE m.role = 'MEMBER'
    GROUP BY m.login_id, m.member_name
    ORDER BY cnt DESC, m.login_id");
  $zero = array_values(array_filter($rows, fn($x) => (int)$x['cnt'] === 0));
  $top  = array_values(array_filter($rows, fn($x) => (int)$x['cnt'] >= 3));
  echo json_encode(['all'=>$rows, 'zero'=>$zero, 'top'=>$top], JSON_UNESCAPED_UNICODE);
  exit;
}

if ($action === 'stats-daily') {
  require_admin();
  $rows = query_all("
    SELECT TO_CHAR(reservation_start_time,'YYYY-MM-DD') AS d, COUNT(*) AS cnt
    FROM reservation
    WHERE status NOT IN ('CANCELLED','NO_SHOW','REALLOCATION_FAILED')
    GROUP BY TO_CHAR(reservation_start_time,'YYYY-MM-DD')
    ORDER BY d");
  echo json_encode($rows, JSON_UNESCAPED_UNICODE);
  exit;
}

if ($action === 'stats-lanes') {
  require_admin();
  $rows = query_all("
    SELECT l.lane_number, COUNT(r.reservation_id) AS cnt
    FROM lane l
    LEFT JOIN reservation_lane rl ON rl.lane_id = l.lane_id
    LEFT JOIN reservation r ON r.reservation_id = rl.reservation_id
         AND r.status NOT IN ('CANCELLED','NO_SHOW','REALLOCATION_FAILED')
    GROUP BY l.lane_number
    ORDER BY l.lane_number");
  echo json_encode($rows, JSON_UNESCAPED_UNICODE);
  exit;
}

if ($action === 'stats-usage') {
  require_admin();
  $rows = query_all("
    SELECT ROUND(AVG(mins), 1) AS avg_min, COUNT(*) AS cnt
    FROM (
      SELECT EXTRACT(DAY FROM d) * 1440 + EXTRACT(HOUR FROM d) * 60
           + EXTRACT(MINUTE FROM d) + EXTRACT(SECOND FROM d) / 60 AS mins
      FROM (SELECT (actual_end_time - actual_start_time) AS d
            FROM usage WHERE actual_end_time IS NOT NULL)
    )");
  $r = $rows[0] ?? ['avg_min' => null, 'cnt' => 0];
  echo json_encode(['avg_min' => $r['avg_min'] === null ? null : (float)$r['avg_min'],
                    'cnt' => (int)$r['cnt']], JSON_UNESCAPED_UNICODE);
  exit;
}

fail(404, '알 수 없는 action: ' . $action);