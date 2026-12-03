package db_bowling;

import db_bowling.service.MemberService;
import db_bowling.service.NoShowScheduler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class BowlingIntegrationTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 14, 15);
    private static final String PASSWORD = "local-test-password";
    @TestConfiguration
    static class TestClock {
        @Bean @Primary Clock fixedClock() {
            ZoneId zone = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(zone).toInstant(), zone);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService members;
    @Autowired NoShowScheduler scanner;

    private long memberId;
    private long owner;

    @BeforeEach
    void prepareAccounts() {
        for (String table : new String[]{"USAGE", "RESERVATION_LANE", "RESERVATION", "MEMBER", "MEMBER_IDENTITY"}) {
            jdbc.update("DELETE FROM " + table);
        }
        memberId = members.register("01000001111", "member-test", PASSWORD, "회원");
        owner = members.getValidatedMember(memberId).getIdentityId();
    }

    private MockHttpSession login(String loginId) throws Exception {
        MockHttpSession session = new MockHttpSession();
        String oldId = session.getId();
        mvc.perform(post("/members/login").with(csrf()).session(session).with(request -> {
                    request.setRequestedSessionId(oldId);
                    request.setRequestedSessionIdValid(true);
                    return request;
                })
                        .param("loginId", loginId).param("password", PASSWORD))
                .andExpect(redirectedUrl("/members"));
        assertThat(session.getId()).isNotEqualTo(oldId);
        return session;
    }

    private long admin() {
        long id = members.register("01000002222", "admin-test", PASSWORD, "관리자");
        jdbc.update("UPDATE MEMBER SET role='ADMIN' WHERE member_id=?", id);
        return id;
    }

    @Test
    void loginOpensOwnProfileAndReservationApi() throws Exception {
        mvc.perform(get("/members")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/members/login")).andExpect(status().isOk()).andExpect(view().name("members/login"));
        MockHttpSession session = login("member-test");
        assertThat(session.getAttribute("memberId")).isEqualTo(memberId);
        mvc.perform(get("/members").session(session)).andExpect(redirectedUrl("/members/" + memberId));
        mvc.perform(get("/members/" + memberId).session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/reservations").with(csrf()).session(session).contentType("application/json")
                .content("""
                        {"startTime":"2026-12-04T14:00","endTime":"2026-12-04T15:00","personCount":2,"laneIds":[1]}
                        """)).andExpect(status().isCreated());
        mvc.perform(get("/api/reservations").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reservationStartTime").value("2026-12-04T14:00:00"));
        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/reservations")).andExpect(status().isForbidden());
    }

    @Test
    void memberOnlyManagesOwnAccountAndMustConfirmPassword() throws Exception {
        long other = admin();
        MockHttpSession session = login("member-test");
        mvc.perform(get("/members/" + other).session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/members/" + other + "/edit").session(session).with(csrf()).param("memberName", "변경"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/members/" + memberId + "/withdraw").session(session).with(csrf()))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(get("/lanes").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/members/" + memberId + "/edit").session(session).with(csrf()).param("memberName", "새 이름"))
                .andExpect(flash().attributeExists("message"));
        assertThat(members.login("member-test", PASSWORD).getMemberName()).isEqualTo("새 이름");
        mvc.perform(post("/members/" + memberId + "/withdraw").session(session).with(csrf()).param("password", PASSWORD))
                .andExpect(redirectedUrl("/members/login"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MEMBER WHERE member_id=?", Integer.class, memberId)).isZero();
    }

    @Test
    void adminSessionOpensManagementAndStopsWorkingAfterRoleChange() throws Exception {
        long id = admin();
        var session = login("admin-test");
        mvc.perform(get("/members").session(session)).andExpect(status().isOk()).andExpect(view().name("members/list"));
        mvc.perform(get("/members/" + memberId).session(session)).andExpect(status().isOk());
        mvc.perform(get("/lanes/1").session(session)).andExpect(status().isOk()).andExpect(view().name("lanes/detail"));
        mvc.perform(get("/usages").session(session)).andExpect(status().isOk());
        jdbc.update("UPDATE MEMBER SET role='MEMBER' WHERE member_id=?", id);
        mvc.perform(get("/lanes").session(session)).andExpect(status().isForbidden());
    }

    private void booking(long id, long identity, LocalDateTime start) {
        jdbc.update("""
                INSERT INTO RESERVATION(reservation_id,identity_id,reservation_start_time,reservation_end_time,person_count)
                VALUES(?,?,?,?,1)
                """, id, identity, start, start.plusHours(1));
        jdbc.update("INSERT INTO RESERVATION_LANE(reservation_id,lane_id,assigned_start_time) VALUES(?,1,?)", id, start);
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM RESERVATION WHERE reservation_id=?", String.class, id);
    }

    @Test
    void failedAssignmentRollsBackOnlyItsMembersWorkThenRetries() {
        long other = members.register("01000003333", "second", PASSWORD, "다른 회원");
        booking(101, owner, NOW.minusMinutes(60));
        booking(102, owner, NOW.minusMinutes(20));
        booking(103, members.getValidatedMember(other).getIdentityId(), NOW.minusMinutes(15));
        jdbc.execute("ALTER TABLE RESERVATION_LANE ADD CONSTRAINT test_assignment CHECK(reservation_id<>101 OR usage_status<>'UNUSED')");
        try {
            scanner.scanAndProcessNoShows();
            assertThat(statusOf(101)).isEqualTo("CONFIRMED");
            assertThat(statusOf(102)).isEqualTo("CONFIRMED");
            assertThat(statusOf(103)).isEqualTo("NO_SHOW");
        } finally {
            jdbc.execute("ALTER TABLE RESERVATION_LANE DROP CONSTRAINT test_assignment");
        }
        scanner.scanAndProcessNoShows();
        assertThat(statusOf(101)).isEqualTo("NO_SHOW");
        assertThat(statusOf(102)).isEqualTo("NO_SHOW");
    }

    @Test
    void thirdNoShowCancelsUnusedBookingsAndCorrectionUnbansIdentity() throws Exception {
        admin();
        booking(201, owner, NOW.minusDays(29));
        booking(202, owner, NOW.minusDays(1));
        booking(203, owner, NOW.minusMinutes(15));
        booking(204, owner, NOW.plusDays(1));
        booking(205, owner, NOW.minusHours(4));
        jdbc.update("UPDATE RESERVATION SET status='IN_USE' WHERE reservation_id=205");
        jdbc.update("UPDATE RESERVATION_LANE SET usage_status='IN_USE' WHERE reservation_id=205");
        jdbc.update("""
                INSERT INTO USAGE(reservation_lane_id, actual_start_time)
                SELECT reservation_lane_id, assigned_start_time FROM RESERVATION_LANE WHERE reservation_id=205
                """);
        var oldSession = login("member-test");
        scanner.scanAndProcessNoShows();
        assertThat(statusOf(203)).isEqualTo("NO_SHOW");
        assertThat(statusOf(204)).isEqualTo("CANCELLED");
        assertThat(statusOf(205)).isEqualTo("IN_USE");
        assertThat(jdbc.queryForObject("SELECT is_banned FROM MEMBER_IDENTITY WHERE identity_id=?", Integer.class, owner)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MEMBER WHERE member_id=?", Integer.class, memberId)).isZero();
        mvc.perform(get("/api/reservations").session(oldSession)).andExpect(status().isForbidden());
        mvc.perform(post("/members/noshow/correct").session(login("admin-test")).with(csrf())
                        .param("reservationId", "203").param("reason", "현장 확인"))
                .andExpect(flash().attributeExists("message"));
        assertThat(statusOf(203)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT is_banned FROM MEMBER_IDENTITY WHERE identity_id=?", Integer.class, owner)).isZero();
        long newId = members.register("01000001111", "member-test", PASSWORD, "재가입");
        assertThat(newId).isNotEqualTo(memberId);
        mvc.perform(get("/members").session(oldSession)).andExpect(status().isForbidden());
    }
}
