-- Diagnostic SQL only: no mutation. CANCELLED and NO_SHOW release their assignments immediately.
-- 1. overlapping allocations for same lane (expect no rows)
SELECT a.reservation_id reservation_a,b.reservation_id reservation_b,al.lane_id
FROM RESERVATION a JOIN RESERVATION_LANE al ON al.reservation_id=a.reservation_id
JOIN RESERVATION_LANE bl ON bl.lane_id=al.lane_id AND bl.reservation_id>al.reservation_id
JOIN RESERVATION b ON b.reservation_id=bl.reservation_id
WHERE a.status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
AND b.status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
AND al.assigned_start_time<b.reservation_end_time AND bl.assigned_start_time<a.reservation_end_time;
-- 2. overlapping reservations by one member
SELECT a.identity_id,a.reservation_id reservation_a,b.reservation_id reservation_b
FROM RESERVATION a JOIN RESERVATION b ON b.identity_id=a.identity_id AND b.reservation_id>a.reservation_id
WHERE a.status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
AND b.status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
AND a.reservation_start_time<b.reservation_end_time AND b.reservation_start_time<a.reservation_end_time;
-- 3. bad assignment start
SELECT rl.reservation_lane_id FROM RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
WHERE rl.assigned_start_time<r.reservation_start_time OR rl.assigned_start_time>=r.reservation_end_time;
-- 4. missing or insufficient initial allocation for confirmed reservations
SELECT r.reservation_id,r.person_count,COUNT(rl.reservation_lane_id) lanes
FROM RESERVATION r LEFT JOIN RESERVATION_LANE rl ON rl.reservation_id=r.reservation_id
WHERE r.status='CONFIRMED' GROUP BY r.reservation_id,r.person_count
HAVING COUNT(rl.reservation_lane_id)<CEIL(r.person_count/4);

-- 5. cancelled/no-show reservations with waiting assignments (expect no rows)
SELECT r.reservation_id, rl.reservation_lane_id
FROM RESERVATION r JOIN RESERVATION_LANE rl ON rl.reservation_id = r.reservation_id
WHERE r.status IN ('CANCELLED','NO_SHOW') AND rl.usage_status = 'WAITING';
