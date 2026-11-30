package com.jitsimeet.api.lifecycle;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

final class LifecycleStore {
    private final DataSource dataSource;

    LifecycleStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    String accept(LifecycleProtocol.Observation event) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockInstance(connection, event);
                String previous = scalar(connection,
                        "SELECT payload FROM lifecycle_event WHERE source=? AND epoch=? AND event_id=?",
                        event.source(), event.epoch(), event.eventId());
                if (previous != null) {
                    if (!previous.equals(event.payload())) throw new LifecycleProtocol.Rejected(409);
                    connection.commit();
                    return "duplicate";
                }

                String identity = scalar(connection,
                        "SELECT identity FROM lifecycle_instance WHERE source=? AND epoch=? AND instance=? FOR UPDATE",
                        event.source(), event.epoch(), event.instance());
                if (identity != null && !identity.equals(event.identity())) throw new LifecycleProtocol.Rejected(409);

                String previousSequence = scalar(connection,
                        "SELECT event_id FROM lifecycle_event WHERE source=? AND epoch=? AND instance=? AND sequence=?",
                        event.source(), event.epoch(), event.instance(), event.sequence());
                if (previousSequence != null) throw new LifecycleProtocol.Rejected(409);

                execute(connection, "INSERT INTO lifecycle_event(source,epoch,event_id,instance,sequence,payload,received_at) VALUES(?,?,?,?,?,?,?)",
                        event.source(), event.epoch(), event.eventId(), event.instance(), event.sequence(), event.payload(), System.currentTimeMillis());
                execute(connection, "INSERT INTO lifecycle_instance(source,epoch,instance,identity,sequence,state) VALUES(?,?,?,?,?,?) " +
                                "ON CONFLICT(source,epoch,instance) DO UPDATE SET sequence=EXCLUDED.sequence,state=EXCLUDED.state " +
                                "WHERE lifecycle_instance.identity=EXCLUDED.identity AND lifecycle_instance.sequence<EXCLUDED.sequence",
                        event.source(), event.epoch(), event.instance(), event.identity(), event.sequence(), state(event));
                connection.commit();
                return "accepted";
            } catch (LifecycleProtocol.Rejected rejected) {
                rollback(connection);
                throw rejected;
            } catch (SQLException failure) {
                rollback(connection);
                if (isConstraintViolation(failure)) throw new LifecycleProtocol.Rejected(409);
                throw failure;
            }
        } catch (LifecycleProtocol.Rejected rejected) {
            throw rejected;
        } catch (Exception failure) {
            throw new LifecycleProtocol.Rejected(503);
        }
    }

    private static void lockInstance(Connection connection, LifecycleProtocol.Observation event) throws SQLException {
        execute(connection, "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                event.source() + '\n' + event.epoch() + '\n' + event.instance());
    }

    private static String state(LifecycleProtocol.Observation event) {
        return event.type().equals("destroyed") ? "destroyed" : "observed-created";
    }

    private static String scalar(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private static void execute(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            statement.execute();
        }
    }

    private static void bind(java.sql.PreparedStatement statement, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
    }

    private static boolean isConstraintViolation(SQLException failure) {
        return "23505".equals(failure.getSQLState()) || "23514".equals(failure.getSQLState());
    }

    private static void rollback(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // Preserve the original failure.
        }
    }
}
