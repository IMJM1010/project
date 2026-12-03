package db_bowling.reservation.dao;

import db_bowling.reservation.dto.ReservationDto;
import db_bowling.reservation.dto.ReservationDto.*;
import db_bowling.reservation.dto.ReservationRequest;
import db_bowling.reservation.service.ReservationException;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class ReservationDao {
    public enum Role { MEMBER, ADMIN }
    public enum LaneStatus { AVAILABLE, IN_USE, MAINTENANCE }
    public record Account(long memberId, long identityId, Role role, boolean banned) {}
    public record Lane(long id, int number, LaneStatus status) {}
    public record Header(long identityId, LocalDateTime start, Status status) {}

    private static final String OCCUPYING = "('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')";
    private final JdbcTemplate jdbc;

    public ReservationDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Account account(long sessionMemberId) {
        return jdbc.query("""
                SELECT m.member_id, m.identity_id, m.role, i.is_banned
                FROM MEMBER m JOIN MEMBER_IDENTITY i ON i.identity_id = m.identity_id
                WHERE m.member_id = ?
                """, (r, row) -> new Account(r.getLong(1), r.getLong(2),
                        Role.valueOf(r.getString(3)), r.getInt(4) == 1), sessionMemberId)
                .stream().findFirst().orElseThrow(() ->
                        new ReservationException("MEMBER_NOT_FOUND", "현재 로그인한 계정이 없습니다."));
    }

    public void lockAllLanes() {
        for (long id = 1; id <= 10; id++) {
            lockLane(id);
        }
    }

    public void lockLane(long laneId) {
        jdbc.queryForObject("SELECT lane_id FROM LANE WHERE lane_id = ? FOR UPDATE", Long.class, laneId);
    }

    // Call after lane locks. A withdrawn owner may have no current MEMBER row.
    public void lockAccounts(Set<Long> identityIds) {
        var memberIds = new TreeSet<Long>();
        for (long id : new TreeSet<>(identityIds)) {
            jdbc.queryForObject("SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id = ? FOR UPDATE",
                    Long.class, id);
            memberIds.addAll(jdbc.queryForList("SELECT member_id FROM MEMBER WHERE identity_id = ?", Long.class, id));
        }
        for (long id : memberIds) {
            jdbc.queryForObject("SELECT member_id FROM MEMBER WHERE member_id = ? FOR UPDATE", Long.class, id);
        }
    }

    public void lockReservations(Collection<Long> reservationIds) {
        var assignments = new TreeSet<Long>();
        for (long id : new TreeSet<>(reservationIds)) {
            jdbc.queryForObject("SELECT reservation_id FROM RESERVATION WHERE reservation_id = ? FOR UPDATE",
                    Long.class, id);
            assignments.addAll(jdbc.queryForList(
                    "SELECT reservation_lane_id FROM RESERVATION_LANE WHERE reservation_id = ?", Long.class, id));
        }
        var usages = new TreeSet<Long>();
        for (long id : assignments) {
            jdbc.queryForObject("SELECT reservation_lane_id FROM RESERVATION_LANE WHERE reservation_lane_id = ? FOR UPDATE",
                    Long.class, id);
            usages.addAll(jdbc.queryForList("SELECT usage_id FROM USAGE WHERE reservation_lane_id = ?", Long.class, id));
        }
        for (long id : usages) {
            jdbc.queryForObject("SELECT usage_id FROM USAGE WHERE usage_id = ? FOR UPDATE", Long.class, id);
        }
    }

    public boolean isBanned(long identityId) {
        return jdbc.queryForObject("SELECT is_banned FROM MEMBER_IDENTITY WHERE identity_id = ?",
                Integer.class, identityId) == 1;
    }

    public Header header(long id) {
        return jdbc.query("SELECT identity_id, reservation_start_time, status FROM RESERVATION WHERE reservation_id = ?",
                (r, row) -> new Header(r.getLong(1), r.getObject(2, LocalDateTime.class),
                        Status.valueOf(r.getString(3))), id)
                .stream().findFirst().orElseThrow(() -> new ReservationException("NOT_FOUND", "예약이 없습니다."));
    }

    public boolean hasMemberConflict(long identityId, LocalDateTime start, LocalDateTime end, Long excludedId) {
        String sql = "SELECT COUNT(*) FROM RESERVATION r WHERE r.identity_id = ? AND r.status IN " + OCCUPYING
                + " AND r.reservation_start_time < ? AND r.reservation_end_time > ?";
        return countConflicts(sql, identityId, start, end, excludedId) > 0;
    }

    public boolean hasLaneConflict(long laneId, LocalDateTime start, LocalDateTime end, Long excludedId) {
        String sql = """
                SELECT COUNT(*) FROM RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id = rl.reservation_id
                WHERE rl.lane_id = ? AND r.status IN %s
                """.formatted(OCCUPYING)
                + " AND rl.assigned_start_time < ? AND r.reservation_end_time > ?";
        return countConflicts(sql, laneId, start, end, excludedId) > 0;
    }

    private int countConflicts(String sql, long id, LocalDateTime start, LocalDateTime end, Long excludedId) {
        if (excludedId == null) {
            return jdbc.queryForObject(sql, Integer.class, id, end, start);
        }
        return jdbc.queryForObject(sql + " AND r.reservation_id <> ?", Integer.class, id, end, start, excludedId);
    }

    public List<Lane> lanes() {
        return jdbc.query("SELECT lane_id, lane_number, status FROM LANE ORDER BY lane_id",
                (r, row) -> new Lane(r.getLong(1), r.getInt(2), LaneStatus.valueOf(r.getString(3))));
    }

    public long insertReservation(long identityId, ReservationRequest request, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        int rows = jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO RESERVATION(identity_id, reservation_start_time, reservation_end_time,
                                            person_count, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'CONFIRMED', ?, ?)
                    """, new String[]{"RESERVATION_ID"});
            statement.setLong(1, identityId);
            statement.setObject(2, request.startTime());
            statement.setObject(3, request.endTime());
            statement.setInt(4, request.personCount());
            statement.setObject(5, now);
            statement.setObject(6, now);
            return statement;
        }, key);
        if (rows != 1 || key.getKey() == null) {
            throw new IllegalStateException("예약 번호를 발급받지 못했습니다.");
        }
        return key.getKey().longValue();
    }

    public void insertAssignment(long id, long laneId, LocalDateTime start) {
        int rows = jdbc.update("""
                INSERT INTO RESERVATION_LANE(reservation_id, lane_id, assigned_start_time, usage_status)
                VALUES (?, ?, ?, 'WAITING')
                """, id, laneId, start);
        if (rows != 1) throw new IllegalStateException("레인 배정에 실패했습니다.");
    }

    private static final String WITHOUT_USAGE = """
            NOT EXISTS (SELECT 1 FROM RESERVATION_LANE rl JOIN USAGE u ON u.reservation_lane_id = rl.reservation_lane_id
                        WHERE rl.reservation_id = r.reservation_id)
            """;

    public List<Long> remainingReservations(long identityId) {
        return jdbc.queryForList("""
                SELECT r.reservation_id FROM RESERVATION r
                WHERE r.identity_id = ? AND r.status IN ('CONFIRMED', 'REALLOCATION_FAILED') AND
                """ + WITHOUT_USAGE + " ORDER BY r.reservation_id", Long.class, identityId);
    }

    public void cancel(long id, CancelReason reason, LocalDateTime now) {
        int rows = jdbc.update("""
                UPDATE RESERVATION r SET status = 'CANCELLED', cancel_reason = ?, cancelled_at = ?, updated_at = ?
                WHERE r.reservation_id = ? AND r.status IN ('CONFIRMED', 'REALLOCATION_FAILED') AND
                """ + WITHOUT_USAGE, reason.name(), now, now, id);
        if (rows != 1) throw new ReservationException("INVALID_STATE", "이용 기록 또는 예약 상태를 확인하세요.");
        jdbc.update("""
                UPDATE RESERVATION_LANE SET usage_status = 'UNUSED'
                WHERE reservation_id = ? AND usage_status = 'WAITING'
                """, id);
    }

    public List<ReservationDto> find(long identityId, Long reservationId) {
        String filter = reservationId == null ? "" : " AND r.reservation_id = ?";
        Object[] args = reservationId == null ? new Object[]{identityId} : new Object[]{identityId, reservationId};
        String sql = """
                SELECT r.reservation_id, r.identity_id, r.reservation_start_time, r.reservation_end_time,
                       r.person_count, r.actual_person_count, r.status, r.cancelled_at, r.cancel_reason,
                       rl.reservation_lane_id, rl.lane_id, l.lane_number, rl.assigned_start_time, rl.usage_status
                FROM RESERVATION r LEFT JOIN RESERVATION_LANE rl ON rl.reservation_id = r.reservation_id
                LEFT JOIN LANE l ON l.lane_id = rl.lane_id WHERE r.identity_id = ?
                """ + filter + " ORDER BY r.reservation_start_time DESC, r.reservation_id DESC, l.lane_number";
        return jdbc.query(sql, rs -> {
            List<ReservationDto> result = new ArrayList<>();
            boolean more = rs.next();
            while (more) {
                long id = rs.getLong("reservation_id");
                List<Assignment> assignments = new ArrayList<>();
                String reason = rs.getString("cancel_reason");
                var booking = new ReservationDto(id, identityId, rs.getObject("reservation_start_time", LocalDateTime.class),
                        rs.getObject("reservation_end_time", LocalDateTime.class), rs.getInt("person_count"),
                        rs.getObject("actual_person_count", Integer.class), Status.valueOf(rs.getString("status")),
                        rs.getObject("cancelled_at", LocalDateTime.class), reason == null ? null : CancelReason.valueOf(reason),
                        Collections.unmodifiableList(assignments));
                do {
                    long assignmentId = rs.getLong("reservation_lane_id");
                    if (!rs.wasNull()) {
                        assignments.add(new Assignment(assignmentId, id, rs.getLong("lane_id"), rs.getInt("lane_number"),
                                rs.getObject("assigned_start_time", LocalDateTime.class),
                                UsageStatus.valueOf(rs.getString("usage_status"))));
                    }
                    more = rs.next();
                } while (more && rs.getLong("reservation_id") == id);
                result.add(booking);
            }
            return List.copyOf(result);
        }, args);
    }
}
