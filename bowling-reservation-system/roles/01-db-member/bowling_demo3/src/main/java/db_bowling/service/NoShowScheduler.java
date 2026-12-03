package db_bowling.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NoShowScheduler {
    private static final Logger log = LoggerFactory.getLogger(NoShowScheduler.class);
    private record Candidate(long reservationId, long identityId) {}

    private final JdbcTemplate jdbc;
    private final NoShowService service;
    private final Clock clock;

    public NoShowScheduler(JdbcTemplate jdbc, NoShowService service, Clock clock) {
        this.jdbc = jdbc;
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60000, initialDelayString = "${bowling.noshow.initial-delay-ms:0}")
    public void scanAndProcessNoShows() {
        var candidates = jdbc.query("""
                SELECT r.reservation_id, r.identity_id FROM RESERVATION r
                WHERE r.status = 'CONFIRMED' AND r.no_show_processed_at IS NULL AND r.reservation_start_time <= ?
                  AND NOT EXISTS (SELECT 1 FROM USAGE u JOIN RESERVATION_LANE rl
                    ON u.reservation_lane_id = rl.reservation_lane_id WHERE rl.reservation_id = r.reservation_id)
                ORDER BY r.reservation_start_time, r.reservation_id
                """, (rs, i) -> new Candidate(rs.getLong(1), rs.getLong(2)), LocalDateTime.now(clock).minusMinutes(15));

        // Retry this member's events in order on the next pass. Other members can still proceed.
        var retryLater = new HashSet<Long>();
        for (Candidate candidate : candidates) {
            if (retryLater.contains(candidate.identityId())) continue;
            try {
                service.processSingleNoShow(candidate.reservationId());
            } catch (RuntimeException e) {
                retryLater.add(candidate.identityId());
                log.error("자동 노쇼 처리 오류 - reservationId={}", candidate.reservationId(), e);
            }
        }
    }
}
