<?php
declare(strict_types=1);

require_once __DIR__ . '/private/bowling/lib/db.php';
require_once __DIR__ . '/private/bowling/lib/members.php';
require_once __DIR__ . '/private/bowling/lib/reservations.php';
require_once __DIR__ . '/private/bowling/lib/operations.php';

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

function respond(array $data, int $status = 200): void {
    http_response_code($status);
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE);
    exit;
}

function clearLogin(): void {
    $_SESSION = [];

    if (ini_get('session.use_cookies')) {
        $params = session_get_cookie_params();
        setcookie(session_name(), '', [
            'expires' => time() - 42000,
            'path' => $params['path'],
            'domain' => $params['domain'],
            'secure' => $params['secure'],
            'httponly' => $params['httponly'],
            'samesite' => 'Lax',
        ]);
    }

    session_destroy();
}

try {
    // 회원 페이지와 관리자 페이지가 같은 세션 사용
    session_name('bowling5015');

    $basePath = str_replace('\\', '/', dirname($_SERVER['SCRIPT_NAME'] ?? '/'));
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

    $db = OracleDb::fromEnvironment();
    $members = new Members($db);
    $reservations = new Reservations($db);
    $operations = new Operations($db);

    $method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
    $action = (string)($_GET['action'] ?? '');

    $body = [];
    if ($method === 'POST') {
        $raw = file_get_contents('php://input');
        $body = json_decode($raw ?: '{}', true);

        if (!is_array($body)) {
            throw new RuleFailure('INVALID_INPUT', '요청 형식이 올바르지 않습니다.');
        }

        // 모든 POST 요청은 CSRF 토큰 확인
        $token = $_SERVER['HTTP_X_CSRF_TOKEN'] ?? '';
        if (
            empty($_SESSION['csrf']) ||
            !is_string($token) ||
            !hash_equals($_SESSION['csrf'], $token)
        ) {
            throw new RuleFailure('CSRF', '요청 인증이 만료되었습니다. 페이지를 새로고침하세요.', 403);
        }
    } elseif ($method !== 'GET') {
        throw new RuleFailure('METHOD_NOT_ALLOWED', '지원하지 않는 요청 방식입니다.', 405);
    }

    // 로그인된 회원 정보 확인
    $currentProfile = static function () use ($members): ?array {
        if (empty($_SESSION['member_id'])) return null;

        try {
            return $members->profile((int)$_SESSION['member_id']);
        } catch (RuleFailure $e) {
            unset($_SESSION['member_id']);
            return null;
        }
    };

    // 관리자 권한 확인
    $requireAdmin = static function () use ($currentProfile): array {
        $profile = $currentProfile();

        if (!$profile || ($profile['ROLE'] ?? '') !== 'ADMIN') {
            throw new RuleFailure('FORBIDDEN', '관리자 권한이 필요합니다.', 403);
        }

        return $profile;
    };

    // CSRF 토큰 생성
    if (empty($_SESSION['csrf'])) {
        $_SESSION['csrf'] = bin2hex(random_bytes(32));
    }

    switch ($action) {

        // 로그인 상태 확인
        case 'session':
            if ($method !== 'GET') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            respond([
                'profile' => $currentProfile(),
                'csrf' => $_SESSION['csrf'],
            ]);

        // 로그인
        case 'login':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $members->login($body);

            session_regenerate_id(true);
            $_SESSION['member_id'] = (int)$profile['MEMBER_ID'];
            $_SESSION['csrf'] = bin2hex(random_bytes(32));

            respond([
                'profile' => $profile,
                'csrf' => $_SESSION['csrf'],
            ]);

        // 회원가입
        case 'register':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $members->register($body);
            respond(['message' => '회원가입이 완료되었습니다.']);

        // 회원 예약 목록
        case 'reservations':
            if ($method !== 'GET') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile || $profile['ROLE'] !== 'MEMBER') {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            respond(['data' => $reservations->mine((int)$profile['MEMBER_ID'])]);

        // 예약 가능 레인 조회
        case 'available':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile || $profile['ROLE'] !== 'MEMBER') {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            $data = $reservations->available(
                (int)$profile['MEMBER_ID'],
                $body['startTime'] ?? null,
                $body['endTime'] ?? null,
                $body['personCount'] ?? null,
                $body['laneCount'] ?? null
            );

            respond(['data' => $data]);

        // 예약 생성
        case 'book':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile || $profile['ROLE'] !== 'MEMBER') {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            $id = $reservations->create((int)$profile['MEMBER_ID'], $body);
            respond(['data' => ['reservationId' => $id]]);

        // 예약 취소
        case 'cancel':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile || $profile['ROLE'] !== 'MEMBER') {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            $reservations->cancel(
                (int)$profile['MEMBER_ID'],
                (int)($body['id'] ?? 0)
            );

            respond(['message' => '예약이 취소되었습니다.']);

        // 회원 정보 수정
        case 'profile':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile) {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            $members->change((int)$profile['MEMBER_ID'], $body, false);
            respond(['message' => '회원 정보가 수정되었습니다.']);

        // 회원 탈퇴
        case 'withdraw':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $currentProfile();
            if (!$profile) {
                throw new RuleFailure('LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            }

            $members->change((int)$profile['MEMBER_ID'], $body, true);
            clearLogin();

            respond(['message' => '회원 탈퇴가 완료되었습니다.']);

        // 로그아웃
        case 'logout':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            clearLogin();
            respond(['message' => '로그아웃되었습니다.']);

        // 관리자 대시보드 데이터
        case 'admin-snapshot':
            if ($method !== 'GET') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $requireAdmin();
            respond(['data' => $operations->snapshot()]);

        // 관리자 레인 변경 미리보기
        case 'admin-lane-preview':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }
            $profile = $requireAdmin();
            respond(['data' => $operations->previewLaneChange(
                (int)$profile['MEMBER_ID'],
                (int)($body['id'] ?? 0),
                $body['status'] ?? null
            )]);

        // 관리자 레인 변경 승인
        case 'admin-lane-confirm':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }
            $profile = $requireAdmin();
            respond($operations->confirmLaneChange(
                (int)$profile['MEMBER_ID'],
                (int)($body['id'] ?? 0),
                $body['status'] ?? null,
                $body['plan_hash'] ?? null
            ));

        // 관리자 레인 상태 변경
        case 'admin-lane':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $requireAdmin();

            $operations->lane(
                (int)$profile['MEMBER_ID'],
                (int)($body['id'] ?? 0),
                $body['status'] ?? null
            );

            respond(['message' => '레인 상태가 변경되었습니다.']);

        // 관리자 예약 관리
        case 'admin-reservation':
            if ($method !== 'POST') {
                throw new RuleFailure('METHOD_NOT_ALLOWED', '잘못된 요청입니다.', 405);
            }

            $profile = $requireAdmin();

            $operations->reservation(
                (int)$profile['MEMBER_ID'],
                (int)($body['id'] ?? 0),
                (string)($body['operation'] ?? ''),
                $body
            );

            respond(['message' => '예약 정보가 변경되었습니다.']);

        default:
            throw new RuleFailure('NOT_FOUND', '요청한 기능을 찾을 수 없습니다.', 404);
    }

} catch (RuleFailure $e) {
    respond([
        'code' => $e->rule,
        'message' => $e->getMessage(),
    ], $e->http);

} catch (Throwable $e) {
    error_log('[Bowling API] ' . get_class($e) . ': ' . $e->getMessage());

    respond([
        'code' => 'SERVER_ERROR',
        'message' => '서버 처리 중 오류가 발생했습니다. 잠시 후 다시 시도하세요.',
    ], 500);
}
