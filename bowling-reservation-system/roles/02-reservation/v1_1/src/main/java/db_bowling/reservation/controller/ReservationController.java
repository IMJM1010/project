package db_bowling.reservation.controller;

import db_bowling.reservation.dao.ReservationDao.Lane;
import db_bowling.reservation.dto.*;
import db_bowling.reservation.dto.ReservationDto.CancelReason;
import db_bowling.reservation.service.ReservationException;
import db_bowling.reservation.service.ReservationService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {
    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    public record Created(long reservationId) {}
    public record AdminCancellation(CancelReason reason) {}

    private long requireSession(Long memberId) {
        if (memberId == null) throw new ReservationException("FORBIDDEN", "로그인이 필요합니다.");
        return memberId;
    }

    @GetMapping("/available-lanes")
    public List<Lane> findAvailableLanes(@SessionAttribute(name = "memberId", required = false) Long memberId,
            @RequestParam("start") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
            @RequestParam("end") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end,
            @RequestParam("people") int people) {
        return service.findAvailableLanes(requireSession(memberId), start, end, people);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created createReservation(@SessionAttribute(name = "memberId", required = false) Long memberId,
            @RequestBody ReservationRequest request) {
        return new Created(service.createReservation(requireSession(memberId), request));
    }

    @GetMapping
    public List<ReservationDto> findMyReservations(@SessionAttribute(name = "memberId", required = false) Long memberId) {
        return service.findMyReservations(requireSession(memberId));
    }

    @GetMapping("/{id}")
    public ReservationDto findMyReservation(@SessionAttribute(name = "memberId", required = false) Long memberId,
            @PathVariable("id") long id) {
        return service.findMyReservation(requireSession(memberId), id);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelReservation(@SessionAttribute(name = "memberId", required = false) Long memberId,
            @PathVariable("id") long id) {
        service.cancelReservation(requireSession(memberId), id);
    }

    @PostMapping("/{id}/admin-cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void adminCancelReservation(@SessionAttribute(name = "memberId", required = false) Long memberId,
            @PathVariable("id") long id, @RequestBody AdminCancellation request) {
        service.adminCancelReservation(requireSession(memberId), id, request.reason());
    }

    @ExceptionHandler(ReservationException.class)
    public ResponseEntity<Map<String, String>> onRejection(ReservationException e) {
        HttpStatus status = switch (e.code()) {
            case "FORBIDDEN", "MEMBER_BANNED", "MEMBER_NOT_FOUND" -> HttpStatus.FORBIDDEN;
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "INVALID_STATE", "LANE_UNAVAILABLE", "RESERVATION_CONFLICT",
                    "CANCELLATION_DEADLINE_PASSED" -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).body(Map.of("code", e.code(), "message", e.getMessage()));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> onLockFailure() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("code", "LOCK_TIMEOUT", "message", "다른 작업이 진행 중입니다. 다시 시도하세요."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> onDatabaseFailure() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("code", "SYSTEM_ERROR", "message", "예약 데이터를 처리하지 못했습니다."));
    }
}
