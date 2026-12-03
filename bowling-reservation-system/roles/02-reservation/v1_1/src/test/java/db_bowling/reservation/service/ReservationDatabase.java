package db_bowling.reservation.service;

import db_bowling.reservation.controller.ReservationController;
import db_bowling.reservation.dao.ReservationDao;
import db_bowling.reservation.dto.ReservationRequest;
import java.time.*;
import java.util.*;
import org.h2.jdbcx.JdbcConnectionPool;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

abstract class ReservationDatabase {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 12, 0);
    static final LocalDateTime START = NOW.plusDays(1).withHour(13);
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;
    ReservationDao dao;
    ReservationService service;
    TransactionTemplate tx;

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({ReservationDao.class, ReservationService.class, ReservationController.class})
    static class Config {
        @Bean(destroyMethod = "dispose")
        JdbcConnectionPool source() {
            var pool = JdbcConnectionPool.create("jdbc:h2:mem:" + UUID.randomUUID()
                    + ";MODE=Oracle;LOCK_TIMEOUT=15000", "sa", "");
            pool.setMaxConnections(100);
            return pool;
        }
        @Bean JdbcTemplate jdbc(JdbcConnectionPool ds) { return new JdbcTemplate(ds); }
        @Bean DataSourceTransactionManager transactionManager(JdbcConnectionPool ds) { return new DataSourceTransactionManager(ds); }
        @Bean Clock clock() { return Clock.fixed(NOW.atZone(ReservationPolicy.ZONE).toInstant(), ReservationPolicy.ZONE); }
    }

    @BeforeEach
    void setUpDatabase() {
        context = new AnnotationConfigApplicationContext(Config.class);
        new ResourceDatabasePopulator(new ClassPathResource("team-v11-h2.sql"))
                .execute(context.getBean(JdbcConnectionPool.class));
        jdbc = context.getBean(JdbcTemplate.class);
        dao = context.getBean(ReservationDao.class);
        service = context.getBean(ReservationService.class);
        tx = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
        for (int i = 1; i <= 10; i++) jdbc.update("INSERT INTO LANE(lane_id, lane_number) VALUES (?, ?)", i, i);
        addAccount(501, 101, "alice", "MEMBER");
        addAccount(502, 102, "bob", "MEMBER");
        addAccount(599, 199, "admin", "ADMIN");
    }

    void addAccount(long memberId, long identityId, String login, String role) {
        jdbc.update("INSERT INTO MEMBER_IDENTITY(identity_id, phone_number) VALUES (?, ?)", identityId, "demo-" + identityId);
        addLogin(memberId, identityId, login, role);
    }

    void addLogin(long memberId, long identityId, String login, String role) {
        jdbc.update("""
                INSERT INTO MEMBER(member_id, identity_id, login_id, password_hash, member_name, role)
                VALUES (?, ?, ?, 'fixture', ?, ?)
                """, memberId, identityId, login, login, role);
    }

    static ReservationRequest request(LocalDateTime start, int people, Long... lanes) {
        return new ReservationRequest(start, start.plusHours(1), people, List.of(lanes));
    }

    @AfterEach void tearDownDatabase() { context.close(); }
}
