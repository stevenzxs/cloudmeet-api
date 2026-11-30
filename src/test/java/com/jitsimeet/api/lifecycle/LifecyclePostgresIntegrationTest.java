package com.jitsimeet.api.lifecycle;

import com.jitsimeet.api.config.PostgresIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.flywaydb.core.Flyway;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class LifecyclePostgresIntegrationTest extends PostgresIntegrationTestSupport {
    private JdbcTemplate jdbc;
    private LifecycleStore store;

    @BeforeEach
    void setupStore() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM lifecycle_event");
        jdbc.update("DELETE FROM lifecycle_instance");
        store = new LifecycleStore(dataSource);
    }

    @Test
    void persistsAndDeduplicatesSameObservationAcrossStoreInstances() {
        var event = observation("event-1", "instance-1", 1, "identity-1", "created");
        assertEquals("accepted", store.accept(event));
        var restartedStore = new LifecycleStore(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        assertEquals("duplicate", restartedStore.accept(event));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lifecycle_event", Integer.class));
    }

    @Test
    void conflictingReplayAndDuplicateSequenceDoNotWritePartialRows() {
        assertEquals("accepted", store.accept(observation("event-1", "instance-1", 1, "identity-1", "created")));
        assertThrows(LifecycleProtocol.Rejected.class,
                () -> store.accept(observation("event-1", "instance-1", 1, "different", "destroyed")));
        assertThrows(LifecycleProtocol.Rejected.class,
                () -> store.accept(observation("event-2", "instance-1", 1, "identity-1", "created")));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lifecycle_event", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT sequence FROM lifecycle_instance", Integer.class));
    }

    @Test
    void concurrentEventsForOneInstanceCannotRegressOrRebindIdentity() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> acceptAfter(start, observation("event-1", "instance-race", 1, "identity-1", "created")));
            var conflicting = pool.submit(() -> acceptAfter(start, observation("event-2", "instance-race", 1, "identity-2", "created")));
            start.countDown();
            int accepted = (first.get() ? 1 : 0) + (conflicting.get() ? 1 : 0);
            assertEquals(1, accepted);
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lifecycle_event", Integer.class));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lifecycle_instance WHERE identity='identity-1' OR identity='identity-2'", Integer.class));
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean acceptAfter(CountDownLatch start, LifecycleProtocol.Observation event) {
        try {
            start.await();
            store.accept(event);
            return true;
        } catch (LifecycleProtocol.Rejected expectedConflict) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        }
    }

    private static LifecycleProtocol.Observation observation(String event, String instance, int sequence, String identity, String type) {
        return new LifecycleProtocol.Observation("source", "epoch", event, instance, sequence, type, identity,
                event + ":" + instance + ":" + sequence + ":" + identity + ":" + type);
    }
}
