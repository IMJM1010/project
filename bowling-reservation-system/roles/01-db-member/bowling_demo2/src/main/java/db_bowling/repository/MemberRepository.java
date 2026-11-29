package db_bowling.repository;

import db_bowling.domain.Member;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class MemberRepository {

    private final JdbcTemplate jdbcTemplate;

    public MemberRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private final RowMapper<Member> memberRowMapper = (rs, rowNum) -> {
        Member m = new Member();
        m.setMemberId(rs.getLong("member_id"));
        m.setLoginId(rs.getString("login_id"));
        m.setPasswordHash(rs.getString("password_hash"));
        m.setMemberName(rs.getString("member_name"));
        m.setPhoneNumber(rs.getString("phone_number"));
        m.setEmail(rs.getString("email"));
        m.setRole(rs.getString("role"));
        m.setStatus(rs.getString("status"));
        m.setNoShowCount(rs.getInt("no_show_count"));

        Timestamp blockUntil = rs.getTimestamp("reservation_block_until");
        m.setReservationBlockUntil(blockUntil != null ? blockUntil.toLocalDateTime() : null);

        Timestamp createdAt = rs.getTimestamp("created_at");
        m.setCreatedAt(createdAt != null ? createdAt.toLocalDateTime() : null);

        Timestamp updatedAt = rs.getTimestamp("updated_at");
        m.setUpdatedAt(updatedAt != null ? updatedAt.toLocalDateTime() : null);

        Timestamp deactivatedAt = rs.getTimestamp("deactivated_at");
        m.setDeactivatedAt(deactivatedAt != null ? deactivatedAt.toLocalDateTime() : null);
        return m;
    };

    // 회원 목록 및 이름/연락처/로그인ID 검색
    public List<Member> findAll(String keyword) {
        String baseSql = "SELECT member_id, login_id, password_hash, member_name, phone_number, email, " +
                         "role, status, no_show_count, reservation_block_until, created_at, updated_at, deactivated_at " +
                         "FROM MEMBER ";
        if (keyword == null || keyword.trim().isEmpty()) {
            return jdbcTemplate.query(baseSql + "ORDER BY member_id DESC", memberRowMapper);
        }
        String sql = baseSql + "WHERE member_name LIKE ? OR phone_number LIKE ? OR login_id LIKE ? ORDER BY member_id DESC";
        String param = "%" + keyword.trim() + "%";
        return jdbcTemplate.query(sql, memberRowMapper, param, param, param);
    }

    public Member findById(Long memberId) {
        String sql = "SELECT member_id, login_id, password_hash, member_name, phone_number, email, " +
                     "role, status, no_show_count, reservation_block_until, created_at, updated_at, deactivated_at " +
                     "FROM MEMBER WHERE member_id = ?";
        return jdbcTemplate.queryForObject(sql, memberRowMapper, memberId);
    }

    public Optional<Member> findByLoginId(String loginId) {
        String sql = "SELECT * FROM MEMBER WHERE login_id = ?";
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(sql, memberRowMapper, loginId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public Optional<Member> findByPhoneNumber(String phoneNumber) {
        String sql = "SELECT * FROM MEMBER WHERE phone_number = ?";
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(sql, memberRowMapper, phoneNumber));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    // 신규 회원 등록 (role은 서버에서 항상 MEMBER로 강제)
    public void save(Member member) {
        String sql = "INSERT INTO MEMBER (login_id, password_hash, member_name, phone_number, email, " +
                     "role, status, no_show_count, created_at, updated_at) " +
                     "VALUES (?, ?, ?, ?, ?, 'MEMBER', 'ACTIVE', 0, LOCALTIMESTAMP, LOCALTIMESTAMP)";
        jdbcTemplate.update(sql,
                member.getLoginId(),
                member.getPasswordHash(),
                member.getMemberName(),
                member.getPhoneNumber(),
                member.getEmail());
    }

    // 회원 정보 수정 (login_id는 변경 불가, updated_at 갱신)
    public void update(Member member) {
        String sql = "UPDATE MEMBER SET member_name = ?, phone_number = ?, email = ?, updated_at = LOCALTIMESTAMP " +
                     "WHERE member_id = ?";
        jdbcTemplate.update(sql, member.getMemberName(), member.getPhoneNumber(), member.getEmail(), member.getMemberId());
    }

    // 미완료 예약 건수 확인 (CONFIRMED, IN_USE, REALLOCATION_FAILED)
    // COMPLETED, CANCELLED, NO_SHOW 상태만 남은 경우는 탈퇴 허용
    public int countIncompleteReservations(Long memberId) {
        String sql = "SELECT COUNT(*) FROM RESERVATION " +
                     "WHERE member_id = ? AND status IN ('CONFIRMED', 'IN_USE', 'REALLOCATION_FAILED')";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, memberId);
        return count != null ? count : 0;
    }

    // 논리 탈퇴 처리 (DELETE 금지 -> status = INACTIVE, deactivated_at 기록)
    public void deactivateMember(Long memberId) {
        String sql = "UPDATE MEMBER SET status = 'INACTIVE', deactivated_at = LOCALTIMESTAMP, updated_at = LOCALTIMESTAMP " +
                     "WHERE member_id = ?";
        jdbcTemplate.update(sql, memberId);
    }

    // 탈퇴 회원 재가입(재활성화) - 기존 member_id, 예약이력, 노쇼 패널티는 그대로 유지
    public void reactivateMember(Long memberId, String passwordHash, String memberName, String email) {
        String sql = "UPDATE MEMBER SET status = 'ACTIVE', deactivated_at = NULL, " +
                     "password_hash = ?, member_name = ?, email = ?, updated_at = LOCALTIMESTAMP " +
                     "WHERE member_id = ?";
        jdbcTemplate.update(sql, passwordHash, memberName, email, memberId);
    }

    // 노쇼 횟수 및 예약 제한 종료일시 갱신
    public void updateNoShowPenalty(Long memberId, int noShowCount, LocalDateTime blockUntil) {
        String sql = "UPDATE MEMBER SET no_show_count = ?, reservation_block_until = ?, updated_at = LOCALTIMESTAMP " +
                     "WHERE member_id = ?";
        Timestamp blockTs = (blockUntil != null) ? Timestamp.valueOf(blockUntil) : null;
        jdbcTemplate.update(sql, noShowCount, blockTs, memberId);
    }
}