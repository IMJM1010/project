package db_bowling.reservation.service;

import db_bowling.reservation.dto.ReservationRequest;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** All modes use a private, freshly seeded H2 database. Only V1 is wired into the application. */
class LockComparisonTest extends ReservationDatabase {
    private enum Mode { V0, V1, V2 }
    private record Attempt(boolean accepted, boolean error, long elapsed) {}
    private record Metrics(int successes, int rejects, int errors, int duplicates, double meanMs, double p95Ms, double tps) {}

    private long book(Mode mode, long member, ReservationRequest request) {
        if (mode == Mode.V1) return service.createReservation(member, request);
        return tx.execute(status -> {
            if (mode == Mode.V2) {
                // This test only submits well-formed requests. The shared service revalidates after locks.
                request.laneIds().stream().distinct().sorted().forEach(dao::lockLane);
                dao.lockAccounts(Set.of(dao.account(member).identityId()));
            }
            return service.createAfterLocks(member, request);
        });
    }

    @Test
    void mixedV1AndV2SerializeBothSameLaneAndSameIdentity() throws Exception {
        for (boolean sameIdentity : List.of(false, true)) {
            var at = sameIdentity ? START.plusHours(1) : START;
            var gate = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    return attempt(Mode.V1, 501, request(at, 1, 1L));
                });
                var second = pool.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    return attempt(Mode.V2, sameIdentity ? 501 : 502, request(at, 1, sameIdentity ? 2L : 1L));
                });
                var results = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                assertEquals(1, results.stream().filter(Attempt::accepted).count());
                assertTrue(results.stream().noneMatch(Attempt::error));
            }
        }
    }

    private Attempt attempt(Mode mode, long member, ReservationRequest request) {
        long begin = System.nanoTime();
        try {
            book(mode, member, request);
            return new Attempt(true, false, System.nanoTime() - begin);
        } catch (ReservationException e) {
            return new Attempt(false, !"RESERVATION_CONFLICT".equals(e.code()), System.nanoTime() - begin);
        } catch (RuntimeException e) {
            System.err.println("Lock comparison database failure: " + e.getClass().getSimpleName());
            return new Attempt(false, true, System.nanoTime() - begin);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "reservation.lockComparison", matches = "true")
    void measureIsolatedBookingLoad() throws Exception {
        for (int i = 0; i < 100; i++) addAccount(1000 + i, 2000 + i, "bench" + i, "MEMBER");
        Path output = Path.of("target", "reservation-lock-comparison.csv");
        try (var out = Files.newBufferedWriter(output)) {
            out.write("round,mode,pattern,clients,success,rejected,errors,duplicateBookings,meanMs,p95Ms,tps\n");
            for (int round = 0; round < 3; round++) {
                for (int clients : List.of(1, 2, 5, 10, 100)) {
                    for (boolean spread : List.of(false, true)) {
                        for (int offset = 0; offset < Mode.values().length; offset++) {
                            Mode mode = Mode.values()[(round + offset) % Mode.values().length];
                            Metrics m = measure(mode, clients, spread);
                            out.write(String.format(Locale.ROOT, "%d,%s,%s,%d,%d,%d,%d,%d,%.3f,%.3f,%.2f%n",
                                    round + 1, mode, spread ? "spread" : "single", clients, m.successes(), m.rejects(),
                                    m.errors(), m.duplicates(), m.meanMs(), m.p95Ms(), m.tps()));
                            assertEquals(0, m.errors());
                            if (mode != Mode.V0) {
                                assertEquals(spread ? Math.min(clients, 10) : 1, m.successes());
                                assertEquals(0, m.duplicates());
                            }
                        }
                    }
                }
            }
        }
    }

    private Metrics measure(Mode mode, int clients, boolean spread) throws Exception {
        jdbc.update("DELETE FROM RESERVATION_LANE");
        jdbc.update("DELETE FROM RESERVATION");
        var ready = new CountDownLatch(clients);
        var start = new CountDownLatch(1);
        var attempts = new ArrayList<Attempt>();
        long wallNanos;
        try (var pool = Executors.newFixedThreadPool(clients)) {
            var futures = new ArrayList<Future<Attempt>>();
            for (int i = 0; i < clients; i++) {
                long member = 1000L + i;
                var request = request(START, 1, spread ? 1L + i % 10 : 1L);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(20, TimeUnit.SECONDS)) throw new TimeoutException("start");
                    return attempt(mode, member, request);
                }));
            }
            assertTrue(ready.await(20, TimeUnit.SECONDS));
            long begin = System.nanoTime();
            start.countDown();
            for (var future : futures) attempts.add(future.get(45, TimeUnit.SECONDS));
            wallNanos = System.nanoTime() - begin;
        }
        int duplicates = jdbc.queryForObject("""
                SELECT COALESCE(SUM(n - 1), 0) FROM (
                    SELECT COUNT(*) n FROM RESERVATION_LANE GROUP BY lane_id HAVING COUNT(*) > 1
                )
                """, Integer.class);
        int successes = (int) attempts.stream().filter(Attempt::accepted).count();
        int errors = (int) attempts.stream().filter(Attempt::error).count();
        long[] times = attempts.stream().mapToLong(Attempt::elapsed).sorted().toArray();
        double avg = Arrays.stream(times).average().orElseThrow() / 1e6;
        double p95 = times[(int) Math.ceil(0.95 * clients) - 1] / 1e6;
        return new Metrics(successes, clients - successes - errors, errors, duplicates, avg, p95, clients * 1e9 / wallNanos);
    }
}
