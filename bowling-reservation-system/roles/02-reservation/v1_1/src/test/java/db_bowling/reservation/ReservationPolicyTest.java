package db_bowling.reservation;

import db_bowling.reservation.dto.ReservationRequest;
import db_bowling.reservation.service.*;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static org.junit.jupiter.api.Assertions.*;

class ReservationPolicyTest {
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 23, 12, 0);
    private final LocalDateTime start = now.plusHours(1);

    @ParameterizedTest
    @CsvSource({"0,30", "450,570", "600,660"})
    void acceptsValidWindows(int fromOpening, int untilOpening) {
        ReservationPolicy.validateWindow(start.plusMinutes(fromOpening), start.plusMinutes(untilOpening), now);
    }

    @Test
    void acceptsMidnightEndAtDPlusSeven() {
        var late = start.plusDays(7).withHour(23).withMinute(30);
        ReservationPolicy.validateWindow(late, late.plusMinutes(30), now);
    }

    @ParameterizedTest
    @CsvSource({"0,150", "15,60", "-30,0", "-120,-90", "630,690", "0,0", "11520,11550"})
    void rejectsInvalidWindow(int fromOpening, int untilOpening) {
        assertEquals("INVALID_TIME", assertThrows(ReservationException.class,
                () -> ReservationPolicy.validateWindow(start.plusMinutes(fromOpening), start.plusMinutes(untilOpening), now)).code());
    }

    @Test
    void rejectsPastAndSubsecondStart() {
        assertThrows(ReservationException.class, () -> ReservationPolicy.validateWindow(start, start.plusMinutes(30), start.plusSeconds(1)));
        assertThrows(ReservationException.class, () -> ReservationPolicy.validateWindow(start.plusNanos(1), start.plusMinutes(30), now));
    }

    @Test
    void sixPeopleMayChooseTwoOrThreeDistinctLanes() {
        assertEquals(List.of(1L, 2L), validate(6, 2L, 1L));
        assertEquals(3, validate(6, 1L, 2L, 3L).size());
        assertThrows(ReservationException.class, () -> validate(6, 1L));
        assertThrows(ReservationException.class, () -> validate(6, 1L, 1L));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 41})
    void rejectsInvalidPartySize(int people) {
        assertEquals("INVALID_PERSON_COUNT", assertThrows(ReservationException.class, () -> validate(people, 1L)).code());
    }

    @Test
    void intervalsAndCancellationFollowDifferentBoundaries() {
        var end = start.plusHours(1);
        assertFalse(ReservationPolicy.overlaps(start, end, end, end.plusHours(1)));
        assertTrue(ReservationPolicy.overlaps(start, end, start.plusMinutes(30), end));
        assertFalse(ReservationPolicy.customerCanCancel(start, now));
        assertTrue(ReservationPolicy.customerCanCancel(start.plusDays(1), now));
    }

    private List<Long> validate(int people, Long... lanes) {
        return ReservationPolicy.validate(new ReservationRequest(start, start.plusHours(1), people, List.of(lanes)), now);
    }
}
