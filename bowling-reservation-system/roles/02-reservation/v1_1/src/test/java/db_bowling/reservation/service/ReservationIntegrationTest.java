package db_bowling.reservation.service;

import db_bowling.reservation.controller.ReservationController;
import db_bowling.reservation.dto.ReservationDto.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static db_bowling.reservation.dto.ReservationDto.CancelReason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class ReservationIntegrationTest extends ReservationDatabase {
    private void rejects(String code, Runnable work) {
        assertEquals(code, assertThrows(ReservationException.class, work::run).code());
    }

    @Test
    void historyAndOwnershipSurviveAccountReplacementWithoutRevivingStaleSessions() {
        long id = service.createReservation(501, request(START, 6, 1L, 2L));
        var booking = service.findMyReservation(501, id);
        assertEquals(101, booking.identityId());
        assertEquals(2, booking.lanes().size());
        assertTrue(booking.lanes().stream().allMatch(a -> a.usageStatus() == UsageStatus.WAITING && a.reservationId() == id));
        rejects("NOT_FOUND", () -> service.findMyReservation(502, id));
        rejects("FORBIDDEN", () -> service.cancelReservation(502, id));
        service.cancelReservation(501, id);
        jdbc.update("DELETE FROM MEMBER WHERE member_id=501");
        addAccount(510, 110, "alice", "MEMBER"); // old login, different phone
        addLogin(511, 101, "alice-again", "MEMBER"); // same phone, new account
        rejects("MEMBER_NOT_FOUND", () -> service.findMyReservations(501));
        rejects("MEMBER_NOT_FOUND", () -> service.createReservation(501, request(START, 1, 1L)));
        assertTrue(service.findMyReservations(510).isEmpty());
        assertEquals(id, service.findMyReservations(511).getFirst().reservationId());
    }

    @Test
    void noAutomaticUnbanFromOldDatesAndAdminCannotBook() {
        jdbc.update("UPDATE MEMBER_IDENTITY SET is_banned=1, banned_at=?, ban_window_end_at=? WHERE identity_id=101",
                NOW.minusDays(60), NOW.minusDays(60));
        rejects("MEMBER_BANNED", () -> service.createReservation(501, request(START, 1, 1L)));
        rejects("MEMBER_BANNED", () -> service.findMyReservations(501));
        rejects("FORBIDDEN", () -> service.createReservation(599, request(START, 1, 1L)));
    }

    @Test
    void availabilityIsRecheckedAndUsesAssignedStartAndEffectiveEnd() {
        jdbc.update("UPDATE LANE SET status='IN_USE' WHERE lane_id=1");
        assertEquals(10, service.findAvailableLanes(501, START, START.plusHours(1), 4).size());
        jdbc.update("UPDATE LANE SET status='MAINTENANCE' WHERE lane_id=2");
        rejects("LANE_UNAVAILABLE", () -> service.createReservation(501, request(START, 4, 2L)));
        long id = service.createReservation(501, request(START, 4, 1L));
        assertFalse(dao.hasLaneConflict(1, START, START.plusHours(1), id));
        assertFalse(dao.hasMemberConflict(101, START, START.plusHours(1), id));
        jdbc.update("UPDATE RESERVATION_LANE SET assigned_start_time=? WHERE reservation_id=?", START.plusMinutes(30), id);
        assertFalse(dao.hasLaneConflict(1, START, START.plusMinutes(30), null));
        assertTrue(dao.hasMemberConflict(101, START, START.plusMinutes(30), null));
        rejects("RESERVATION_CONFLICT", () -> service.createReservation(501, request(START, 1, 3L)));
        jdbc.update("UPDATE RESERVATION SET status='COMPLETED' WHERE reservation_id=?", id);
        jdbc.update("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=?", id);
        assertTrue(dao.hasLaneConflict(1, START.plusMinutes(30), START.plusHours(1), null));
        service.createReservation(502, request(START.plusHours(1), 4, 1L));
    }

    @Test
    void customerAndAdminCancellationRespectStateDeadlinesAndRetries() {
        long id = service.createReservation(501, request(NOW.plusHours(1), 5, 1L, 2L));
        rejects("CANCELLATION_DEADLINE_PASSED", () -> service.cancelReservation(501, id));
        rejects("FORBIDDEN", () -> service.adminCancelReservation(502, id, ADMIN_OTHER));
        rejects("INVALID_REQUEST", () -> service.adminCancelReservation(599, id, NO_SHOW_CORRECTED));
        jdbc.update("UPDATE RESERVATION SET status='REALLOCATION_FAILED' WHERE reservation_id=?", id);
        rejects("INVALID_STATE", () -> service.cancelReservation(501, id));
        assertTrue(dao.hasLaneConflict(1, NOW, NOW.plusHours(2), null));
        service.adminCancelReservation(599, id, LANE_FAILURE);
        service.cancelReservation(501, id);
        var booking = service.findMyReservation(501, id);
        assertEquals(Status.CANCELLED, booking.status());
        assertEquals(NOW, booking.cancelledAt());
        assertEquals(LANE_FAILURE, booking.cancelReason());
        assertTrue(booking.lanes().stream().allMatch(a -> a.usageStatus() == UsageStatus.UNUSED));
        service.createReservation(502, request(NOW.plusHours(1), 1, 1L));
    }

    @Test
    void actualUsagePreventsCancellationEvenIfHeaderStillSaysConfirmed() {
        long id = service.createReservation(501, request(START, 1, 1L));
        insertUsage(id);
        rejects("INVALID_STATE", () -> service.adminCancelReservation(599, id, ADMIN_OTHER));
        assertEquals(Status.CONFIRMED, service.findMyReservation(501, id).status());
    }

    private void insertUsage(long id) {
        jdbc.update("""
                INSERT INTO USAGE(reservation_lane_id,actual_start_time)
                SELECT reservation_lane_id,assigned_start_time FROM RESERVATION_LANE WHERE reservation_id=?
                """, id);
    }

    @Test
    void secondAssignmentFailureRollsBackBothTables() {
        jdbc.execute("ALTER TABLE RESERVATION_LANE ADD CONSTRAINT test_reject_second CHECK(lane_id<>2)");
        assertThrows(DataIntegrityViolationException.class, () -> service.createReservation(501, request(START, 6, 1L, 2L)));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION_LANE", Integer.class));
    }

    @Test
    void forcedWithdrawalParticipatesInOuterRollbackAndPreservesUsedBookings() {
        long a = service.createReservation(501, request(START, 1, 1L));
        long b = service.createReservation(501, request(START.plusHours(1), 1, 2L));
        long used = service.createReservation(501, request(START.plusHours(2), 1, 3L));
        long other = service.createReservation(502, request(START, 1, 4L));
        jdbc.update("UPDATE RESERVATION SET status='REALLOCATION_FAILED' WHERE reservation_id=?", b);
        jdbc.update("UPDATE RESERVATION SET status='IN_USE' WHERE reservation_id=?", used);
        jdbc.update("UPDATE RESERVATION_LANE SET usage_status='IN_USE' WHERE reservation_id=?", used);
        insertUsage(used);
        assertThrows(IllegalTransactionStateException.class, () -> service.cancelRemainingReservations(101, NO_SHOW_WITHDRAWAL));
        tx.executeWithoutResult(txStatus -> {
            performWithdrawal(2);
            txStatus.setRollbackOnly();
        });
        assertEquals(Status.CONFIRMED, service.findMyReservation(501, a).status());
        assertEquals(UsageStatus.WAITING, service.findMyReservation(501, b).lanes().getFirst().usageStatus());
        tx.executeWithoutResult(txStatus -> performWithdrawal(2));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION WHERE cancel_reason='NO_SHOW_WITHDRAWAL'", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION_LANE WHERE usage_status='UNUSED'", Integer.class));
        assertEquals("IN_USE", jdbc.queryForObject("SELECT status FROM RESERVATION WHERE reservation_id=?", String.class, used));
        assertEquals(Status.CONFIRMED, service.findMyReservation(502, other).status());
    }

    private void performWithdrawal(int expected) {
        dao.lockAllLanes();
        dao.lockAccounts(Set.of(101L));
        jdbc.update("UPDATE MEMBER_IDENTITY SET is_banned=1,banned_at=?,ban_window_end_at=? WHERE identity_id=101", NOW, NOW);
        assertEquals(expected, service.cancelRemainingReservations(101, NO_SHOW_WITHDRAWAL, NOW));
        assertEquals(0, service.cancelRemainingReservations(101, NO_SHOW_WITHDRAWAL, NOW));
        jdbc.update("DELETE FROM MEMBER WHERE member_id=501");
    }

    @Test
    void simultaneousCreatesCannotDoubleBookAnIdentityOrLane() throws Exception {
        assertEquals(1, concurrent(501, 1, 502, 1, START));
        assertEquals(1, concurrent(501, 1, 501, 2, START.plusHours(1)));
        assertEquals(2, concurrent(501, 1, 502, 2, START.plusHours(2)));
    }

    private int concurrent(long firstMember, long firstLane, long secondMember, long secondLane, LocalDateTime at) throws Exception {
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> attempt(gate, firstMember, firstLane, at));
            var b = pool.submit(() -> attempt(gate, secondMember, secondLane, at));
            return a.get(20, TimeUnit.SECONDS) + b.get(20, TimeUnit.SECONDS);
        }
    }

    private int attempt(CyclicBarrier gate, long member, long lane, LocalDateTime at) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try {
            service.createReservation(member, request(at, 1, lane));
            return 1;
        } catch (ReservationException e) {
            assertEquals("RESERVATION_CONFLICT", e.code());
            return 0;
        }
    }

    @Test
    void noShowReleasesBothMemberAndLaneWithoutDeletingHistory() {
        long old = service.createReservation(501, request(START, 1, 1L));
        jdbc.update("UPDATE RESERVATION SET status='NO_SHOW', no_show_processed_at=? WHERE reservation_id=?",
                START.plusMinutes(15), old);
        jdbc.update("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=?", old);
        assertFalse(dao.hasMemberConflict(101, START, START.plusHours(1), null));
        assertFalse(dao.hasLaneConflict(1, START, START.plusHours(1), null));
        assertEquals(1, service.findMyReservation(501, old).lanes().size());
    }

    @Test
    void failureUpdatingAssignmentsRollsBackCancellation() {
        long id = service.createReservation(501, request(START, 5, 1L, 2L));
        jdbc.execute("ALTER TABLE RESERVATION_LANE ADD CONSTRAINT test_refuse_unused CHECK(lane_id<>2 OR usage_status<>'UNUSED')");
        assertThrows(DataIntegrityViolationException.class, () -> service.cancelReservation(501, id));
        var booking = service.findMyReservation(501, id);
        assertEquals(Status.CONFIRMED, booking.status());
        assertNull(booking.cancelReason());
        assertTrue(booking.lanes().stream().allMatch(a -> a.usageStatus() == UsageStatus.WAITING));
    }

    @Test
    void competingCreateAndForcedWithdrawalLeaveNoLiveReservations() throws Exception {
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var create = pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                try {
                    service.createReservation(501, request(START, 1, 1L));
                } catch (ReservationException e) {
                    assertEquals("MEMBER_NOT_FOUND", e.code());
                }
                return null;
            });
            var withdraw = pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                tx.executeWithoutResult(status -> {
                    dao.lockAllLanes();
                    dao.lockAccounts(Set.of(101L));
                    jdbc.update("UPDATE MEMBER_IDENTITY SET is_banned=1,banned_at=?,ban_window_end_at=? WHERE identity_id=101",
                            NOW, NOW);
                    service.cancelRemainingReservations(101, NO_SHOW_WITHDRAWAL, NOW);
                    jdbc.update("DELETE FROM MEMBER WHERE member_id=501");
                });
                return null;
            });
            create.get(20, TimeUnit.SECONDS);
            withdraw.get(20, TimeUnit.SECONDS);
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM MEMBER WHERE identity_id=101", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM RESERVATION WHERE identity_id=101 AND status<>'CANCELLED'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION_LANE WHERE usage_status='WAITING'", Integer.class));
    }

    @Test
    void httpRoutesUseOnlyServerSessionAndReturnStoredBooking() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(context.getBean(ReservationController.class)).build();
        String url = "/api/reservations";
        String json = """
                {"startTime":"2026-12-01T13:00:00","endTime":"2026-12-01T14:00:00","personCount":6,"laneIds":[1,2]}
                """;
        var spoof = mvc.perform(post(url).param("memberId", "501").contentType("application/json").content(json)).andReturn();
        assertEquals(403, spoof.getResponse().getStatus());
        assertEquals(201, mvc.perform(post(url).sessionAttr("memberId", 501L).contentType("application/json").content(json))
                .andReturn().getResponse().getStatus());
        long id = service.findMyReservations(501).getFirst().reservationId();
        assertEquals(404, mvc.perform(get(url + "/" + id).sessionAttr("memberId", 502L)).andReturn().getResponse().getStatus());
        assertEquals(204, mvc.perform(post(url + "/" + id + "/cancel").sessionAttr("memberId", 501L)).andReturn().getResponse().getStatus());
        assertEquals(Status.CANCELLED, service.findMyReservation(501, id).status());
    }
}
