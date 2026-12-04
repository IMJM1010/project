<?php
declare(strict_types=1);
require_once __DIR__ . '/reservations.php';

final class Operations {
    public function __construct(private OracleDb $db) {}

    public function snapshot(): array {
        $queries = [
            'members'=>"SELECT m.identity_id member_id,m.member_name name,i.phone_number phone,TO_CHAR(m.created_at,'YYYY-MM-DD') join_date
                FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id",
            'reservations'=>"SELECT reservation_id,identity_id member_id,TO_CHAR(reservation_start_time,'YYYY-MM-DD') reservation_date,
                TO_CHAR(reservation_start_time,'HH24:MI') start_time,
                CASE WHEN TRUNC(reservation_end_time)>TRUNC(reservation_start_time) THEN '24:00'
                    ELSE TO_CHAR(reservation_end_time,'HH24:MI') END end_time,
                NVL(actual_person_count,person_count) person_count,status reservation_status FROM RESERVATION",
            'reservationLanes'=>"SELECT reservation_id,lane_id FROM RESERVATION_LANE",
            'lanes'=>"SELECT lane_id,lane_number,status lane_status FROM LANE ORDER BY lane_number",
            'usages'=>"SELECT u.usage_id,rl.reservation_id,rl.lane_id,TO_CHAR(u.actual_start_time,'HH24:MI') actual_start_time,
                TO_CHAR(u.actual_end_time,'HH24:MI') actual_end_time,
                CASE rl.usage_status WHEN 'COMPLETED' THEN 'FINISHED' WHEN 'UNUSED' THEN 'VOID' ELSE rl.usage_status END usage_status
                FROM RESERVATION_LANE rl LEFT JOIN USAGE u ON rl.reservation_lane_id=u.reservation_lane_id",
        ];
        // All dashboard queries see the same Oracle snapshot.
        return $this->db->transaction(function () use ($queries) {
            $this->db->execute('SET TRANSACTION READ ONLY');
            $data = [];
            $numbers = ['member_id','reservation_id','person_count','lane_id','lane_number','usage_id'];
            foreach ($queries as $key=>$query) {
                $data[$key] = array_map(static function (array $row) use ($numbers): array {
                    $row = array_change_key_case($row);
                    foreach ($numbers as $field) {
                        if (isset($row[$field])) $row[$field] = (int)$row[$field];
                    }
                    return $row;
                }, $this->db->rows($query));
            }
            return $data + ['fetchedAt'=>kstNow()->format(DATE_ATOM)];
        });
    }

