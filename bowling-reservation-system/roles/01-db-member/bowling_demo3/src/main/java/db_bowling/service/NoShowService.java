package db_bowling.service;

import com.example.bowling.repository.UsageRepository;
import db_bowling.common.BusinessException;
import db_bowling.common.ErrorCode;
import db_bowling.domain.Member;
import db_bowling.domain.MemberIdentity;
import db_bowling.repository.MemberIdentityRepository;
import db_bowling.repository.MemberRepository;
import db_bowling.reservation.dao.ReservationDao;
import db_bowling.reservation.dto.ReservationDto.CancelReason;
import db_bowling.reservation.service.ReservationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class NoShowService {
    private final JdbcTemplate jdbcTemplate;
    private final MemberIdentityRepository identityRepository;
    private final MemberRepository memberRepository;
    private final ReservationDao locks;
    private final UsageRepository usage;
    private final ReservationService reservations;
    private final MemberService memberService;
    private final Clock clock;

    public NoShowService(JdbcTemplate jdbcTemplate, MemberIdentityRepository identityRepository,
                         MemberRepository memberRepository, ReservationDao locks, UsageRepository usage,
                         ReservationService reservations, MemberService memberService, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.identityRepository = identityRepository;
        this.memberRepository = memberRepository;
        this.locks = locks;
        this.usage = usage;
        this.reservations = reservations;
        this.memberService = memberService;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void processSingleNoShow(long reservationId) {
        locks.lockAllLanes();
        var booking = usage.booking(reservationId);
        long identityId = booking.identityId();
        locks.lockAccounts(Set.of(identityId));
        locks.lockReservations(List.of(reservationId));

        LocalDateTime now = LocalDateTime.now(clock);
        if (!usage.claimNoShow(reservationId, now)) return;
        LocalDateTime eventTime = booking.start().plusMinutes(15);
        if (memberRepository.countValidNoShowsInWindow(identityId, eventTime) < 3) return;
        var account = memberRepository.findByIdentityId(identityId);
        if (account.isPresent() && "ADMIN".equals(account.get().getRole())) return;

        MemberIdentity identity = identityRepository.findById(identityId).orElseThrow();
        if (!identity.isBanned()) identityRepository.updateBanStatus(identityId, true, now, eventTime);
        reservations.cancelRemainingReservations(identityId, CancelReason.NO_SHOW_WITHDRAWAL, now);
        account.ifPresent(m -> memberRepository.deleteMemberAccount(m.getMemberId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void correctNoShow(Member admin, Long reservationId, String reason) {
        if (!"ADMIN".equals(admin.getRole())) throw new BusinessException(ErrorCode.FORBIDDEN);
        if (reason == null || reason.isBlank() || reason.trim().codePointCount(0, reason.trim().length()) > 500) throw new BusinessException(ErrorCode.INVALID_STATE, "정정 사유는 1~500자로 입력하세요.");

        locks.lockAllLanes();

        var rows = jdbcTemplate.queryForList(
            "SELECT identity_id FROM RESERVATION WHERE reservation_id = ?",
            reservationId
        );
        if (rows.isEmpty()) throw new BusinessException(ErrorCode.INVALID_STATE, "예약을 찾을 수 없습니다.");

        Long identityId = ((Number) rows.get(0).get("identity_id")).longValue();

        locks.lockAccounts(new HashSet<>(List.of(identityId, admin.getIdentityId())));
        Member currentAdmin = memberService.getValidatedMember(admin.getMemberId());
        if (!"ADMIN".equals(currentAdmin.getRole())) throw new BusinessException(ErrorCode.FORBIDDEN);
        locks.lockReservations(List.of(reservationId));

        LocalDateTime now = LocalDateTime.now(clock);
        int updated = jdbcTemplate.update(
            "UPDATE RESERVATION SET status = 'CANCELLED', cancelled_at = ?, cancel_reason = 'NO_SHOW_CORRECTED', " +
            "no_show_corrected_at = ?, no_show_corrected_by = ?, no_show_correction_reason = ?, updated_at = ? " +
            "WHERE reservation_id = ? AND status = 'NO_SHOW' AND no_show_corrected_at IS NULL",
            now, now, admin.getMemberId(), reason.trim(),
            now, reservationId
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