package db_bowling.reservation.dto;
import java.time.LocalDateTime;
import java.util.List;
public record ReservationRequest(LocalDateTime startTime, LocalDateTime endTime, Integer personCount, List<Long> laneIds) {}