    public function lane(int $actor, int $id, mixed $status): void {
        requireRule(in_array($status, ['AVAILABLE','MAINTENANCE'], true), 'INVALID_STATE', '레인 상태를 확인하세요.');
        $this->db->transaction(function () use ($actor, $id, $status) {
            $this->lockLanes($actor);
            $lane = $this->db->one("SELECT status FROM LANE WHERE lane_id=:id", ['id'=>$id]);
            requireRule($lane !== null, 'NOT_FOUND', '레인이 없습니다.', 404);
            if ($lane['STATUS'] === $status) return;
            requireRule($lane['STATUS'] !== 'IN_USE' && !$this->activeUsage($id),
                'INVALID_STATE', '이용 중인 레인은 먼저 종료하세요.', 409);
            if ($status === 'MAINTENANCE') {
                $affected = $this->db->rows("SELECT rl.reservation_lane_id,rl.reservation_id,
                    TO_CHAR(rl.assigned_start_time,'YYYY-MM-DD HH24:MI:SS') start_at,
                    TO_CHAR(r.reservation_end_time,'YYYY-MM-DD HH24:MI:SS') end_at,r.status
                    FROM RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
                    WHERE rl.lane_id=:id AND rl.usage_status='WAITING' AND r.status IN ('CONFIRMED','IN_USE')
                    AND r.reservation_end_time>LOCALTIMESTAMP ORDER BY rl.assigned_start_time,rl.reservation_id", ['id'=>$id]);
                foreach ($affected as $row) {
                    requireRule($row['STATUS'] === 'CONFIRMED' && $row['START_AT'] > sqlTime(kstNow()),
                        'INVALID_STATE', '시작 시간이 지난 예약의 레인을 먼저 처리하세요.', 409);
                    $this->replaceLane($id, $row);
                }
            }
            $this->db->execute("UPDATE LANE SET status=:status,updated_at=LOCALTIMESTAMP WHERE lane_id=:id",
                ['status'=>$status,'id'=>$id]);
        });
    }

    private function replaceLane(int $oldLane, array $row): void {
        $id = (int)$row['RESERVATION_ID'];
        $lanes = $this->db->rows("SELECT lane_id FROM LANE l WHERE l.lane_id<>:old_lane AND l.status<>'MAINTENANCE'
            AND NOT EXISTS (SELECT 1 FROM RESERVATION_LANE rl WHERE rl.reservation_id=:id AND rl.lane_id=l.lane_id)
            ORDER BY l.lane_id", ['old_lane'=>$oldLane,'id'=>$id]);
        foreach ($lanes as $lane) {
            $newLane = (int)$lane['LANE_ID'];
            if (!$this->conflict($id, $newLane, $row['START_AT'], $row['END_AT'], true)) {
                $this->db->execute("UPDATE RESERVATION_LANE SET lane_id=:lane WHERE reservation_lane_id=:assignment",
                    ['lane'=>$newLane,'assignment'=>(int)$row['RESERVATION_LANE_ID']]);
                return;
            }
        }
        throw new RuleFailure('REPLACEMENT_UNAVAILABLE', '대체 레인이 부족합니다.', 409);
    }

    private function lockLanes(int $actor): void {
        $reservations = new Reservations($this->db);
        $reservations->lockLanes();
        $reservations->account($actor, 'ADMIN');
    }

    public function reservation(int $actor, int $id, string $action, array $input): void {
        $this->db->transaction(function () use ($actor, $id, $action, $input) {
            $this->lockLanes($actor);
            $bind = ['id'=>$id];
            $booking = $this->db->one("SELECT identity_id FROM RESERVATION WHERE reservation_id=:id", $bind);
            requireRule($booking !== null, 'NOT_FOUND', '예약이 없습니다.', 404);
            $identity = ['id'=>(int)$booking['IDENTITY_ID']];
            $this->db->one("SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id=:id FOR UPDATE WAIT 5", $identity);
            $r = $this->db->one("SELECT identity_id,status,person_count,
                TO_CHAR(reservation_start_time,'YYYY-MM-DD HH24:MI:SS') start_at,
                TO_CHAR(reservation_end_time,'YYYY-MM-DD HH24:MI:SS') end_at
                FROM RESERVATION WHERE reservation_id=:id FOR UPDATE WAIT 5", $bind);
            requireRule($r !== null, 'NOT_FOUND', '예약이 없습니다.', 404);
            $lanes = $this->db->rows("SELECT rl.reservation_lane_id,rl.lane_id,rl.usage_status,l.status lane_status,
                TO_CHAR(rl.assigned_start_time,'YYYY-MM-DD HH24:MI:SS') assigned_at
                FROM RESERVATION_LANE rl JOIN LANE l ON l.lane_id=rl.lane_id WHERE rl.reservation_id=:id ORDER BY rl.lane_id", $bind);
            $now = kstNow();
            match ($action) {
                'check-in'=>$this->checkIn($r, $lanes, $id, $input['actualPeople'] ?? (int)$r['PERSON_COUNT'], $now),
                'finish'=>$this->finish($r, $lanes, $id, $now),
                'correct-end'=>$this->finish($r, $lanes, $id, $now, parseBowlingLocalTime($input['endTime'] ?? null)),
                'correct-noshow'=>$this->correctNoShow($r, $id, $actor, $input['reason'] ?? null),
                'extend'=>$this->extend($r, $lanes, $id, $input['minutes'] ?? null, $now),
                'cancel'=>$this->cancel($r, $id),
                'no-show'=>$this->noShow($r, $id, $now),
                default=>throw new RuleFailure('NOT_FOUND', '기능을 찾을 수 없습니다.', 404),
            };
        });
    }

    private function activeUsage(int $lane): bool {
        return $this->db->one("SELECT u.usage_id FROM USAGE u JOIN RESERVATION_LANE rl
            ON rl.reservation_lane_id=u.reservation_lane_id WHERE rl.lane_id=:lane AND u.actual_end_time IS NULL
            FETCH FIRST 1 ROW ONLY", ['lane'=>$lane]) !== null;
    }

    private function conflict(int $id, int $owner, string $s, string $e, bool $lane): bool {
        $join = $lane ? ' JOIN RESERVATION_LANE rl ON rl.reservation_id=r.reservation_id' : '';
        $ownerColumn = $lane ? 'rl.lane_id' : 'r.identity_id';
        $startColumn = $lane ? 'rl.assigned_start_time' : 'r.reservation_start_time';
        $statuses = $lane ? "('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')" : "('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')";
        return $this->db->one("SELECT r.reservation_id FROM RESERVATION r$join
            WHERE r.reservation_id<>:id AND $ownerColumn=:owner AND r.status IN $statuses
            AND $startColumn<TO_TIMESTAMP(:e,'YYYY-MM-DD HH24:MI:SS')
            AND r.reservation_end_time>TO_TIMESTAMP(:s,'YYYY-MM-DD HH24:MI:SS') FETCH FIRST 1 ROW ONLY",
            ['id'=>$id,'owner'=>$owner,'s'=>$s,'e'=>$e]) !== null;
    }

    private function requireMember(array $r): void {
        $row = $this->db->one("SELECT m.member_id FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id
            WHERE i.identity_id=:id AND i.is_banned=0 AND m.role='MEMBER'", ['id'=>(int)$r['IDENTITY_ID']]);
        requireRule($row !== null, 'INVALID_STATE', '현재 이용 가능한 회원이 없습니다.', 409);
    }

    private function checkIn(array $r, array $lanes, int $id, mixed $people, DateTimeImmutable $now): void {
        $this->requireMember($r);
        $start = new DateTimeImmutable($r['START_AT'], $now->getTimezone());
        requireRule($r['STATUS'] === 'CONFIRMED' && $now >= $start && $now < $start->modify('+15 minutes')
            && sqlTime($now) < $r['END_AT'], 'INVALID_STATE', '예약 시작 후 15분 이내에 체크인하세요.', 409);
        requireRule(is_int($people) && $people >= 1 && $people <= min(40, count($lanes)*4),
            'INVALID_PERSON_COUNT', '실제 인원과 레인 정원을 확인하세요.');
        foreach ($lanes as $lane) {
            $laneId = (int)$lane['LANE_ID'];
            requireRule($lane['USAGE_STATUS'] === 'WAITING' && $lane['LANE_STATUS'] === 'AVAILABLE'
                && $lane['ASSIGNED_AT'] <= sqlTime($now) && !$this->activeUsage($laneId)
                && !$this->conflict($id, $laneId, sqlTime($now), $r['END_AT'], true),
                'LANE_UNAVAILABLE', '배정 레인을 시작할 수 없습니다.', 409);
            $assignment = ['id'=>(int)$lane['RESERVATION_LANE_ID']];
            $this->db->execute("INSERT INTO USAGE(reservation_lane_id,actual_start_time) VALUES(:id,LOCALTIMESTAMP)", $assignment);
            $this->db->execute("UPDATE RESERVATION_LANE SET usage_status='IN_USE' WHERE reservation_lane_id=:id", $assignment);
            $this->db->execute("UPDATE LANE SET status='IN_USE',updated_at=LOCALTIMESTAMP WHERE lane_id=:id", ['id'=>$laneId]);
        }
        $this->db->execute("UPDATE RESERVATION SET status='IN_USE',actual_person_count=:people,updated_at=LOCALTIMESTAMP
            WHERE reservation_id=:id", ['id'=>$id,'people'=>$people]);
    }

    private function finish(array $r, array $lanes, int $id, DateTimeImmutable $now, ?DateTimeImmutable $correctedEnd = null): void {
        requireRule($r['STATUS'] === 'IN_USE', 'INVALID_STATE', '이용 중인 예약만 종료할 수 있습니다.', 409);
        $closed = $this->db->one("SELECT COUNT(*) n FROM USAGE u JOIN RESERVATION_LANE rl
            ON rl.reservation_lane_id=u.reservation_lane_id WHERE rl.reservation_id=:id AND u.actual_end_time IS NULL
            AND u.actual_start_time<TO_TIMESTAMP(:opened,'YYYY-MM-DD HH24:MI:SS')",
            ['id'=>$id,'opened'=>sqlTime(($now->format('H') < '13' ? $now->modify('-1 day') : $now)->setTime(13,0))]);
        requireRule($correctedEnd === null ? (int)$closed['N'] === 0 : (int)$closed['N'] > 0 && $correctedEnd <= $now,
            'INVALID_STATE', '일반 종료 또는 실제 종료 시각을 확인하세요.', 409);
        $ended = sqlTime($correctedEnd ?? $now);
        foreach ($lanes as $lane) {
            if ($lane['USAGE_STATUS'] !== 'IN_USE') continue;
            $assignment = ['id'=>(int)$lane['RESERVATION_LANE_ID']];
            $count = $this->db->execute("UPDATE USAGE SET actual_end_time=TO_TIMESTAMP(:ended,'YYYY-MM-DD HH24:MI:SS')
                WHERE reservation_lane_id=:id AND actual_end_time IS NULL AND actual_start_time<=TO_TIMESTAMP(:ended,'YYYY-MM-DD HH24:MI:SS')",
                $assignment + ['ended'=>$ended]);
            requireRule($count === 1 && $lane['LANE_STATUS'] === 'IN_USE',
                'INVALID_STATE', '레인과 실제 이용 상태를 확인하세요.', 409);
            $this->db->execute("UPDATE RESERVATION_LANE SET usage_status='COMPLETED' WHERE reservation_lane_id=:id", $assignment);
            $this->db->execute("UPDATE LANE SET status='AVAILABLE',updated_at=LOCALTIMESTAMP WHERE lane_id=:id", ['id'=>(int)$lane['LANE_ID']]);
        }
        $this->closeWaiting($id);
        $this->db->execute("UPDATE RESERVATION SET status='COMPLETED',updated_at=LOCALTIMESTAMP WHERE reservation_id=:id", ['id'=>$id]);
    }

    private function extend(array $r, array $lanes, int $id, mixed $minutes, DateTimeImmutable $now): void {
        $this->requireMember($r);
        requireRule(is_int($minutes) && $minutes > 0 && $minutes <= 660
            && $r['STATUS'] === 'IN_USE' && sqlTime($now) < $r['END_AT'],
            'INVALID_STATE', '종료 전인 이용 중 예약만 연장할 수 있습니다.', 409);
        $end = (new DateTimeImmutable($r['END_AT'], $now->getTimezone()))->modify("+$minutes minutes");
        $start = new DateTimeImmutable($r['START_AT'], $now->getTimezone());
        requireRule($start >= $start->setTime(13,0) && $end <= $start->setTime(0,0)->modify('+1 day')
            && !$this->conflict($id, (int)$r['IDENTITY_ID'], $r['START_AT'], sqlTime($end), false),
            'RESERVATION_CONFLICT', '영업시간 또는 회원 예약과 충돌합니다.', 409);
        foreach ($lanes as $lane) {
            if (!in_array($lane['USAGE_STATUS'], ['WAITING','IN_USE'], true)) continue;
            requireRule($lane['LANE_STATUS'] !== 'MAINTENANCE'
                && !$this->conflict($id, (int)$lane['LANE_ID'], $lane['ASSIGNED_AT'], sqlTime($end), true),
                'RESERVATION_CONFLICT', '다른 예약 또는 점검으로 연장할 수 없습니다.', 409);
        }
        $this->db->execute("UPDATE RESERVATION SET reservation_end_time=TO_TIMESTAMP(:e,'YYYY-MM-DD HH24:MI:SS'),
            updated_at=LOCALTIMESTAMP WHERE reservation_id=:id", ['id'=>$id,'e'=>sqlTime($end)]);
    }

    private function closeWaiting(int $id): void {
        $this->db->execute("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=:id AND usage_status='WAITING'", ['id'=>$id]);
    }

    private function requireUnused(int $id): void {
        requireRule($this->db->one("SELECT u.usage_id FROM USAGE u JOIN RESERVATION_LANE rl
            ON rl.reservation_lane_id=u.reservation_lane_id WHERE rl.reservation_id=:id FETCH FIRST 1 ROW ONLY", ['id'=>$id]) === null,
            'INVALID_STATE', '이용 기록이 있습니다.', 409);
    }

    private function cancel(array $r, int $id): void {
        if ($r['STATUS'] === 'CANCELLED') return;
        requireRule(in_array($r['STATUS'], ['CONFIRMED','REALLOCATION_FAILED'], true),
            'INVALID_STATE', '현재 상태에서 취소할 수 없습니다.', 409);
        $this->requireUnused($id);
        $this->closeWaiting($id);
        $this->db->execute("UPDATE RESERVATION SET status='CANCELLED',cancel_reason='ADMIN_OTHER',
            cancelled_at=LOCALTIMESTAMP,updated_at=LOCALTIMESTAMP WHERE reservation_id=:id", ['id'=>$id]);
    }

    private function noShowCount(array $bind): int {
        $row = $this->db->one("SELECT COUNT(*) n FROM RESERVATION WHERE identity_id=:identity AND status='NO_SHOW'
            AND reservation_start_time+INTERVAL '15' MINUTE > TO_TIMESTAMP(:event,'YYYY-MM-DD HH24:MI:SS')-INTERVAL '30' DAY
            AND reservation_start_time+INTERVAL '15' MINUTE <= TO_TIMESTAMP(:event,'YYYY-MM-DD HH24:MI:SS')", $bind);
        return (int)$row['N'];
    }

    private function correctNoShow(array $r, int $id, int $actor, mixed $reason): void {
        requireRule($r['STATUS'] === 'NO_SHOW', 'INVALID_STATE', '노쇼 예약만 정정할 수 있습니다.', 409);
        $this->db->execute("UPDATE RESERVATION SET status='CANCELLED',cancel_reason='NO_SHOW_CORRECTED',
            cancelled_at=LOCALTIMESTAMP,no_show_corrected_at=LOCALTIMESTAMP,no_show_corrected_by=:actor,
            no_show_correction_reason=:reason,updated_at=LOCALTIMESTAMP WHERE reservation_id=:id",
            ['id'=>$id,'actor'=>$actor,'reason'=>field($reason,500)]);
        $bind = ['identity'=>(int)$r['IDENTITY_ID']];
        $identity = $this->db->one("SELECT is_banned,TO_CHAR(ban_window_end_at,'YYYY-MM-DD HH24:MI:SS') event_at
            FROM MEMBER_IDENTITY WHERE identity_id=:identity", $bind);
        if ((int)$identity['IS_BANNED'] === 1 && $identity['EVENT_AT'] !== null
            && $this->noShowCount($bind + ['event'=>$identity['EVENT_AT']]) < 3) {
            $this->db->execute("UPDATE MEMBER_IDENTITY SET is_banned=0,banned_at=NULL,ban_window_end_at=NULL
                WHERE identity_id=:identity", $bind);
        }
    }

    private function noShow(array $r, int $id, DateTimeImmutable $now): void {
        if ($r['STATUS'] === 'NO_SHOW') return;
        $event = (new DateTimeImmutable($r['START_AT'], $now->getTimezone()))->modify('+15 minutes');
        requireRule(in_array($r['STATUS'], ['CONFIRMED','REALLOCATION_FAILED'], true) && $now >= $event,
            'INVALID_STATE', '예약 시작 15분이 지난 미이용 예약만 노쇼 처리할 수 있습니다.', 409);
        $this->requireUnused($id);
        $this->closeWaiting($id);
        $this->db->execute("UPDATE RESERVATION SET status='NO_SHOW',no_show_processed_at=LOCALTIMESTAMP,
            updated_at=LOCALTIMESTAMP WHERE reservation_id=:id", ['id'=>$id]);
        $bind = ['identity'=>(int)$r['IDENTITY_ID'], 'event'=>sqlTime($event)];
        if ($this->noShowCount($bind) < 3) return;
        $member = $this->db->one("SELECT role FROM MEMBER WHERE identity_id=:identity", ['identity'=>$bind['identity']]);
        if (($member['ROLE'] ?? null) === 'ADMIN') return;
        $this->db->execute("UPDATE MEMBER_IDENTITY SET is_banned=1,banned_at=LOCALTIMESTAMP,
            ban_window_end_at=TO_TIMESTAMP(:event,'YYYY-MM-DD HH24:MI:SS') WHERE identity_id=:identity AND is_banned=0", $bind);
        $identity = ['identity'=>$bind['identity']];
        $this->db->execute("UPDATE RESERVATION SET status='CANCELLED',cancel_reason='NO_SHOW_WITHDRAWAL',
            cancelled_at=LOCALTIMESTAMP,updated_at=LOCALTIMESTAMP WHERE identity_id=:identity
            AND status IN ('CONFIRMED','REALLOCATION_FAILED') AND reservation_end_time>LOCALTIMESTAMP", $identity);
        $this->db->execute("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE usage_status='WAITING'
            AND reservation_id IN (SELECT reservation_id FROM RESERVATION WHERE identity_id=:identity
            AND status='CANCELLED' AND cancel_reason='NO_SHOW_WITHDRAWAL')", $identity);
        $this->db->execute("DELETE FROM MEMBER WHERE identity_id=:identity AND role='MEMBER'", $identity);
    }
}
