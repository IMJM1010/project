package db_bowling.reservation.service;

import db_bowling.reservation.dao.ReservationDao;
import db_bowling.reservation.dao.ReservationDao.*;
import db_bowling.reservation.dto.ReservationDto;
import db_bowling.reservation.dto.ReservationDto.CancelReason;
import db_bowling.reservation.dto.ReservationDto.Status;
import db_bowling.reservation.dto.ReservationRequest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class ReservationService {
    private final ReservationDao dao;
    private final Clock clock;

    public ReservationService(ReservationDao dao, Optional<Clock> businessClock) {
        this.dao = dao;
        this.clock = businessClock.orElseGet(() -> Clock.system(ReservationPolicy.ZONE));
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ReservationPolicy.ZONE);
    }

    private Account requireAccount(long sessionMemberId, Role role) {
        Account account = dao.account(sessionMemberId);
        if (account.banned()) throw new ReservationException("MEMBER_BANNED", "차단된 계정입니다.");
        if (account.role() != role) throw new ReservationException("FORBIDDEN", "권한이 없습니다.");
        return account;
    }

    @Transactional(readOnly = true)
    public List<Lane> findAvailableLanes(long sessionMemberId, LocalDateTime start, LocalDateTime end, int people) {
        Account actor = requireAccount(sessionMemberId, Role.MEMBER);
        ReservationPolicy.validateWindow(start, end, now());
        ReservationPolicy.validatePeople(people);
        checkOwnerConflict(actor.identityId(), start, end);
        return dao.lanes().stream().filter(lane -> lane.status() != LaneStatus.MAINTENANCE
                && !dao.hasLaneConflict(lane.id(), start, end, null)).toList();
    }

    public long createReservation(long sessionMemberId, ReservationRequest request) {
        dao.lockAllLanes();
        dao.lockAccounts(Set.of(dao.account(sessionMemberId).identityId()));
        return createAfterLocks(sessionMemberId, request);
    }

    // Shared by the production transaction and the isolated lock comparison (test sources).
    long createAfterLocks(long sessionMemberId, ReservationRequest request) {
        Account actor = requireAccount(sessionMemberId, Role.MEMBER);
        LocalDateTime time = now();
        List<Long> selected = ReservationPolicy.validate(request, time);
        checkOwnerConflict(actor.identityId(), request.startTime(), request.endTime());
        var available = new HashSet<Long>();
        for (Lane lane : dao.lanes()) {
            if (lane.status() != LaneStatus.MAINTENANCE) available.add(lane.id());
        }
        for (long id : selected) {
            if (!available.contains(id)) throw new ReservationException("LANE_UNAVAILABLE", "배정할 수 없는 레인입니다.");
            if (dao.hasLaneConflict(id, request.startTime(), request.endTime(), null)) {
                throw new ReservationException("RESERVATION_CONFLICT", "이미 예약된 레인입니다.");
            }
        }
        long id = dao.insertReservation(actor.identityId(), request, time);
        for (long lane : selected) dao.insertAssignment(id, lane, request.startTime());
        return id;
    }

    private void checkOwnerConflict(long identityId, LocalDateTime start, LocalDateTime end) {
        if (dao.hasMemberConflict(identityId, start, end, null)) {
            throw new ReservationException("RESERVATION_CONFLICT", "같은 시간대에 이미 예약이 있습니다.");
        }
    }

    @Transactional(readOnly = true)
    public List<ReservationDto> findMyReservations(long sessionMemberId) {
        return dao.find(requireAccount(sessionMemberId, Role.MEMBER).identityId(), null);
    }

    @Transactional(readOnly = true)
    public ReservationDto findMyReservation(long sessionMemberId, long id) {
        return dao.find(requireAccount(sessionMemberId, Role.MEMBER).identityId(), id).stream()
                .findFirst().orElseThrow(() -> new ReservationException("NOT_FOUND", "예약이 없습니다."));
    }

    public void cancelReservation(long sessionMemberId, long id) {
        cancel(sessionMemberId, id, Role.MEMBER, CancelReason.MEMBER_REQUEST);
    }

    public void adminCancelReservation(long sessionMemberId, long id, CancelReason reason) {
        if (reason != CancelReason.ADMIN_OTHER && reason != CancelReason.LANE_FAILURE && reason != CancelReason.MEMBER_REQUEST) {
            throw new ReservationException("INVALID_REQUEST", "관리자 운영 취소 사유를 확인하세요.");
        }
        cancel(sessionMemberId, id, Role.ADMIN, reason);
    }

    private void cancel(long sessionMemberId, long id, Role role, CancelReason reason) {
        dao.lockAllLanes();
        Account actor = requireAccount(sessionMemberId, role);
        Header booking = dao.header(id);
        if (role == Role.MEMBER && booking.identityId() != actor.identityId()) {
            throw new ReservationException("FORBIDDEN", "본인 예약만 취소할 수 있습니다.");
        }
        dao.lockAccounts(new HashSet<>(List.of(actor.identityId(), booking.identityId())));
        dao.lockReservations(List.of(id));
        actor = requireAccount(sessionMemberId, role);
        booking = dao.header(id);
        if (role == Role.MEMBER && booking.identityId() != actor.identityId()) {
            throw new ReservationException("FORBIDDEN", "본인 예약만 취소할 수 있습니다.");
        }
        if (booking.status() == Status.CANCELLED) return;
        if (booking.status() != Status.CONFIRMED && !(role == Role.ADMIN && booking.status() == Status.REALLOCATION_FAILED)) {
            throw new ReservationException("INVALID_STATE", "현재 상태에서는 취소할 수 없습니다.");
        }
        LocalDateTime time = now();
        if (role == Role.MEMBER && !ReservationPolicy.customerCanCancel(booking.start(), time)) {
            throw new ReservationException("CANCELLATION_DEADLINE_PASSED", "예약 전날까지만 취소할 수 있습니다.");
        }
        dao.cancel(id, reason, time);
    }

    // Role 01 owns the transaction and the V1 lane, identity and account locks.
    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelRemainingReservations(long identityId, CancelReason reason) {
        return cancelRemainingReservations(identityId, reason, now());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelRemainingReservations(long identityId, CancelReason reason, LocalDateTime processedAt) {
        if (reason != CancelReason.NO_SHOW_WITHDRAWAL || processedAt == null || !dao.isBanned(identityId)) {
            throw new ReservationException("INVALID_STATE", "강제 탈퇴 판정 후에만 잔여 예약을 취소할 수 있습니다.");
        }
        List<Long> ids = dao.remainingReservations(identityId);
        dao.lockReservations(ids);
        for (long id : ids) dao.cancel(id, reason, processedAt);
        return ids.size();
    }
}
