package com.jitsimeet.api.admin;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class ServiceWatchdogServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    private static JdbcTemplate migrated() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE service_status");
        return jdbc;
    }

    private static HttpServer stub(int status) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "ok".getBytes();
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }

    private static ServiceWatchdogProperties props(ServiceWatchdogProperties.ServiceTarget... targets) {
        var p = new ServiceWatchdogProperties();
        p.setServices(List.of(targets));
        p.setTimeoutMs(800);
        return p;
    }

    private static ServiceWatchdogProperties.ServiceTarget target(String name, String url) {
        var t = new ServiceWatchdogProperties.ServiceTarget();
        t.setName(name);
        t.setUrl(url);
        return t;
    }

    @Test
    void probeMarksUpAndDownAndCountsRestartOnRecovery() throws Exception {
        var jdbc = migrated();
        var up = stub(200);
        var downPort = 1; // 端口 1 必然不可达
        try {
            var watchdog = new ServiceWatchdogService(jdbc,
                props(target("svc-up", "http://127.0.0.1:" + up.getAddress().getPort() + "/"),
                      target("svc-down", "http://127.0.0.1:" + downPort + "/")));
            watchdog.init();
            assertEquals("UNKNOWN", jdbc.queryForObject("SELECT status FROM service_status WHERE name='svc-up'", String.class),
                "configured services appear as UNKNOWN before first probe");

            watchdog.probeAll();
            assertEquals("UP", jdbc.queryForObject("SELECT status FROM service_status WHERE name='svc-up'", String.class));
            assertEquals("DOWN", jdbc.queryForObject("SELECT status FROM service_status WHERE name='svc-down'", String.class));
            assertEquals(0, jdbc.queryForObject("SELECT restart_count FROM service_status WHERE name='svc-up'", Integer.class));

            jdbc.update("UPDATE service_status SET status='DOWN' WHERE name='svc-up'");
            watchdog.probeAll();
            assertEquals(1, jdbc.queryForObject("SELECT restart_count FROM service_status WHERE name='svc-up'", Integer.class),
                "DOWN to UP transition increments restart count");
            assertEquals("UP", jdbc.queryForObject("SELECT status FROM service_status WHERE name='svc-up'", String.class));
        } finally {
            up.stop(0);
        }
    }

    @Test
    void unreachableTargetsFailFastWithinTimeout() {
        var jdbc = migrated();
        var watchdog = new ServiceWatchdogService(jdbc,
            props(target("dead-1", "http://127.0.0.1:1/"), target("dead-2", "http://10.255.255.1:1/")));
        watchdog.init();
        long started = System.nanoTime();
        watchdog.probeAll();
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        assertTrue(elapsedMs < 10_000, "probes must fail fast, took " + elapsedMs + "ms");
        assertEquals("DOWN", jdbc.queryForObject("SELECT status FROM service_status WHERE name='dead-1'", String.class));
        assertEquals("DOWN", jdbc.queryForObject("SELECT status FROM service_status WHERE name='dead-2'", String.class));
    }
}
