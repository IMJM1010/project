package db_bowling.repository;

import db_bowling.domain.Member;
import db_bowling.domain.MemberDto;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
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

    private final RowMapper<Member> rowMapper = (rs, rowNum) -> {
        Member m = new Member();
        m.setMemberId(rs.getLong("member_id"));
        m.setIdentityId(rs.getLong("identity_id"));
        m.setLoginId(rs.getString("login_id"));
        m.setPasswordHash(rs.getString("password_hash"));
        m.setMemberName(rs.getString("member_name"));
        m.setRole(rs.getString("role"));
        m.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        m.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
        return m;
    };

    public Optional<Member> findById(Long memberId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT * FROM MEMBER WHERE member_id = ?", rowMapper, memberId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public Optional<Member> findByLoginId(String loginId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT * FROM MEMBER WHERE login_id = ?", rowMapper, loginId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public Optional<Member> findByIdentityId(Long identityId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT * FROM MEMBER WHERE identity_id = ?", rowMapper, identityId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public List<MemberDto> findAllMembers(LocalDateTime now) {
        List<MemberDto> list = jdbcTemplate.query(
            "SELECT m.member_id, m.identity_id, m.login_id, m.member_name, m.role, mi.phone_number " +
            "FROM MEMBER m JOIN MEMBER_IDENTITY mi ON m.identity_id = mi.identity_id ORDER BY m.member_id ASC",
            (rs, rowNum) -> {
                MemberDto d = new MemberDto();
                d.setMemberId(rs.getLong("member_id"));
                d.setIdentityId(rs.getLong("identity_id"));
                d.setLoginId(rs.getString("login_id"));
                d.setMemberName(rs.getString("member_name"));
                d.setRole(rs.getString("role"));
                d.setPhoneNumber(rs.getString("phone_number"));
                return d;
            }
        );
        for (MemberDto dto : list) {
            dto.setRecentNoShowCount(countValidNoShowsInWindow(dto.getIdentityId(), now));
        }
        return list;
    }

    public Long insert(Long identityId, String loginId, String passwordHash, String memberName) {
        String sql = "INSERT INTO MEMBER (identity_id, login_id, password_hash, member_name, role) VALUES (?, ?, ?, ?, 'MEMBER')";
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[]{"member_id"});
            ps.setLong(1, identityId);
            ps.setString(2, loginId);
            ps.setString(3, passwordHash);
            ps.setString(4, memberName);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void updateProfile(Long memberId, String newName, String newPasswordHash) {
        jdbcTemplate.update(
            "UPDATE MEMBER SET member_name = ?, password_hash = ?, updated_at = LOCALTIMESTAMP WHERE member_id = ?",
            newName, newPasswordHash, memberId
        );
    }

    public int deleteMemberAccount(Long memberId) {
        return jdbcTemplate.update("DELETE FROM MEMBER WHERE member_id = ? AND role = 'MEMBER'", memberId);
    }

    public boolean hasActiveReservationsOrUsage(Long identityId) {
        Integer resCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION WHERE identity_id = ? AND status IN ('CONFIRMED', 'IN_USE', 'REALLOCATION_FAILED')",
            Integer.class, identityId
        );
        Integer usageCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM USAGE u JOIN RESERVATION_LANE rl ON u.reservation_lane_id = rl.reservation_lane_id " +
            "JOIN RESERVATION r ON rl.reservation_id = r.reservation_id WHERE r.identity_id = ? AND u.actual_end_time IS NULL",
            Integer.class, identityId
        );
        return (resCount != null && resCount > 0) || (usageCount != null && usageCount > 0);
    }

    public int countValidNoShowsInWindow(Long identityId, LocalDateTime asOf) {
        Integer cnt = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION WHERE identity_id = ? AND status = 'NO_SHOW' " +
            "AND reservation_start_time > ? - INTERVAL '30' DAY - INTERVAL '15' MINUTE " +
            "AND reservation_start_time <= ? - INTERVAL '15' MINUTE",
            Integer.class, identityId, Timestamp.valueOf(asOf), Timestamp.valueOf(asOf)
        );
        return cnt != null ? cnt : 0;
    }

    public Optional<MemberDto> findMemberDto(Long memberId, LocalDateTime now) {
        try {
            MemberDto dto = jdbcTemplate.queryForObject(
                "SELECT m.member_id, m.identity_id, m.login_id, m.member_name, m.role, mi.phone_number " +
                "FROM MEMBER m JOIN MEMBER_IDENTITY mi ON m.identity_id = mi.identity_id WHERE m.member_id = ?",
                (rs, rowNum) -> {
                    MemberDto d = new MemberDto();
                    d.setMemberId(rs.getLong("member_id"));
                    d.setIdentityId(rs.getLong("identity_id"));
                    d.setLoginId(rs.getString("login_id"));
                    d.setMemberName(rs.getString("member_name"));
                    d.setRole(rs.getString("role"));
                    d.setPhoneNumber(rs.getString("phone_number"));
                    return d;
                },
                memberId
            );
            if (dto != null) {
                dto.setRecentNoShowCount(countValidNoShowsInWindow(dto.getIdentityId(), now));
            }
            return Optional.ofNullable(dto);
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }
}