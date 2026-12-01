package com.example.bowling;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("db-auth-test")
@TestPropertySource(locations="classpath:application-demo.properties")
class LaneAdminSessionTest {
    @Autowired MockMvc web;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;

    @Test void authenticatedSessionTracksAccountIdEvenIfLoginIdIsReused() throws Exception {
        String hash = encoder.encode("only-for-this-test");
        jdbc.update("INSERT INTO MEMBER_IDENTITY(identity_id,phone_number) VALUES(301,'01000000301')");
        jdbc.update("INSERT INTO MEMBER(member_id,identity_id,login_id,password_hash,member_name,role) VALUES(301,301,'lane-admin',?,'Admin','ADMIN')",hash);
        var login = web.perform(post("/login").with(csrf()).param("username","lane-admin")
                .param("password","only-for-this-test"))
            .andExpect(redirectedUrl("/lanes")).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        web.perform(get("/lanes").session(session)).andExpect(status().isOk());
        jdbc.update("DELETE FROM MEMBER WHERE member_id=301");
        jdbc.update("INSERT INTO MEMBER(member_id,identity_id,login_id,password_hash,member_name,role) VALUES(302,301,'lane-admin',?,'Replacement','ADMIN')",hash);
        web.perform(get("/lanes").session(session)).andExpect(status().isForbidden());
    }
}
