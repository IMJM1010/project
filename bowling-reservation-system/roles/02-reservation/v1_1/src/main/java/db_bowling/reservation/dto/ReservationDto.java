package db_bowling.reservation.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ReservationDto(long reservationId, long identityId, LocalDateTime reservationStartTime,
        LocalDateTime reservationEndTime, int personCount, Integer actualPersonCount, Status status,
        LocalDateTime cancelledAt, CancelReason cancelReason, List<Assignment> lanes) {

    public enum Status { CONFIRMED, IN_USE, COMPLETED, CANCELLED, NO_SHOW, REALLOCATION_FAILED }
    public enum CancelReason { MEMBER_REQUEST, LANE_FAILURE, ADMIN_OTHER, NO_SHOW_WITHDRAWAL, NO_SHOW_CORRECTED }
    public enum UsageStatus { WAITING, IN_USE, COMPLETED, UNUSED }

    public record Assignment(long reservationLaneId, long reservationId, long laneId, int laneNumber,
            LocalDateTime assignedStartTime, UsageStatus usageStatus) {}
}
