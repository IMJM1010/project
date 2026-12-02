package db_bowling.reservation.service;

import db_bowling.reservation.dto.ReservationRequest;
import java.time.*;
import java.util.*;

public final class ReservationPolicy {
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private ReservationPolicy() {}

    public static void validateWindow(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        require(start != null && end != null, "INVALID_TIME", "시작/종료 시간을 입력하세요.");
        require(!start.isBefore(now), "INVALID_TIME", "과거 예약은 불가합니다.");
        LocalDate day = start.toLocalDate();
        require(!day.isAfter(now.toLocalDate().plusDays(7)), "INVALID_TIME", "D+7까지만 예약할 수 있습니다.");
        require(aligned(start) && aligned(end), "INVALID_TIME", "30분 단위로 예약하세요.");
        require(end.isAfter(start) && !end.isAfter(start.plusHours(2)), "INVALID_TIME", "예약은 30분~2시간입니다.");
        require(!start.isBefore(day.atTime(13, 0)) && !end.isAfter(day.plusDays(1).atStartOfDay()),
                "INVALID_TIME", "영업시간은 13:00~24:00입니다.");
    }

    private static boolean aligned(LocalDateTime t) {
        return t.getMinute() % 30 == 0 && t.getSecond() == 0 && t.getNano() == 0;
    }

    public static void validatePeople(Integer people) {
        require(people != null && people >= 1 && people <= 40, "INVALID_PERSON_COUNT", "인원은 1~40명입니다.");
    }

    public static int minLanes(int people) {
        return (people + 3) / 4;
    }

    public static List<Long> validate(ReservationRequest request, LocalDateTime now) {
        require(request != null, "INVALID_REQUEST", "예약 정보를 입력하세요.");
        validateWindow(request.startTime(), request.endTime(), now);
        validatePeople(request.personCount());
        List<Long> ids = request.laneIds();
        require(ids != null && !ids.isEmpty() && ids.size() <= 10, "INVALID_LANES", "레인을 선택하세요.");
        require(ids.stream().allMatch(id -> id != null && id >= 1 && id <= 10),
                "INVALID_LANES", "레인 번호가 올바르지 않습니다.");
        require(new HashSet<>(ids).size() == ids.size(), "INVALID_LANES", "같은 레인을 중복 선택할 수 없습니다.");
        require(ids.size() >= minLanes(request.personCount()), "INSUFFICIENT_LANES", "인원 대비 레인 수가 부족합니다.");
        return ids.stream().sorted().toList();
    }

    public static boolean customerCanCancel(LocalDateTime start, LocalDateTime now) {
        return now.toLocalDate().isBefore(start.toLocalDate());
    }

    public static boolean overlaps(LocalDateTime a, LocalDateTime b, LocalDateTime c, LocalDateTime d) {
        return a.isBefore(d) && c.isBefore(b);
    }

    private static void require(boolean condition, String code, String message) {
        if (!condition) throw new ReservationException(code, message);
    }
}
