package com.jitsimeet.api.lifecycle;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "lifecycle.enabled=false")
@AutoConfigureMockMvc
class LifecycleApplicationTest extends com.jitsimeet.api.config.PostgresIntegrationTestSupport {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Test void applicationDefaultOffHasNoRouteWhileLifecycleSchemaIsMigrated() throws Exception {
        mvc.perform(get("/internal/lifecycle/v1/events"))
                .andExpect(status().isNotFound());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name LIKE 'lifecycle_%'", Integer.class));
    }
}
