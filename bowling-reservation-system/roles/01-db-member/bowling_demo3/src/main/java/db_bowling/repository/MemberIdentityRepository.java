package db_bowling.repository;

import db_bowling.domain.MemberIdentity;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public class MemberIdentityRepository {

    private final JdbcTemplate jdbcTemplate;

    public MemberIdentityRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private final RowMapper<MemberIdentity> rowMapper = (rs, rowNum) -> {
        MemberIdentity mi = new MemberIdentity();
        mi.setIdentityId(rs.getLong("identity_id"));
        mi.setPhoneNumber(rs.getString("phone_number"));
        mi.setBanned(rs.getInt("is_banned") == 1);
        mi.setBannedAt(rs.getObject("banned_at", LocalDateTime.class));
        mi.setBanWindowEndAt(rs.getObject("ban_window_end_at", LocalDateTime.class));
        mi.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
        return mi;
    };

    public Optional<MemberIdentity> findByPhone(String phoneNumber) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT * FROM MEMBER_IDENTITY WHERE phone_number = ?", rowMapper, phoneNumber));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public Optional<MemberIdentity> findById(Long identityId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT * FROM MEMBER_IDENTITY WHERE identity_id = ?", rowMapper, identityId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public Long insert(String phoneNumber) {
        String sql = "INSERT INTO MEMBER_IDENTITY (phone_number, is_banned) VALUES (?, 0)";
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[]{"IDENTITY_ID"});
            ps.setString(1, phoneNumber);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void updateBanStatus(Long identityId, boolean banned, LocalDateTime bannedAt, LocalDateTime banWindowEndAt) {
        jdbcTemplate.update(
            "UPDATE MEMBER_IDENTITY SET is_banned = ?, banned_at = ?, ban_window_end_at = ? WHERE identity_id = ?",
            banned ? 1 : 0,
            bannedAt,
            banWindowEndAt,
            identityId
        );
    }

    public void unban(Long identityId) {
        jdbcTemplate.update("UPDATE MEMBER_IDENTITY SET is_banned = 0 WHERE identity_id = ?", identityId);
    }
}