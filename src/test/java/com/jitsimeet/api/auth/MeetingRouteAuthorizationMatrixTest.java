package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MeetingRouteAuthorizationMatrixTest {
    static final Path DB;
    static { try { DB = Files.createTempDirectory("meeting-routes-").resolve("app.db"); } catch (Exception e) { throw new ExceptionInInitializerError(e); } }
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) { registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + DB); }
    @Autowired MockMvc mvc;

    @Test
    void anonymousRequestsCannotReachPublicMeetingRoutes() throws Exception {
        mvc.perform(get("/open/desktop/meetings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/open/desktop/meetings/history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/open/desktop/meetings/123456789/banner")).andExpect(status().isUnauthorized());
        mvc.perform(post("/open/desktop/meetings/123456789/join-check").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/open/desktop/meetings/123456789/banner/logo-auth")).andExpect(status().isUnauthorized());
    }
}
