<?php
declare(strict_types=1);
require_once __DIR__ . '/policy.php';

function field(mixed $value, int $max): string {
    $value = is_string($value) ? trim($value) : '';
    requireRule($value !== '' && preg_match('//u', $value) === 1 && preg_match_all('/./us', $value) <= $max,
        'INVALID_FIELD', '입력값의 길이를 확인하세요.');
    return $value;
}

function passwordInput(mixed $value): string {
    requireRule(is_string($value) && strlen($value) >= 1 && strlen($value) <= 72
        && !str_contains($value, "\0"), 'INVALID_PASSWORD', '비밀번호는 최대 72바이트입니다.');
    return $value;
}

final class Members {
    public function __construct(private OracleDb $db) {}

    public function profile(int $id): array {
        $row = $this->db->one("SELECT m.member_id,m.login_id,m.member_name,m.role,i.phone_number,
            TO_CHAR(m.created_at,'YYYY-MM-DD') join_date,i.is_banned
            FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id WHERE m.member_id=:id", ['id'=>$id]);
        requireRule($row !== null && (int)$row['IS_BANNED'] === 0, 'LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
        unset($row['IS_BANNED']);
        return $row;
    }

    public function login(array $input): array {
        $login = field($input['login'] ?? null, 50);
        $password = passwordInput($input['password'] ?? null);
        $row = $this->db->one("SELECT member_id,password_hash FROM MEMBER WHERE login_id=:login", ['login'=>$login]);
        $hash = $row['PASSWORD_HASH'] ?? '$2y$10$92IXUNpkjO0rOQ5byMi.Ye4oKoEa3Ro9llC/.og/at2uheWG/igi.';
        requireRule(password_verify($password, $hash) && $row !== null,
            'INVALID_LOGIN', '아이디 또는 비밀번호가 일치하지 않습니다.', 401);
        return $this->profile((int)$row['MEMBER_ID']);
    }

    public function register(array $input): void {
        $phone = preg_replace('/[ -]/', '', field($input['phone'] ?? null, 20));
        requireRule(preg_match('/^010[0-9]{8}$/D', $phone) === 1, 'INVALID_PHONE', '휴대폰 번호를 확인하세요.');
        $bind = ['login'=>field($input['login'] ?? null, 50), 'name'=>field($input['name'] ?? null, 50),
            'hash'=>password_hash(passwordInput($input['password'] ?? null), PASSWORD_BCRYPT)];
        $this->db->transaction(function () use ($phone, $bind) {
            try {
                $this->db->execute("INSERT INTO MEMBER_IDENTITY(phone_number) VALUES(:phone)", ['phone'=>$phone]);
            } catch (DbFailure $e) {
                if ($e->getCode() !== 1) throw $e;
            }
            $identity = $this->db->one("SELECT identity_id,is_banned FROM MEMBER_IDENTITY WHERE phone_number=:phone FOR UPDATE WAIT 5", ['phone'=>$phone]);
            requireRule((int)$identity['IS_BANNED'] === 0, 'FORBIDDEN', '가입할 수 없는 계정입니다.', 403);
            try {
                $this->db->execute("INSERT INTO MEMBER(identity_id,login_id,member_name,password_hash,role)
                    VALUES(:identity,:login,:name,:hash,'MEMBER')", $bind + ['identity'=>(int)$identity['IDENTITY_ID']]);
            } catch (DbFailure $e) {
                if ($e->getCode() !== 1) throw $e;
                throw new RuleFailure('DUPLICATE_MEMBER', '이미 등록된 아이디 또는 전화번호입니다.', 409);
            }
        });
    }

    public function change(int $id, array $input, bool $withdraw): void {
        $password = passwordInput($input['password'] ?? null);
        $this->db->transaction(function () use ($id, $input, $withdraw, $password) {
            $candidate = $this->db->one("SELECT identity_id FROM MEMBER WHERE member_id=:id", ['id'=>$id]);
            requireRule($candidate !== null, 'LOGIN_REQUIRED', '로그인이 필요합니다.', 401);
            $identity = (int)$candidate['IDENTITY_ID'];
            $this->db->one("SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id=:identity FOR UPDATE WAIT 5", ['identity'=>$identity]);
            $account = $this->db->one("SELECT password_hash,role FROM MEMBER WHERE member_id=:id FOR UPDATE WAIT 5", ['id'=>$id]);
            $this->profile($id);
            requireRule(password_verify($password, $account['PASSWORD_HASH']), 'INVALID_LOGIN', '현재 비밀번호를 확인하세요.', 403);
            if ($withdraw) {
                requireRule($account['ROLE'] === 'MEMBER', 'FORBIDDEN', '관리자는 탈퇴할 수 없습니다.', 403);
                $busy = $this->db->one("SELECT COUNT(*) n FROM RESERVATION WHERE identity_id=:identity
                    AND (status='IN_USE' OR (status IN ('CONFIRMED','REALLOCATION_FAILED') AND reservation_end_time>LOCALTIMESTAMP))", ['identity'=>$identity]);
                requireRule((int)$busy['N'] === 0, 'PENDING_RESERVATION', '진행 중이거나 예정된 예약이 있습니다.', 409);
                $this->db->execute("DELETE FROM MEMBER WHERE member_id=:id", ['id'=>$id]);
                return;
            }
            $bind = ['name'=>field($input['name'] ?? null, 50), 'id'=>$id];
            $set = 'member_name=:name';
            if (($input['newPassword'] ?? '') !== '') {
                $bind['hash'] = password_hash(passwordInput($input['newPassword']), PASSWORD_BCRYPT);
                $set .= ',password_hash=:hash';
            }
            $this->db->execute("UPDATE MEMBER SET $set,updated_at=LOCALTIMESTAMP WHERE member_id=:id", $bind);
        });
    }
}
