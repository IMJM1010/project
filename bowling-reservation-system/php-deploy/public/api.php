<?php
declare(strict_types=1);
ini_set('display_errors', '0');
header('Content-Type: application/json; charset=UTF-8');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');

function reply(array $body, int $status = 200): never {
    http_response_code($status);
    echo json_encode($body, JSON_THROW_ON_ERROR | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE);
    exit;
}

try {
    $private = getenv('BOWLING_PRIVATE_DIR') ?: '/var/lib/bowling/db2026_501_5';
    require_once $private . '/lib/members.php';
    require_once $private . '/lib/operations.php';
    $cookiePath = rtrim(dirname($_SERVER['SCRIPT_NAME']), '/') . '/';
    session_name('bowling5015');
    session_start([
        'use_strict_mode'=>1, 'use_only_cookies'=>1, 'cookie_httponly'=>true,
        'cookie_samesite'=>'Lax', 'cookie_path'=>$cookiePath,
        'cookie_secure'=>!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off',
    ]);
    $csrf = $_SESSION['csrf'] ??= bin2hex(random_bytes(32));
    $route = $_GET['action'] ?? '';
    $method = $_SERVER['REQUEST_METHOD'];
    $read = ['session','reservations','admin-snapshot'];
    $write = ['login','register','logout','profile','withdraw','available','book','cancel','admin-reservation','admin-lane'];
    requireRule(in_array($route, $read, true) || in_array($route, $write, true), 'NOT_FOUND', '기능을 찾을 수 없습니다.', 404);
    $expected = in_array($route, $read, true) ? 'GET' : 'POST';
    if ($method !== $expected) {
        header("Allow: $expected");
        throw new RuleFailure('METHOD_NOT_ALLOWED', '요청 방식을 확인하세요.', 405);
    }
    $input = [];
    if ($method === 'POST') {
        requireRule(hash_equals($csrf, $_SERVER['HTTP_X_CSRF_TOKEN'] ?? ''), 'CSRF', '화면을 새로고침하세요.', 403);
        requireRule(strtolower(trim(explode(';', $_SERVER['CONTENT_TYPE'] ?? '')[0])) === 'application/json',
            'INVALID_CONTENT_TYPE', 'JSON 요청을 사용하세요.', 415);
        $raw = file_get_contents('php://input', false, null, 0, 16385);
        requireRule(strlen($raw) <= 16384, 'REQUEST_TOO_LARGE', '요청이 너무 큽니다.', 413);
        $input = json_decode($raw, true, 16, JSON_THROW_ON_ERROR);
        requireRule(is_array($input), 'INVALID_BODY', '입력값을 확인하세요.');
    }
    $id = $_SESSION['memberId'] ?? null;
    if ($route === 'session' && $id === null) reply(['csrf'=>$csrf,'profile'=>null]);
    if ($route === 'logout') {
        $_SESSION = [];
        session_regenerate_id(true);
        reply(['ok'=>true]);
    }
    requireRule($id !== null || in_array($route, ['login','register'], true),
        'LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
    $db = OracleDb::fromEnvironment();
    $members = new Members($db);
    if ($route === 'login') {
        requireRule(($_SESSION['nextLogin'] ?? 0) <= time(), 'LOGIN_RETRY', '잠시 후 다시 시도하세요.', 429);
        $_SESSION['nextLogin'] = time() + 2;
        $profile = $members->login($input);
        session_regenerate_id(true);
        $_SESSION = ['memberId'=>(int)$profile['MEMBER_ID'],'csrf'=>bin2hex(random_bytes(32))];
        reply(['profile'=>$profile,'csrf'=>$_SESSION['csrf']]);
    }
    if ($route === 'register') {
        $members->register($input);
        reply(['ok'=>true], 201);
    }
    try {
        $profile = $members->profile($id);
    } catch (RuleFailure $e) {
        $_SESSION = [];
        if ($route === 'session') reply(['profile'=>null,'csrf'=>$_SESSION['csrf']=bin2hex(random_bytes(32))]);
        throw $e;
    }
    if ($route === 'session') reply(['profile'=>$profile,'csrf'=>$csrf]);
    $reservations = new Reservations($db);
    $operations = new Operations($db);
    if (str_starts_with($route, 'admin-')) {
        requireRule($profile['ROLE'] === 'ADMIN', 'FORBIDDEN', '관리자 권한이 필요합니다.', 403);
    }
    if (in_array($route, ['reservations','available','book','cancel'], true)) {
        requireRule($profile['ROLE'] === 'MEMBER', 'FORBIDDEN', '회원 권한이 필요합니다.', 403);
    }
    if ($method === 'GET') session_write_close();
    if ($route === 'reservations') reply(['data'=>$reservations->mine($id)]);
    if ($route === 'admin-snapshot') reply(['data'=>$operations->snapshot()]);
    if ($route === 'available') {
        reply(['data'=>$reservations->available($id, $input['startTime'] ?? null,
            $input['endTime'] ?? null, $input['personCount'] ?? null)]);
    }
    if ($route === 'book') reply(['id'=>$reservations->create($id, $input)], 201);
    $target = $input['id'] ?? null;
    if (in_array($route, ['cancel','admin-lane','admin-reservation'], true)) {
        requireRule(is_int($target) && $target > 0 && $target <= 9999999999, 'INVALID_ID', '번호를 확인하세요.');
    }
    match ($route) {
        'profile'=>$members->change($id, $input, false),
        'withdraw'=>$members->change($id, $input, true),
        'cancel'=>$reservations->cancel($id, $target),
        'admin-lane'=>$operations->lane($id, $target, $input['status'] ?? null),
        'admin-reservation'=>$operations->reservation($id, $target, field($input['operation'] ?? null, 30), $input),
        default=>throw new RuleFailure('NOT_FOUND', '기능을 찾을 수 없습니다.', 404),
    };
    if ($route === 'withdraw') {
        $_SESSION = [];
        session_regenerate_id(true);
    }
    reply(['ok'=>true]);
} catch (JsonException $e) {
    reply(['message'=>'유효한 JSON을 보내세요.'], 400);
} catch (RuleFailure $e) {
    reply(['code'=>$e->rule,'message'=>$e->getMessage()], $e->http);
} catch (Throwable $e) {
    error_log('Bowling API failure: ' . get_class($e) . ' / ' . $e->getCode());
    if (in_array($e->getCode(), [54,60,30006], true)) {
        reply(['message'=>'다른 요청이 처리 중입니다. 다시 시도하세요.'], 409);
    }
    reply(['message'=>'서버에서 요청을 처리하지 못했습니다.'], 503);
}
