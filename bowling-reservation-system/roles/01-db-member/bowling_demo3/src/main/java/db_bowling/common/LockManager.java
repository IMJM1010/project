package db_bowling.common;

import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.TreeSet;

@Component
public class LockManager {

    private final JdbcTemplate jdbcTemplate;

    public LockManager(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void lockAllLanes() {
        try {
            jdbcTemplate.queryForList(
                "SELECT lane_id FROM LANE WHERE lane_id BETWEEN 1 AND 10 ORDER BY lane_id ASC FOR UPDATE WAIT 5",
                Long.class
            );
        } catch (PessimisticLockingFailureException e) {
            throw new BusinessException(ErrorCode.LOCK_TIMEOUT);
        }
    }

    public void lockIdentities(List<Long> identityIds) {
        if (identityIds == null || identityIds.isEmpty()) return;
        try {
            for (Long id : new TreeSet<>(identityIds)) {
                jdbcTemplate.queryForList(
                    "SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id = ? FOR UPDATE WAIT 5",
                    Long.class, id
                );
            }
        } catch (PessimisticLockingFailureException e) {
            throw new BusinessException(ErrorCode.LOCK_TIMEOUT);
        }
    }

    public void lockMembers(List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()) return;
        try {
            for (Long id : new TreeSet<>(memberIds)) {
                jdbcTemplate.queryForList(
                    "SELECT member_id FROM MEMBER WHERE member_id = ? FOR UPDATE WAIT 5",
                    Long.class, id
                );
            }
        } catch (PessimisticLockingFailureException e) {
            throw new BusinessException(ErrorCode.LOCK_TIMEOUT);
        }
    }

    public void lockReservations(List<Long> reservationIds) {
        if (reservationIds == null || reservationIds.isEmpty()) return;
        try {
            for (Long id : new TreeSet<>(reservationIds)) {
                jdbcTemplate.queryForList(
                    "SELECT reservation_id FROM RESERVATION WHERE reservation_id = ? FOR UPDATE WAIT 5",
                    Long.class, id
                );
            }
        } catch (PessimisticLockingFailureException e) {
            throw new BusinessException(ErrorCode.LOCK_TIMEOUT);
        }
    }
}