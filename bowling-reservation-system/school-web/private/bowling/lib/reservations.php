<?php
declare(strict_types=1);
require_once __DIR__ . '/policy.php';

final class Reservations {
    private const OCCUPYING = "('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')";
    public function __construct(private OracleDb $db) {}
    public function account(int $id, ?string $role = null): array {
        $a = $this->db->one("SELECT m.member_id,m.identity_id,m.role,i.is_banned FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id=m.identity_id WHERE m.member_id=:id", ['id'=>$id]);
        requireRule($a !== null && (int)$a['IS_BANNED'] === 0 && ($role === null || $a['ROLE'] === $role),
            'FORBIDDEN', '유효한 계정 및 권한이 필요합니다.', 403);
        return $a;
    }
    public function lockLanes(): void {
        for ($i=1; $i<=10; $i++) {
            if (!$this->db->one("SELECT lane_id FROM LANE WHERE lane_id=:id FOR UPDATE WAIT 5", ['id'=>$i])) throw new DbFailure('Missing lane');
        }
    }
    private function lockMember(int $id): array {
        $a = $this->account($id, 'MEMBER');
        $this->db->one("SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id=:id FOR UPDATE WAIT 5", ['id'=>(int)$a['IDENTITY_ID']]);
        $this->db->one("SELECT member_id FROM MEMBER WHERE member_id=:id FOR UPDATE WAIT 5", ['id'=>$id]);
        return $this->account($id, 'MEMBER');
    }
    private function conflict(int $id, DateTimeImmutable $s, DateTimeImmutable $e, bool $lane): bool {
        $from = $lane ? "RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id=rl.reservation_id" : "RESERVATION r";
        $owner = $lane ? 'rl.lane_id' : 'r.identity_id';
        $start = $lane ? 'rl.assigned_start_time' : 'r.reservation_start_time';
        $row = $this->db->one("SELECT COUNT(*) N FROM $from WHERE $owner=:id AND r.status IN " . self::OCCUPYING .
            " AND $start < TO_TIMESTAMP(:end_at,'YYYY-MM-DD HH24:MI:SS') AND r.reservation_end_time > TO_TIMESTAMP(:start_at,'YYYY-MM-DD HH24:MI:SS')",
            ['id'=>$id,'start_at'=>sqlTime($s),'end_at'=>sqlTime($e)]);
        return (int)$row['N'] > 0;
    }
    private function assertOwnerFree(array $a, DateTimeImmutable $s, DateTimeImmutable $e): void {
        requireRule(!$this->conflict((int)$a['IDENTITY_ID'],$s,$e,false), 'RESERVATION_CONFLICT','같은 시간대에 이미 예약이 있습니다.',409);
    }
    public function available(int $memberId, mixed $start, mixed $end, mixed $people, mixed $laneCount): array {
        $a=$this->account($memberId,'MEMBER');
        [$s,$e]=validateWindow($start,$end,$people,$laneCount,kstNow());
        $this->assertOwnerFree($a,$s,$e);
        $result=[];
        foreach ($this->db->rows("SELECT lane_id,lane_number,status FROM LANE ORDER BY lane_id") as $l) {
            if (!in_array($l['STATUS'], ['MAINTENANCE','BROKEN'], true) && !$this->conflict((int)$l['LANE_ID'],$s,$e,true))
                $result[]=['id'=>(int)$l['LANE_ID'],'number'=>(int)$l['LANE_NUMBER'],'status'=>$l['STATUS']];
        }
        return $result;
    }
    public function create(int $memberId, array $request): int {
        return $this->db->transaction(function() use ($memberId,$request) {
            $this->lockLanes();
            $a=$this->lockMember($memberId);
            $rawIds = $request['laneIds'] ?? null;
            $laneCount = is_array($rawIds) ? count($rawIds) : 0;
            [$s,$e,$p]=validateWindow(
                $request['startTime']??null,
                $request['endTime']??null,
                $request['personCount']??null,
                $laneCount,
                kstNow()
            );
            $ids=validateLanes($rawIds,$p);
            $this->assertOwnerFree($a,$s,$e);
            foreach ($ids as $id) {
                $l=$this->db->one("SELECT status FROM LANE WHERE lane_id=:id",['id'=>$id]);
                requireRule($l!==null && !in_array($l['STATUS'], ['MAINTENANCE','BROKEN'], true),'LANE_UNAVAILABLE','배정할 수 없는 레인입니다.',409);
                requireRule(!$this->conflict($id,$s,$e,true),'RESERVATION_CONFLICT','이미 예약된 레인입니다.',409);
            }
            $id=$this->db->insertId("INSERT INTO RESERVATION(identity_id,reservation_start_time,reservation_end_time,person_count,status) VALUES(:identity,TO_TIMESTAMP(:s,'YYYY-MM-DD HH24:MI:SS'),TO_TIMESTAMP(:e,'YYYY-MM-DD HH24:MI:SS'),:people,'CONFIRMED') RETURNING reservation_id INTO :new_id",
                ['identity'=>(int)$a['IDENTITY_ID'],'s'=>sqlTime($s),'e'=>sqlTime($e),'people'=>$p]);
            foreach ($ids as $lane) {
                if ($this->db->execute("INSERT INTO RESERVATION_LANE(reservation_id,lane_id,assigned_start_time,usage_status) VALUES(:id,:lane,TO_TIMESTAMP(:s,'YYYY-MM-DD HH24:MI:SS'),'WAITING')",['id'=>$id,'lane'=>$lane,'s'=>sqlTime($s)])!==1) throw new DbFailure('Assignment failed');
            }
            return $id;
        });
    }
    public function mine(int $memberId): array {
        $a=$this->account($memberId,'MEMBER');
        $rows=$this->db->rows("SELECT r.reservation_id,r.identity_id,TO_CHAR(r.reservation_start_time,'YYYY-MM-DD\"T\"HH24:MI:SS') start_at,TO_CHAR(r.reservation_end_time,'YYYY-MM-DD\"T\"HH24:MI:SS') end_at,r.person_count,r.actual_person_count,r.status,TO_CHAR(r.cancelled_at,'YYYY-MM-DD\"T\"HH24:MI:SS') cancelled_at,r.cancel_reason,rl.reservation_lane_id,rl.lane_id,l.lane_number,TO_CHAR(rl.assigned_start_time,'YYYY-MM-DD\"T\"HH24:MI:SS') assigned_at,rl.usage_status FROM RESERVATION r LEFT JOIN RESERVATION_LANE rl ON r.reservation_id=rl.reservation_id LEFT JOIN LANE l ON l.lane_id=rl.lane_id WHERE r.identity_id=:id ORDER BY r.reservation_start_time DESC,r.reservation_id DESC,l.lane_number",['id'=>(int)$a['IDENTITY_ID']]);
        $result=[];
        foreach($rows as $r) {
            $id=(int)$r['RESERVATION_ID'];
            if(!isset($result[$id])) $result[$id]=['reservationId'=>$id,'identityId'=>(int)$r['IDENTITY_ID'],'reservationStartTime'=>$r['START_AT'],'reservationEndTime'=>$r['END_AT'],'personCount'=>(int)$r['PERSON_COUNT'],'actualPersonCount'=>$r['ACTUAL_PERSON_COUNT']===null?null:(int)$r['ACTUAL_PERSON_COUNT'],'status'=>$r['STATUS'],'cancelledAt'=>$r['CANCELLED_AT'],'cancelReason'=>$r['CANCEL_REASON'],'lanes'=>[]];
            if($r['RESERVATION_LANE_ID']!==null) $result[$id]['lanes'][]=['reservationLaneId'=>(int)$r['RESERVATION_LANE_ID'],'reservationId'=>$id,'laneId'=>(int)$r['LANE_ID'],'laneNumber'=>(int)$r['LANE_NUMBER'],'assignedStartTime'=>$r['ASSIGNED_AT'],'usageStatus'=>$r['USAGE_STATUS']];
        }
        return array_values($result);
    }
    public function cancel(int $memberId,int $id): void {
        $this->db->transaction(function() use($memberId,$id) {
            $this->lockLanes(); $a=$this->lockMember($memberId);
            $r=$this->db->one("SELECT identity_id,status,TO_CHAR(reservation_start_time,'YYYY-MM-DD') start_day FROM RESERVATION WHERE reservation_id=:id FOR UPDATE WAIT 5",['id'=>$id]);
            requireRule($r!==null,'NOT_FOUND','예약이 없습니다.',404);
            requireRule((int)$r['IDENTITY_ID']===(int)$a['IDENTITY_ID'],'FORBIDDEN','본인 예약만 취소할 수 있습니다.',403);
            if($r['STATUS']==='CANCELLED') return;
            requireRule($r['STATUS']==='CONFIRMED','INVALID_STATE','현재 상태에서는 취소할 수 없습니다.',409);
            requireRule(kstNow()->format('Y-m-d')<$r['START_DAY'],'CANCELLATION_DEADLINE_PASSED','예약 전날까지만 취소할 수 있습니다.',409);
            $n=$this->db->execute("UPDATE RESERVATION r SET status='CANCELLED',cancel_reason='MEMBER_REQUEST',cancelled_at=LOCALTIMESTAMP,updated_at=LOCALTIMESTAMP WHERE r.reservation_id=:id AND r.status='CONFIRMED' AND NOT EXISTS(SELECT 1 FROM RESERVATION_LANE rl JOIN USAGE u ON u.reservation_lane_id=rl.reservation_lane_id WHERE rl.reservation_id=r.reservation_id)",['id'=>$id]);
            requireRule($n===1,'INVALID_STATE','이용 기록 또는 예약 상태를 확인하세요.',409);
            $this->db->execute("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=:id AND usage_status='WAITING'",['id'=>$id]);
        });
    }
}
