package db_bowling.service;

import db_bowling.common.BusinessException;
import db_bowling.common.ErrorCode;
import db_bowling.common.LockManager;
import db_bowling.domain.Member;
import db_bowling.domain.MemberIdentity;
import db_bowling.repository.MemberIdentityRepository;
import db_bowling.repository.MemberRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class NoShowService {

    private static final Logger log = LoggerFactory.getLogger(NoShowService.class);

    private final JdbcTemplate jdbcTemplate;
    private final MemberIdentityRepository identityRepository;
    private final MemberRepository memberRepository;
    private final LockManager lockManager;

    public NoShowService(JdbcTemplate jdbcTemplate,
                         MemberIdentityRepository identityRepository,
                         MemberRepository memberRepository,
                         LockManager lockManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.identityRepository = identityRepository;
        this.memberRepository = memberRepository;
        this.lockManager = lockManager;
    }

    @Scheduled(fixedDelay = 60000)
    public void scanAndProcessNoShows() {
        LocalDateTime now = LocalDateTime.now();
        List<Long> candidateIds = jdbcTemplate.queryForList(
            "SELECT r.reservation_id FROM RESERVATION r " +
            "WHERE r.status = 'CONFIRMED' AND r.no_show_processed_at IS NULL " +
            "AND r.reservation_start_time + INTERVAL '15' MINUTE <= ? " +
            "AND NOT EXISTS (SELECT 1 FROM USAGE u JOIN RESERVATION_LANE rl ON u.reservation_lane_id = rl.reservation_lane_id WHERE rl.reservation_id = r.reservation_id) " +
            "ORDER BY r.reservation_start_time ASC, r.reservation_id ASC",
            Long.class, Timestamp.valueOf(now)
        );

        for (Long reservationId : candidateIds) {
            try {
                processSingleNoShow(reservationId);
            } catch (Exception e) {
                log.error("자동 노쇼 처리 오류 - reservationId={}", reservationId, e);
            }
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void processSingleNoShow(Long reservationId) {
        lockManager.lockAllLanes();

        var rows = jdbcTemplate.queryForList(
            "SELECT reservation_id, identity_id, reservation_start_time FROM RESERVATION WHERE reservation_id = ?",
            reservationId
        );
        if (rows.isEmpty()) return;

        var row = rows.get(0);
        Long identityId = ((Number) row.get("identity_id")).longValue();
        LocalDateTime eventTime = ((Timestamp) row.get("reservation_start_time")).toLocalDateTime().plusMinutes(15);

        lockManager.lockIdentities(List.of(identityId));
        memberRepository.findByIdentityId(identityId).ifPresent(m -> lockManager.lockMembers(List.of(m.getMemberId())));
        lockManager.lockReservations(List.of(reservationId));

        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(eventTime)) return;

        int updated = jdbcTemplate.update(
            "UPDATE RESERVATION SET status = 'NO_SHOW', no_show_processed_at = ?, updated_at = ? " +
            "WHERE reservation_id = ? AND status = 'CONFIRMED' AND no_show_processed_at IS NULL " +
            "AND NOT EXISTS (SELECT 1 FROM USAGE u JOIN RESERVATION_LANE rl ON u.reservation_lane_id = rl.reservation_lane_id WHERE rl.reservation_id = RESERVATION.reservation_id)",
            Timestamp.valueOf(now), Timestamp.valueOf(now), reservationId
        );
        if (updated == 0) return;

        jdbcTemplate.update("UPDATE RESERVATION_LANE SET usage_status = 'UNUSED' WHERE reservation_id = ? AND usage_status = 'WAITING'", reservationId);

        if (memberRepository.countValidNoShowsInWindow(identityId, eventTime) >= 3) {
            executeForcedWithdrawal(identityId, now, eventTime);
        }
    }

    private void executeForcedWithdrawal(Long identityId, LocalDateTime processedAt, LocalDateTime eventTime) {
        MemberIdentity identity = identityRepository.findById(identityId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));

        if (!identity.isBanned()) {
            identityRepository.updateBanStatus(identityId, true, processedAt, eventTime);
        }

        List<Long> remainingResIds = jdbcTemplate.queryForList(
            "SELECT reservation_id FROM RESERVATION WHERE identity_id = ? AND status IN ('CONFIRMED', 'REALLOCATION_FAILED') ORDER BY reservation_id ASC",
            Long.class, identityId
        );
        if (!remainingResIds.isEmpty()) {
            lockManager.lockReservations(remainingResIds);
            jdbcTemplate.update(
                "UPDATE RESERVATION SET status = 'CANCELLED', cancelled_at = ?, cancel_reason = 'NO_SHOW_WITHDRAWAL', updated_at = ? " +
                "WHERE identity_id = ? AND status IN ('CONFIRMED', 'REALLOCATION_FAILED')",
                Timestamp.valueOf(processedAt), Timestamp.valueOf(processedAt), identityId
            );
            jdbcTemplate.update(
                "UPDATE RESERVATION_LANE SET usage_status = 'UNUSED' WHERE reservation_id IN " +
                "(SELECT reservation_id FROM RESERVATION WHERE identity_id = ? AND status = 'CANCELLED' AND cancel_reason = 'NO_SHOW_WITHDRAWAL') AND usage_status = 'WAITING'",
                identityId
            );
        }

        memberRepository.findByIdentityId(identityId).ifPresent(m -> {
            if (!"ADMIN".equals(m.getRole())) memberRepository.deleteMemberAccount(m.getMemberId());
        });
    }

    @Transactional(rollbackFor = Exception.class)
    public void correctNoShow(Member admin, Long reservationId, String reason) {
        if (!"ADMIN".equals(admin.getRole())) throw new BusinessException(ErrorCode.FORBIDDEN);
        if (reason == null || reason.isBlank()) throw new BusinessException(ErrorCode.INVALID_STATE, "정정 사유를 입력하세요.");

        lockManager.lockAllLanes();

        var rows = jdbcTemplate.queryForList(
            "SELECT identity_id FROM RESERVATION WHERE reservation_id = ?",
            reservationId
        );
        if (rows.isEmpty()) throw new BusinessException(ErrorCode.INVALID_STATE, "예약을 찾을 수 없습니다.");

        Long identityId = ((Number) rows.get(0).get("identity_id")).longValue();

        lockManager.lockIdentities(List.of(identityId, admin.getIdentityId()));
        lockManager.lockMembers(List.of(admin.getMemberId()));
        lockManager.lockReservations(List.of(reservationId));

        LocalDateTime now = LocalDateTime.now();
        int updated = jdbcTemplate.update(
            "UPDATE RESERVATION SET status = 'CANCELLED', cancelled_at = ?, cancel_reason = 'NO_SHOW_CORRECTED', " +
            "no_show_corrected_at = ?, no_show_corrected_by = ?, no_show_correction_reason = ?, updated_at = ? " +
            "WHERE reservation_id = ? AND status = 'NO_SHOW' AND no_show_corrected_at IS NULL",
            Timestamp.valueOf(now), Timestamp.valueOf(now), admin.getMemberId(), reason.trim(),
            Timestamp.valueOf(now), reservationId
        );
        if (updated == 0) throw new BusinessException(ErrorCode.INVALID_STATE, "정정 가능한 NO_SHOW 예약이 아닙니다.");

        MemberIdentity identity = identityRepository.findById(identityId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));

        if (identity.isBanned() && identity.getBanWindowEndAt() != null) {
            if (memberRepository.countValidNoShowsInWindow(identityId, identity.getBanWindowEndAt()) < 3) {
                identityRepository.unban(identityId);
            }
        }
    }
}